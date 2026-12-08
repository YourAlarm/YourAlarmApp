package app.youralarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.youralarm.data.Alarm
import app.youralarm.data.AppDatabase
import app.youralarm.data.HolidayRepository
import app.youralarm.data.Pause
import app.youralarm.data.decodeHiddenOptionValue
import app.youralarm.data.enabledDaysOfWeek
import app.youralarm.data.getHourForDay
import app.youralarm.data.getMinuteForDay
import app.youralarm.data.isHiddenOptionEnabled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Helper class to schedule and cancel alarms using [AlarmManager].
 * Handles recurring, one-time, and custom schedule alarms, taking into account
 * holiday skipping and user-defined pauses.
 */
class AlarmScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val db = AppDatabase.getInstance(context)
    private val holidayRepo = HolidayRepository(context)

    companion object {
        private const val TAG = "AlarmScheduler"
        private const val REQUEST_CODE_MODULO = 100_000_000L
        private const val OFFSET_ALARM = 0
        private const val OFFSET_PRE_ALARM_BROADCAST = 100_000_000
    }

    suspend fun scheduleAll(): Boolean = withContext(Dispatchers.IO) {
        var allSuccess = true
        val alarms = db.alarmDao().getAllAlarmsList()
        alarms.forEach { alarm ->
            if (alarm.isEnabled) {
                if (!scheduleNext(alarm)) {
                    allSuccess = false
                }
            } else {
                cancel(alarm)
            }
        }
        updateWidgets()
        allSuccess
    }

    suspend fun scheduleNext(alarm: Alarm): Boolean = withContext(Dispatchers.IO) {
        if (!alarm.isEnabled) {
            cancel(alarm)
            return@withContext true
        }

        val today = LocalDate.now()
        db.alarmDao().deletePastEvents(alarm.id, today)

        val triggerDateTime = computeNextTriggerDateTime(alarm)
        if (triggerDateTime == null) {
            AppLogger.i(TAG, "No next trigger time for alarm ${alarm.id} (${alarm.name}) within search window")
            cancel(alarm)
            if (alarm.type == Alarm.TYPE_ONETIME) {
                db.alarmDao().updateAlarm(alarm.copy(isEnabled = false))
            }
            return@withContext true
        }
        val triggerTime = triggerDateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val pendingIntent = buildPendingIntent(alarm)
        var scheduledSuccessfully = true
        try {
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(triggerTime, pendingIntent),
                pendingIntent
            )
            AppLogger.i(TAG, "Alarm ${alarm.id} (${alarm.name}) scheduled at ${AppLogger.formatTime(triggerTime)}")
        } catch (e: SecurityException) {
            AppLogger.e(TAG, "Failed to schedule exact alarm ${alarm.id} (${alarm.name}) - exact alarm permission missing", e)
            scheduledSuccessfully = false
        }

        if (scheduledSuccessfully) {
            if (alarm.enablePreAlarmNotification) {
                schedulePreAlarm(alarm, triggerDateTime)
            } else {
                cancelPreAlarm(alarm)
            }
        }

        updateWidgets()
        scheduledSuccessfully
    }

    private fun schedulePreAlarm(alarm: Alarm, alarmDateTime: LocalDateTime) {
        val now = LocalDateTime.now()
        val preAlarmDateTime = alarmDateTime.minusMinutes(alarm.preAlarmMinutes.toLong())

        if (preAlarmDateTime.isBefore(now)) {
            if (alarmDateTime.isAfter(now)) {
                AppLogger.i(TAG, "Within pre-alarm window for alarm ${alarm.id} (${alarm.name}), showing notification immediately")
                val intent = Intent(context, PreAlarmReceiver::class.java).apply {
                    action = PreAlarmReceiver.ACTION_SHOW_PRE_ALARM
                    putExtra(PreAlarmReceiver.EXTRA_ALARM_ID, alarm.id)
                    putExtra(PreAlarmReceiver.EXTRA_ALARM_TIME, alarmDateTime.toLocalTime().toString())
                    putExtra(PreAlarmReceiver.EXTRA_ALARM_DATE, alarmDateTime.toLocalDate().toString())
                }
                context.sendBroadcast(intent)
            } else {
                AppLogger.i(TAG, "Pre-alarm for alarm ${alarm.id} (${alarm.name}) is in the past, skipping")
            }
            cancelPreAlarm(alarm)
            return
        }

        // Future pre-alarm: ensure any currently showing notification for this alarm is removed
        PreAlarmReceiver.dismissNotification(context, alarm.id)
        PreAlarmReceiver.dismissSnoozeNotification(context, alarm.id)

        val triggerTime = preAlarmDateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val pendingIntent = buildPreAlarmPendingIntent(alarm, alarmDateTime)
        
        try {
            if (!alarmManager.canScheduleExactAlarms()) {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )
            } else {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )
            }
            AppLogger.i(TAG, "Pre-alarm for alarm ${alarm.id} (${alarm.name}) scheduled at ${AppLogger.formatTime(triggerTime)}")
        } catch (e: SecurityException) {
            AppLogger.e(TAG, "Failed to schedule pre-alarm ${alarm.id} (${alarm.name}) - exact alarm permission missing", e)
        }
    }

    fun cancel(alarm: Alarm) {
        val pendingIntent = buildPendingIntent(alarm)
        alarmManager.cancel(pendingIntent)
        cancelPreAlarm(alarm)
        updateWidgets()
    }

    private fun cancelPreAlarm(alarm: Alarm) {
        val pendingIntent = buildPreAlarmPendingIntent(alarm, LocalDateTime.now()) // LocalDateTime doesn't matter for cancel
        alarmManager.cancel(pendingIntent)
        PreAlarmReceiver.dismissNotification(context, alarm.id)
        PreAlarmReceiver.dismissSnoozeNotification(context, alarm.id)
    }

    private fun updateWidgets() {
        CountdownWidget.updateAll(context)
        AlarmTimeWidget.updateAll(context)
    }

    private fun buildPendingIntent(alarm: Alarm): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = "app.your-alarm.ALARM_TRIGGER"
            putExtra(AlarmReceiver.EXTRA_ALARM_ID, alarm.id)
        }
        // Use a modulo to ensure the request code is within a safe range for regular alarms
        val requestCode = alarm.id.mod(REQUEST_CODE_MODULO).toInt() + OFFSET_ALARM
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildPreAlarmPendingIntent(alarm: Alarm, alarmDateTime: LocalDateTime): PendingIntent {
        val intent = Intent(context, PreAlarmReceiver::class.java).apply {
            action = PreAlarmReceiver.ACTION_SHOW_PRE_ALARM
            putExtra(PreAlarmReceiver.EXTRA_ALARM_ID, alarm.id)
            putExtra(PreAlarmReceiver.EXTRA_ALARM_TIME, alarmDateTime.toLocalTime().toString())
            putExtra(PreAlarmReceiver.EXTRA_ALARM_DATE, alarmDateTime.toLocalDate().toString())
        }
        // Use a different range for pre-alarms to avoid collisions and prevent Int overflow
        val requestCode = alarm.id.mod(REQUEST_CODE_MODULO).toInt() + OFFSET_PRE_ALARM_BROADCAST
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    suspend fun computeNextTrigger(alarm: Alarm): Long? =
        computeNextTriggerDateTime(alarm)?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()

    suspend fun computeNextTriggerDateTime(alarm: Alarm): LocalDateTime? = withContext(Dispatchers.IO) {
        val now = LocalDateTime.now()
        val pauses = db.pauseDao().getPausesForAlarm(alarm.id)

        if (alarm.type == Alarm.TYPE_ONETIME) {
            val localDate = alarm.oneTimeDate ?: return@withContext null
            return@withContext checkTriggerForDate(alarm, localDate, now, pauses = pauses)
        }

        if (alarm.type == Alarm.TYPE_RECURRING) {
            val enabledDays = alarm.enabledDaysOfWeek()
            if (enabledDays.isEmpty()) return@withContext null

            // Search up to 400 days ahead, starting TODAY
            for (i in 0 until 400) {
                val localDate = LocalDate.now().plusDays(i.toLong())

                // 1. Day of week check
                val dayOfWeekValue = localDate.dayOfWeek.value // 1 (Mon) to 7 (Sun)
                val calendarDayOfWeek = when (dayOfWeekValue) {
                    7 -> 1 // Sunday
                    else -> dayOfWeekValue + 1
                }
                if (calendarDayOfWeek !in enabledDays) continue

                val trigger = checkTriggerForDate(alarm, localDate, now, pauses = pauses)
                if (trigger != null) return@withContext trigger
            }
        } else if (alarm.type == Alarm.TYPE_CUSTOM_SCHEDULE) {
            if (alarm.customScheduleDays <= 0) return@withContext null
            val startDate = alarm.customScheduleStartDate

            for (i in 0 until 400) {
                val localDate = LocalDate.now().plusDays(i.toLong())
                if (localDate.isBefore(startDate)) continue

                val daysBetween = java.time.temporal.ChronoUnit.DAYS.between(startDate, localDate)
                val dayIndex = (daysBetween % alarm.customScheduleDays).toInt()

                // Check bitmask for custom schedule
                if (alarm.daysBitmask and (1 shl dayIndex) == 0) continue

                val trigger = checkTriggerForDate(alarm, localDate, now, dayIndex, pauses)
                if (trigger != null) return@withContext trigger
            }
        }
        null
    }

    private suspend fun checkTriggerForDate(
        alarm: Alarm,
        localDate: LocalDate,
        now: LocalDateTime,
        dayIndexOverride: Int? = null,
        pauses: List<Pause> = emptyList()
    ): LocalDateTime? {
        val event = db.alarmDao().getEventOverride(alarm.id, localDate)
        if (event != null && event.isDisabled) return null

        if (event == null) {
            // Holiday skip
            val isPublicHoliday = alarm.holidayCountry.isHiddenOptionEnabled() &&
                holidayRepo.isHoliday(
                    localDate,
                    alarm.holidayCountry.decodeHiddenOptionValue(),
                    alarm.holidayRegion
                )
            if (isPublicHoliday) return null

            val isSchoolHoliday = alarm.schoolHolidayCountry.isHiddenOptionEnabled() &&
                holidayRepo.isSchoolHoliday(
                    localDate,
                    alarm.schoolHolidayCountry.decodeHiddenOptionValue(),
                    alarm.schoolHolidayRegion
                )
            if (isSchoolHoliday) return null

            // Pause check
            val isPaused = pauses.any { pause ->
                val startLocalDate = pause.startDate
                val endLocalDate = pause.endDate
                !localDate.isBefore(startLocalDate) && !localDate.isAfter(endLocalDate)
            }
            if (isPaused) return null
        }

        val triggerTime = if (event != null && event.overrideHour != null && event.overrideMinute != null) {
            LocalDateTime.of(localDate, LocalTime.of(event.overrideHour, event.overrideMinute))
        } else {
            val dayIndex = dayIndexOverride ?: (localDate.dayOfWeek.value - 1)
            val h = alarm.getHourForDay(dayIndex)
            val m = alarm.getMinuteForDay(dayIndex)
            LocalDateTime.of(localDate, LocalTime.of(h, m))
        }

        // 4. Check if this trigger is in the future
        return if (triggerTime.isAfter(now)) triggerTime else null
    }
}
