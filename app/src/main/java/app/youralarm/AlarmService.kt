package app.youralarm

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import app.youralarm.util.FileUtils


import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.util.Calendar

/**
 * Foreground service that handles the ringing of an alarm.
 * It manages media playback, vibration, sensor-based gestures (shake/flip),
 * webhooks, and the ringing notification.
 *
 * This service is started as a foreground service with type [ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK].
 */
class AlarmService : Service(), SensorEventListener {

    companion object {
        const val CHANNEL_ID = "alarm_channel"
        const val NOTIF_ID = 1001
        const val ACTION_STOP = "app.your-alarm.STOP_ALARM"
        const val ACTION_SNOOZE = "app.your-alarm.SNOOZE_ALARM"
        const val ACTION_STOP_WAKE = "app.your-alarm.STOP_WAKE"
        const val EXTRA_SNOOZE_MINUTES = "snooze_minutes"
        private const val REQUEST_CODE_STOP = 0
        private const val REQUEST_CODE_SNOOZE = 1
        private const val REQUEST_CODE_CONTENT = 2
        private const val REQUEST_CODE_FULL_SCREEN = 3
        private const val TAG = "AlarmService"

        const val GESTURE_ACTION_DISMISS = "dismiss"
        const val GESTURE_ACTION_SNOOZE = "snooze"
        const val GESTURE_ACTION_NONE = "none"
    }

    private var lastTriggeredStartAlarmId: Long = -1L
    private var lastTriggeredStopAlarmId: Long = -1L

    private var wakeLock: PowerManager.WakeLock? = null
    private var vibrator: Vibrator? = null
    private var alarmId: Long = -1L
    private var alarmName: String = ""

    @Volatile
    private var isDestroyed = false

    @Volatile
    private var snoozeMinutes: Int = 10

    @Volatile
    private var snoozeEnabled: Boolean = true

    @Volatile
    private var currentSnoozeCount: Int = 0

    @Volatile
    private var limitSnoozeCount: Boolean = false

    @Volatile
    private var maxSnoozeCount: Int = 3

    @Volatile
    private var stopButtonSize: Int = 0

    @Volatile
    private var snoozeButtonSize: Int = 0

    @Volatile
    private var stopButtonAtTop: Boolean = true

    @Volatile
    private var stopButtonColor: Int = 0

    @Volatile
    private var snoozeButtonColor: Int = 0

    @Volatile
    private var challengeStop: Boolean = false

    @Volatile
    private var challengeSnooze: Boolean = false

    @Volatile
    private var challengeSnoozeNth: Int = 1

    @Volatile
    private var selectedChallengesStop: String = ""

    @Volatile
    private var selectedChallengesSnooze: String = ""

    @Volatile
    private var webhooksOnStart: String = ""

    @Volatile
    private var webhooksOnStop: String = ""

    @Volatile
    private var webhooksOnSnooze: String = ""

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val mainHandler = Handler(Looper.getMainLooper())
    private val player by lazy { AlarmPlayer(this) }
    private val detector by lazy { AlarmGestureDetector(this) { action -> performGestureAction(action) } }

    @Volatile
    private var vibrateEnabled = true

    @Volatile
    private var fadeInVibrationSeconds = 0

    @Volatile
    private var shakeAction = GESTURE_ACTION_DISMISS

    @Volatile
    private var flipAction = GESTURE_ACTION_SNOOZE

    @Volatile
    private var requiredShakes = 3

    @Volatile
    private var maxRingStopRunnable: Runnable? = null

    @Volatile
    private var shuffleAudioAfterSnooze = false

