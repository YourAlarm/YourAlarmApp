package app.youralarm

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.youralarm.data.Alarm
import app.youralarm.data.AlarmEvent
import app.youralarm.data.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.util.Calendar

class PreAlarmReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "PreAlarmReceiver"
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_ALARM_TIME = "alarm_time" // String ISO LocalTime
        const val EXTRA_ALARM_DATE = "alarm_date" // String ISO LocalDate
        const val ACTION_SHOW_PRE_ALARM = "app.your-alarm.SHOW_PRE_ALARM"
        const val ACTION_DISABLE_ALARM = "app.your-alarm.DISABLE_ALARM_FOR_DATE"

        const val CHANNEL_ID = "pre_alarm_channel"

        private const val REQUEST_CODE_MODULO = 100_000_000L
        private const val OFFSET_CONTENT = 200_000_000
        private const val OFFSET_DISABLE = 300_000_000
        private const val OFFSET_CHANGE_TIME = 400_000_000

        const val EXTRA_AUTO_OPEN_TIME_PICKER_ALARM_ID = "auto_open_alarm_id"
        const val EXTRA_AUTO_OPEN_TIME_PICKER_DATE = "auto_open_date"

        fun dismissNotification(context: Context, alarmId: Long) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel("pre_alarm_$alarmId", 2001)
        }

        fun dismissSnoozeNotification(context: Context, alarmId: Long) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel("snooze_$alarmId", 3001)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
        if (alarmId < 0) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_SHOW_PRE_ALARM -> {
                        val timeStr = intent.getStringExtra(EXTRA_ALARM_TIME) ?: return@launch
                        val dateStr = intent.getStringExtra(EXTRA_ALARM_DATE) ?: return@launch
                        showNotification(context, alarmId, timeStr, dateStr)
                    }

                    ACTION_DISABLE_ALARM -> {
                        val dateStr = intent.getStringExtra(EXTRA_ALARM_DATE) ?: return@launch
                        disableAlarmForDate(context, alarmId, dateStr)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun showNotification(
        context: Context,
        alarmId: Long,
        timeStr: String,
        dateStr: String
    ) {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            AppLogger.w(TAG, "Notification permission missing; pre-alarm notification skipped")
            return
        }

        val db = AppDatabase.getInstance(context)
        val alarm = db.alarmDao().getAlarmById(alarmId) ?: return

        createNotificationChannel(context)

        val alarmName =
            alarm.name.ifEmpty { context.getString(R.string.bridge_day_default_alarm_name) }
        val localTime = LocalTime.parse(timeStr)
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, localTime.hour)
            set(Calendar.MINUTE, localTime.minute)
        }
        val formattedTime = android.text.format.DateFormat.getTimeFormat(context).format(cal.time)

        val contentIntent = PendingIntent.getActivity(
            context,
            alarmId.mod(REQUEST_CODE_MODULO).toInt() + OFFSET_CONTENT,
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(MainActivity.EXTRA_SELECT_TAB, MainActivity.TAB_UPCOMING)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disableIntent = PendingIntent.getBroadcast(
            context,
            alarmId.mod(REQUEST_CODE_MODULO).toInt() + OFFSET_DISABLE,
            Intent(context, PreAlarmReceiver::class.java).apply {
                action = ACTION_DISABLE_ALARM
                putExtra(EXTRA_ALARM_ID, alarmId)
                putExtra(EXTRA_ALARM_DATE, dateStr)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val changeTimeIntent = PendingIntent.getActivity(
            context,
            alarmId.mod(REQUEST_CODE_MODULO).toInt() + OFFSET_CHANGE_TIME,
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(MainActivity.EXTRA_SELECT_TAB, MainActivity.TAB_UPCOMING)
                putExtra(EXTRA_AUTO_OPEN_TIME_PICKER_ALARM_ID, alarmId)
                putExtra(EXTRA_AUTO_OPEN_TIME_PICKER_DATE, dateStr)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disableOrSkip = if (alarm.type == Alarm.TYPE_ONETIME) {
            context.getString(R.string.disable)
        } else {
            context.getString(R.string.skip)
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(alarmName)
            .setContentText(
                context.getString(
                    R.string.pre_alarm_notification_message,
                    formattedTime
                )
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(contentIntent)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                disableOrSkip,
                disableIntent
            )
            .addAction(
                android.R.drawable.ic_menu_edit,
                context.getString(R.string.change_time),
                changeTimeIntent
            )
            .setAutoCancel(true)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify("pre_alarm_$alarmId", 2001, notification)
    }

    private suspend fun disableAlarmForDate(context: Context, alarmId: Long, dateStr: String) {
        val db = AppDatabase.getInstance(context)
        val alarm = db.alarmDao().getAlarmById(alarmId) ?: return

        if (alarm.type == Alarm.TYPE_ONETIME) {
            db.alarmDao().updateAlarm(alarm.copy(isEnabled = false))
            Handler(Looper.getMainLooper()).post {
                AlarmUtils.showStatusToast(context, alarm, false)
            }
        } else {
val date = try {
    LocalDate.parse(dateStr)
} catch (e: Exception) {
    AppLogger.e(TAG, "Failed to parse date $dateStr", e)
    return
}
val existing = db.alarmDao().getEventOverride(alarmId, date)
            val event =
                (existing ?: AlarmEvent(alarmId = alarmId, date = date)).copy(isDisabled = true)
            db.alarmDao().insertOrUpdateEvent(event)
        }

        // Trigger webhooks for stopping an alarm since it was dismissed from snooze or pre-alarm
        WebhookWorker.triggerWebhooks(context, alarm.webhooksOnStop)

        // Re-schedule alarm to pick up the change
        val updatedAlarm = db.alarmDao().getAlarmById(alarmId) ?: alarm
        val scheduled = AlarmScheduler(context).scheduleNext(updatedAlarm)
        if (scheduled) {
            AppLogger.i(TAG, "Rescheduled alarm ${updatedAlarm.id} (${updatedAlarm.name}) after pre-alarm dismissal")
        } else {
            AppLogger.e(TAG, "Failed to reschedule alarm ${updatedAlarm.id} (${updatedAlarm.name}) after pre-alarm dismissal")
        }

        // Cancel the notifications
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel("pre_alarm_$alarmId", 2001)
        nm.cancel("snooze_$alarmId", 3001)
    }

    private fun createNotificationChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.pre_alarm_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.pre_alarm_channel_description)
            setSound(null, null)
            enableVibration(false)
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }
}
