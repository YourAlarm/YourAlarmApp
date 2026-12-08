package app.youralarm

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import app.youralarm.data.Alarm
import app.youralarm.data.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * BroadcastReceiver that receives alarm triggers from [AlarmManager].
 * Responsible for starting [AlarmService] to ring the alarm.
 * Also handles immediate alarm triggers from notifications or gestures.
 */
class AlarmReceiver : BroadcastReceiver() {

    companion object {
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_SNOOZE_COUNT = "snooze_count"
        private const val TAG = "AlarmReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
        val snoozeCount = intent.getIntExtra(EXTRA_SNOOZE_COUNT, 0)
        if (alarmId < 0) {
            AppLogger.w(TAG, "Received alarm with invalid id, ignoring")
            return
        }

        // Re-schedule next occurrence and start service with alarm info
        val pendingResult = goAsync()
        Thread {
            runBlocking(Dispatchers.IO) {
                try {
                    val db = AppDatabase.getInstance(context)
                    var alarm = db.alarmDao().getAlarmById(alarmId)
                    val isMissingInDb = alarm == null
                    if (isMissingInDb) {
                        AppLogger.e(TAG, "Alarm $alarmId not found in DB; using emergency defaults for ringing")
                        alarm = Alarm(id = alarmId, name = context.getString(R.string.bridge_day_default_alarm_name))
                    }
                    
                    AppLogger.i(TAG, "onReceive alarmId=$alarmId (${alarm.name}) snoozeCount=$snoozeCount")
                    // Allow snoozed triggers even if the alarm is disabled (for one-time alarms)
                    if (alarm.isEnabled || (snoozeCount > 0 && alarm.type == Alarm.TYPE_ONETIME)) {
                            val serviceIntent = Intent(context, AlarmService::class.java).apply {
                                putExtra(EXTRA_ALARM_ID, alarmId)
                                putExtra(EXTRA_SNOOZE_COUNT, snoozeCount)
                                putExtra("alarm_name", alarm.name)
                                putExtra("snooze_enabled", alarm.snoozeEnabled)
                                putExtra("snooze_minutes", alarm.snoozeMinutes)
                                putExtra("stop_button_size", alarm.stopButtonSize)
                                putExtra("snooze_button_size", alarm.snoozeButtonSize)
                                putExtra("stop_button_at_top", alarm.stopButtonAtTop)
                                putExtra("stop_button_color", alarm.stopButtonColor)
                                putExtra("snooze_button_color", alarm.snoozeButtonColor)
                                putExtra("challenge_stop", alarm.challengeStop)
                                putExtra("challenge_snooze", alarm.challengeSnooze)
                                putExtra("challenge_snooze_nth", alarm.challengeSnoozeNth)
                                putExtra("selected_challenges_stop", alarm.selectedChallengesStop)
                                putExtra("selected_challenges_snooze", alarm.selectedChallengesSnooze)
                                putExtra("webhooks_on_start", alarm.webhooksOnStart)
                                putExtra("webhooks_on_stop", alarm.webhooksOnStop)
                                putExtra("webhooks_on_snooze", alarm.webhooksOnSnooze)
                                putExtra("shake_action", alarm.shakeAction)
                                putExtra("flip_action", alarm.flipAction)
                                putExtra("shake_count", alarm.shakeCount)
                                putExtra("vibrate_enabled", alarm.vibrate)
                                putExtra("fade_in_vibration_seconds", alarm.fadeInVibrationSeconds)
                                putExtra("play_sound_enabled", alarm.playSound)
                                putExtra("sound_uri", alarm.soundUri)
                                putExtra("volume", alarm.volume)
                                putExtra("fade_in_seconds", alarm.fadeInSeconds)
                                putExtra("use_max_ring_duration", alarm.useMaxRingDuration)
                                putExtra("max_ring_duration_minutes", alarm.maxRingDurationMinutes)
                                putExtra("shuffle_audio_after_snooze", alarm.shuffleAudioAfterSnooze)
                                putExtra("limit_snooze_count", alarm.limitSnoozeCount)
                                putExtra("max_snooze_count", alarm.maxSnoozeCount)
                            }
                            ContextCompat.startForegroundService(context, serviceIntent)
                            AppLogger.i(TAG, "Foreground service start requested for alarm ${alarm.id} (${alarm.name})")

                            PreAlarmReceiver.dismissSnoozeNotification(context, alarmId)
                            if (!isMissingInDb) {
                                val scheduled = AlarmScheduler(context).scheduleNext(alarm)
                                if (scheduled) {
                                    AppLogger.i(TAG, "Next occurrence scheduled for alarm ${alarm.id} (${alarm.name})")
                                } else {
                                    AppLogger.e(TAG, "Failed to schedule next occurrence for alarm ${alarm.id} (${alarm.name}) - exact alarm permission missing")
                                }
                            } else {
                                // Safety: Ensure this "ghost" alarm is purged from AlarmManager so it doesn't ring again
                                AlarmScheduler(context).cancel(alarm)
                                AppLogger.w(TAG, "Ghost alarm $alarmId purged from AlarmManager")
                            }
                        } else {
                            AppLogger.i(TAG, "Alarm ${alarm.id} (${alarm.name}) is disabled, skipping service start")
                        }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Failed to handle alarm $alarmId", e)
                } finally {
                    pendingResult.finish()
                }
            }
        }.start()
    }
}