    @Volatile
    private var fadeInVibrationRunnable: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        AppLogger.i(TAG, "Service created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AppLogger.i(TAG, "onStartCommand action=${intent?.action}")

        if (intent == null) {
            AppLogger.w(TAG, "onStartCommand: intent is null, stopping service")
            stopSelf()
            return START_NOT_STICKY
        }

        // Load configurations from intent immediately
        val capturedAlarmId = intent.getLongExtra(AlarmReceiver.EXTRA_ALARM_ID, -1L)
        if (capturedAlarmId == -1L && intent.action != ACTION_STOP && intent.action != ACTION_SNOOZE) {
            AppLogger.e(TAG, "onStartCommand: Missing alarmId in intent, stopping service")
            stopSelf()
            return START_NOT_STICKY
        }

        alarmId = capturedAlarmId
        alarmName = intent.getStringExtra("alarm_name") ?: ""
        snoozeEnabled = intent.getBooleanExtra("snooze_enabled", true)
        snoozeMinutes = intent.getIntExtra("snooze_minutes", 10)
        currentSnoozeCount = intent.getIntExtra(AlarmReceiver.EXTRA_SNOOZE_COUNT, 0)
        stopButtonSize = intent.getIntExtra("stop_button_size", 0)
        snoozeButtonSize = intent.getIntExtra("snooze_button_size", 0)
        stopButtonAtTop = intent.getBooleanExtra("stop_button_at_top", true)
        stopButtonColor = intent.getIntExtra("stop_button_color", 0)
        snoozeButtonColor = intent.getIntExtra("snooze_button_color", 0)
        challengeStop = intent.getBooleanExtra("challenge_stop", false)
        challengeSnooze = intent.getBooleanExtra("challenge_snooze", false)
        challengeSnoozeNth = intent.getIntExtra("challenge_snooze_nth", 1)
        selectedChallengesStop = intent.getStringExtra("selected_challenges_stop") ?: ""
        selectedChallengesSnooze = intent.getStringExtra("selected_challenges_snooze") ?: ""
        webhooksOnStart = intent.getStringExtra("webhooks_on_start") ?: ""
        webhooksOnStop = intent.getStringExtra("webhooks_on_stop") ?: ""
        webhooksOnSnooze = intent.getStringExtra("webhooks_on_snooze") ?: ""
        shakeAction = intent.getStringExtra("shake_action") ?: GESTURE_ACTION_DISMISS
        flipAction = intent.getStringExtra("flip_action") ?: GESTURE_ACTION_SNOOZE
        requiredShakes = intent.getIntExtra("shake_count", 3).coerceAtLeast(1)
        vibrateEnabled = intent.getBooleanExtra("vibrate_enabled", true)
        fadeInVibrationSeconds = intent.getIntExtra("fade_in_vibration_seconds", 0)
        shuffleAudioAfterSnooze = intent.getBooleanExtra("shuffle_audio_after_snooze", false)
        limitSnoozeCount = intent.getBooleanExtra("limit_snooze_count", false)
        maxSnoozeCount = intent.getIntExtra("max_snooze_count", 3)
        val playSoundEnabled = intent.getBooleanExtra("play_sound_enabled", true)
        val soundUri = intent.getStringExtra("sound_uri") ?: ""
        val volume = intent.getIntExtra("volume", 100)
        val fadeInSeconds = intent.getIntExtra("fade_in_seconds", 0)
        val useMaxRingDuration = intent.getBooleanExtra("use_max_ring_duration", true)
        val maxRingDurationMinutes = intent.getIntExtra("max_ring_duration_minutes", 10)

        if (intent.action == ACTION_STOP) {
            AppLogger.i(TAG, "Stopping alarm service for alarmId=$alarmId ($alarmName)")
            if (alarmId != -1L && lastTriggeredStopAlarmId != alarmId) {
                WebhookWorker.triggerWebhooks(this, webhooksOnStop)
                lastTriggeredStopAlarmId = alarmId
            }
            PreAlarmReceiver.dismissNotification(this, alarmId)
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent.action == ACTION_SNOOZE) {
            AppLogger.i(TAG, "Snoozing alarm $alarmId ($alarmName) (count=$currentSnoozeCount)")
            snoozeAlarm(snoozeMinutes)
            return START_NOT_STICKY
        }

        AppLogger.i(TAG, "Starting alarm ring for alarmId=$alarmId ($alarmName) snoozeCount=$currentSnoozeCount")
        cancelMaxRingAutoStop()

        // Dismiss any existing pre-alarm or snooze notification for this alarm
        PreAlarmReceiver.dismissNotification(this, alarmId)
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel("snooze_$alarmId", 3001)

        acquireWakeLock()

        val notification = buildNotification(alarmName.ifEmpty { getString(R.string.app_name) })
        try {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
            AppLogger.i(TAG, "startForeground succeeded")
        } catch (e: Exception) {
            AppLogger.e(TAG, "startForeground failed", e)
        }

        val maxRingMinutes = if (useMaxRingDuration) {
            maxRingDurationMinutes.coerceAtLeast(1)
        } else {
            null
        }

        scheduleMaxRingAutoStop(maxRingMinutes)
        
        startGestureDetection()

        if (capturedAlarmId != -1L && lastTriggeredStartAlarmId != capturedAlarmId) {
            WebhookWorker.triggerWebhooks(applicationContext, webhooksOnStart)
            lastTriggeredStartAlarmId = capturedAlarmId
        }

        // Force activity start to ensure ringing screen shows even if device is "unlocked"
        mainHandler.post {
            try {
                val intent = createWakeScreenIntent(alarmName)
                startActivity(intent)
                AppLogger.i(TAG, "Explicit startActivity for WakeScreenActivity called")
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to explicitly start WakeScreenActivity", e)
            }
        }

        serviceScope.launch {
            if (!isActive || isDestroyed) return@launch
            startVibration()
            if (playSoundEnabled) {
val isPlaylistOrFolder = FileUtils.isPlaylistOrFolder(this@AlarmService, soundUri)
                val shuffle = shuffleAudioAfterSnooze && isPlaylistOrFolder
                val effectiveSeed = if (shuffle) {
                    System.currentTimeMillis()
                } else {
                    alarmId
                }

                player.start(
                    soundUri,
                    volume.coerceIn(1, 100),
                    fadeInSeconds.coerceAtLeast(0),
                    shuffle,
                    effectiveSeed
                )
            } else {
                AppLogger.i(TAG, "Sound is disabled for this alarm")
            }
        }

        return START_REDELIVER_INTENT
    }

    private fun startGestureDetection() {
        detector.start(shakeAction, flipAction, requiredShakes)
    }

    override fun onSensorChanged(event: SensorEvent) {
        detector.onSensorChanged(event)
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
        detector.onAccuracyChanged(sensor, accuracy)
    }

    private fun isSnoozeAllowed(): Boolean {
        if (!snoozeEnabled) return false
        if (!limitSnoozeCount) return true
        return currentSnoozeCount < maxSnoozeCount
    }

    private fun performGestureAction(action: String) {
        when (action) {
            GESTURE_ACTION_DISMISS -> {
                if (challengeStop) {
                    AppLogger.i(TAG, "Alarm dismissal by gesture blocked by challenge for alarm $alarmId ($alarmName)")
                    return
                }
                AppLogger.i(TAG, "Alarm dismissed by gesture for alarm $alarmId ($alarmName)")
                PreAlarmReceiver.dismissNotification(this, alarmId)
                stopSelf()
            }

            GESTURE_ACTION_SNOOZE -> {
                if (isSnoozeAllowed()) {
                    if (challengeSnooze && (currentSnoozeCount + 1) >= challengeSnoozeNth) {
                        AppLogger.i(TAG, "Alarm snoozing by gesture blocked by challenge for alarm $alarmId ($alarmName)")
                        return
                    }
                    AppLogger.i(
                        TAG,
                        "Alarm snoozed by gesture for alarm $alarmId ($alarmName) ($snoozeMinutes min, count=${currentSnoozeCount + 1})"
                    )
                    snoozeAlarm(snoozeMinutes)
                } else {
                    AppLogger.i(
                        TAG,
                        "Gesture action=snooze but snoozing is disabled or limit reached for alarm $alarmId ($alarmName) (count=$currentSnoozeCount)"
                    )
                }
            }

            else -> AppLogger.i(TAG, "Gesture action=$action, no effect for alarm $alarmId ($alarmName)")
        }
    }

    private fun startVibration() {
        synchronized(this) {
            if (isDestroyed) {
                AppLogger.i(TAG, "startVibration: Service already destroyed for alarm $alarmId ($alarmName), skipping")
                return
            }
            if (!vibrateEnabled) {
                AppLogger.i(TAG, "Vibration disabled for alarm $alarmId ($alarmName)")
                return
            }
            vibrator?.cancel()
            val vm = getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vibrator = vm.defaultVibrator

            if (fadeInVibrationSeconds > 0) {
                scheduleVibrationFadeIn(fadeInVibrationSeconds)
            } else {
                val pattern = longArrayOf(0, 500, 500)
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            }
        }
    }

    private fun scheduleVibrationFadeIn(fadeInSeconds: Int) {
        fadeInVibrationRunnable?.let { mainHandler.removeCallbacks(it) }
        val steps = fadeInSeconds * 2 // half second steps
        val intervalMs = 500L
        var step = 1
        val runnable = object : Runnable {
            override fun run() {
                if (isDestroyed || !vibrateEnabled) return
                val fraction = step.toFloat() / steps
                val amplitude = (1 + 254 * fraction).toInt().coerceIn(1, 255)

                try {
                    vibrator?.vibrate(VibrationEffect.createOneShot(400, amplitude))
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Failed to vibrate with amplitude $amplitude", e)
                }

                step++
                if (step <= steps) {
                    mainHandler.postDelayed(this, intervalMs)
                } else {
                    val pattern = longArrayOf(0, 500, 500)
                    vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
                }
            }
        }
        fadeInVibrationRunnable = runnable
        mainHandler.post(runnable)
    }

    private fun snoozeAlarm(minutes: Int) {
        WebhookWorker.triggerWebhooks(this, webhooksOnSnooze)
        val snoozeMs = minutes * 60 * 1000L
        val triggerAt = System.currentTimeMillis() + snoozeMs
        val alarmMgr = getSystemService(ALARM_SERVICE) as AlarmManager

        val intent = Intent(this, AlarmReceiver::class.java).apply {
            action = "app.your-alarm.ALARM_TRIGGER"
            putExtra(AlarmReceiver.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmReceiver.EXTRA_SNOOZE_COUNT, currentSnoozeCount + 1)
        }
        val requestCode = alarmId.mod(100_000_000L).toInt()
        val pi = PendingIntent.getBroadcast(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            alarmMgr.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, pi), pi)
            AppLogger.i(TAG, "Alarm $alarmId snoozed until ${AppLogger.formatTime(triggerAt)}")
        } catch (e: SecurityException) {
            AppLogger.e(TAG, "Failed to schedule snooze exact alarm $alarmId - exact alarm permission missing", e)
        }

        showSnoozeNotification(minutes)
        stopSelf()
    }

    private fun showSnoozeNotification(minutes: Int) {
        val nextRingTime = LocalTime.now().plusMinutes(minutes.toLong())
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, nextRingTime.hour)
            set(Calendar.MINUTE, nextRingTime.minute)
        }
        val formattedTime = android.text.format.DateFormat.getTimeFormat(this).format(cal.time)

        val stopIntent = PendingIntent.getBroadcast(
            this,
            alarmId.mod(100_000_000L).toInt() + 5000,
            Intent(this, PreAlarmReceiver::class.java).apply {
                action = PreAlarmReceiver.ACTION_DISABLE_ALARM
                putExtra(PreAlarmReceiver.EXTRA_ALARM_ID, alarmId)
                putExtra(PreAlarmReceiver.EXTRA_ALARM_DATE, LocalDate.now().toString())
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, PreAlarmReceiver.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(
                getString(
                    R.string.snooze_notification_title,
                    alarmName.ifEmpty { getString(R.string.bridge_day_default_alarm_name) })
            )
            .setContentText(getString(R.string.snooze_notification_message, formattedTime))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.dismiss),
                stopIntent
            )
            .setOngoing(true)
            .setAutoCancel(false)
            .build()

        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.notify("snooze_$alarmId", 3001, notification)
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "YourAlarm:AlarmWakeLock"
        ).also { it.acquire(10 * 60 * 1000L) }
        AppLogger.i(TAG, "WakeLock acquired (PARTIAL_WAKE_LOCK)")
    }

    private fun scheduleMaxRingAutoStop(maxRingMinutes: Int?) {
        cancelMaxRingAutoStop()
        if (maxRingMinutes == null) return
        val delayMs = maxRingMinutes * 60_000L
        val runnable = Runnable {
            AppLogger.i(TAG, "Stopping alarm $alarmId ($alarmName) after max ring duration (${maxRingMinutes}m)")
            PreAlarmReceiver.dismissNotification(this, alarmId)
            stopSelf()
        }
        maxRingStopRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelMaxRingAutoStop() {
        maxRingStopRunnable?.let { mainHandler.removeCallbacks(it) }
        maxRingStopRunnable = null
    }

    override fun onDestroy() {
        synchronized(this) {
            isDestroyed = true
            super.onDestroy()
            AppLogger.i(TAG, "Service destroyed for alarm $alarmId ($alarmName)")
            sendBroadcast(Intent(ACTION_STOP_WAKE).setPackage(packageName))
            player.stop()
            detector.stop()
            fadeInVibrationRunnable?.let { mainHandler.removeCallbacks(it) }
            fadeInVibrationRunnable = null
            cancelMaxRingAutoStop()
            serviceScope.cancel()
            vibrator?.cancel()
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(name: String): Notification {
        val fullScreenIntent = PendingIntent.getActivity(
            this, REQUEST_CODE_FULL_SCREEN,
            createWakeScreenIntent(name),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = if (challengeStop) {
            val intent = createWakeScreenIntent(name).apply {
                action = "app.your-alarm.WAKE_SCREEN_${alarmId}_stop"
                putExtra("direct_challenge_stop", true)
            }
            PendingIntent.getActivity(
                this,
                REQUEST_CODE_STOP,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            PendingIntent.getService(
                this, REQUEST_CODE_STOP,
                Intent(this, AlarmService::class.java).apply {
                    action = ACTION_STOP
                    putExtra(AlarmReceiver.EXTRA_ALARM_ID, alarmId)
                    putExtra("webhooks_on_start", webhooksOnStart)
                    putExtra("webhooks_on_stop", webhooksOnStop)
                    putExtra("webhooks_on_snooze", webhooksOnSnooze)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val contentIntent = PendingIntent.getActivity(
            this, REQUEST_CODE_CONTENT,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(getString(R.string.alarm_ringing))
            .setContentText(name)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(contentIntent)
            .setFullScreenIntent(fullScreenIntent, true)
            .addAction(android.R.drawable.ic_delete, getString(R.string.dismiss), stopIntent)
            .setOngoing(true)
            .setAutoCancel(false)
            .setDefaults(0)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        if (isSnoozeAllowed()) {
            val snoozeIntent =
                if (challengeSnooze && (currentSnoozeCount + 1) >= challengeSnoozeNth) {
                    val intent = createWakeScreenIntent(name).apply {
                        action = "app.your-alarm.WAKE_SCREEN_${alarmId}_snooze"
                        putExtra("direct_challenge_snooze", true)
                    }
                    PendingIntent.getActivity(
                        this,
                        REQUEST_CODE_SNOOZE,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                } else {
                    PendingIntent.getService(
                        this, REQUEST_CODE_SNOOZE,
                        Intent(this, AlarmService::class.java).apply {
                            action = ACTION_SNOOZE
                            putExtra(AlarmReceiver.EXTRA_ALARM_ID, alarmId)
                            putExtra(EXTRA_SNOOZE_MINUTES, snoozeMinutes)
                            putExtra(AlarmReceiver.EXTRA_SNOOZE_COUNT, currentSnoozeCount)
                        },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                }
            builder.addAction(
                android.R.drawable.ic_media_pause,
                resources.getQuantityString(
                    R.plurals.snooze_minutes_label,
                    snoozeMinutes,
                    snoozeMinutes
                ),
                snoozeIntent
            )
        }
        return builder.build()
    }

    private fun createWakeScreenIntent(name: String): Intent {
        return Intent(this, WakeScreenActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
            action = "app.your-alarm.WAKE_SCREEN_${alarmId}_$currentSnoozeCount"
            putExtra(AlarmReceiver.EXTRA_ALARM_ID, alarmId)
            putExtra("alarm_name", name)
            putExtra("snooze_enabled", isSnoozeAllowed())
            putExtra("stop_button_size", stopButtonSize)
            putExtra("snooze_button_size", snoozeButtonSize)
            putExtra("stop_button_at_top", stopButtonAtTop)
            putExtra("stop_button_color", stopButtonColor)
            putExtra("snooze_button_color", snoozeButtonColor)
            putExtra("challenge_stop", challengeStop)
            putExtra("challenge_snooze", challengeSnooze)
            putExtra("challenge_snooze_nth", challengeSnoozeNth)
            putExtra("selected_challenges_stop", selectedChallengesStop)
            putExtra("selected_challenges_snooze", selectedChallengesSnooze)
            putExtra("webhooks_on_start", webhooksOnStart)
            putExtra("webhooks_on_stop", webhooksOnStop)
            putExtra("webhooks_on_snooze", webhooksOnSnooze)
            if (isSnoozeAllowed()) {
                putExtra("snooze_minutes", snoozeMinutes)
                putExtra(AlarmReceiver.EXTRA_SNOOZE_COUNT, currentSnoozeCount)
            }
        }
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.alarm_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = getString(R.string.alarm_channel_description)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
        }
        nm.createNotificationChannel(channel)
    }
}
