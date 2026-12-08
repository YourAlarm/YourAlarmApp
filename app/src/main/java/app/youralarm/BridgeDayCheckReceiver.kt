package app.youralarm

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import app.youralarm.data.Alarm
import app.youralarm.data.AlarmDao
import app.youralarm.data.AlarmEvent
import app.youralarm.data.AppDatabase
import app.youralarm.data.HolidayRepository
import app.youralarm.data.decodeHiddenOptionValue
import app.youralarm.data.enabledDaysOfWeek
import app.youralarm.data.isHiddenOptionEnabled
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Calendar

class BridgeDayCheckReceiver : BroadcastReceiver() {

    companion object {
        private const val ACTION_CHECK_BRIDGE_DAY = "app.your-alarm.action.CHECK_BRIDGE_DAY"
        private const val ACTION_DISABLE_TOMORROW_ALARM =
            "app.your-alarm.action.DISABLE_TOMORROW_ALARM"
        private const val DISABLE_INTENT_DATA_PREFIX = "your-alarm://bridge-day/disable"
        private const val EXTRA_ALARM_ID = "extra_alarm_id"
        private const val EXTRA_DATE = "extra_date"
        private const val EXTRA_NOTIFICATION_TAG = "extra_notification_tag"
        private const val EXTRA_CHECK_HOUR = "extra_check_hour"
        private const val EXTRA_CHECK_MINUTE = "extra_check_minute"
        private const val CHECK_REQUEST_CODE = 42000
        private const val NOTIFICATION_ID = 42001
        private const val OPEN_UPCOMING_REQUEST_CODE_OFFSET = 42002
        private const val DISABLE_ACTION_REQUEST_CODE_OFFSET = 42003
        private const val CHANNEL_ID = "bridge_day_suggestions"
        private const val CHANNEL_NAME = "Bridge day suggestions"
        private const val CHANNEL_DESCRIPTION =
            "Checks one-day alarms and offers quick disable actions"
        private const val TAG = "BridgeDayCheckReceiver"

        fun scheduleNextCheck(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val now = LocalDateTime.now()
            val allAlarms = runCatching {
                runBlocking { AppDatabase.getInstance(context).alarmDao().getAllAlarmsList() }
            }.getOrElse { e ->
                AppLogger.e(TAG, "Failed to fetch alarms for bridge day check", e)
                return
            }
            val reminderTimes = allAlarms
                .asSequence()
                .filter { it.isEnabled && it.useBridgeDayCheck && (it.holidayCountry.isHiddenOptionEnabled() || it.schoolHolidayCountry.isHiddenOptionEnabled()) }
                .mapNotNull { alarm ->
                    runCatching {
                        LocalTime.of(alarm.bridgeDayReminderHour, alarm.bridgeDayReminderMinute)
                    }.getOrNull()
                }
                .toSet()

            if (reminderTimes.isEmpty()) {
                alarmManager.cancel(buildCheckPendingIntent(context))
                AppLogger.i(TAG, "Bridge-day check cancelled (no eligible alarms)")
                return
            }

            val next = reminderTimes
                .map { reminderTime ->
                    var candidate = LocalDate.now().atTime(reminderTime)
                    if (!candidate.isAfter(now)) {
                        candidate = candidate.plusDays(1)
                    }
                    candidate
                }
                .minOrNull() ?: return

            val pendingIntent = buildCheckPendingIntent(
                context = context,
                hour = next.hour,
                minute = next.minute
            )
            val triggerAtMillis = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            try {
                if (!alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                } else {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                }
                AppLogger.i(TAG, "Next bridge-day check scheduled at ${AppLogger.formatTime(triggerAtMillis)}")
            } catch (e: SecurityException) {
                AppLogger.e(TAG, "Failed to schedule bridge-day check - exact alarm permission missing", e)
            }
        }

        private fun buildCheckPendingIntent(
            context: Context,
            hour: Int = 20,
            minute: Int = 0
        ): PendingIntent {
            val intent = Intent(context, BridgeDayCheckReceiver::class.java).apply {
                action = ACTION_CHECK_BRIDGE_DAY
                putExtra(EXTRA_CHECK_HOUR, hour)
                putExtra(EXTRA_CHECK_MINUTE, minute)
            }
            return PendingIntent.getBroadcast(
                context,
                CHECK_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                when (intent.action) {
                    ACTION_DISABLE_TOMORROW_ALARM -> disableTomorrowAlarm(context, intent)
                    ACTION_CHECK_BRIDGE_DAY -> runBridgeDayCheck(context, intent)
                    null -> runBridgeDayCheck(context, intent)
                    else -> runBridgeDayCheck(context, intent)
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Bridge-day receiver failed for action=${intent.action}", e)
            } finally {
                if (intent.action == ACTION_CHECK_BRIDGE_DAY || intent.action == null) {
                    scheduleNextCheck(context)
                }
                pendingResult.finish()
                scope.cancel()
            }
        }
    }

    private suspend fun runBridgeDayCheck(context: Context, intent: Intent) {
        if (
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            AppLogger.w(TAG, "Notification permission missing; bridge-day notifications skipped")
            return
        }

        val checkHour = intent.getIntExtra(EXTRA_CHECK_HOUR, LocalTime.now().hour)
        val checkMinute = intent.getIntExtra(EXTRA_CHECK_MINUTE, LocalTime.now().minute)
        val db = AppDatabase.getInstance(context)
        val dao = db.alarmDao()
        val holidayRepository = HolidayRepository(context)
        val today = LocalDate.now()
        val tomorrow = today.plusDays(1)
        val dayAfterTomorrow = today.plusDays(2)
        val allAlarms = dao.getAllAlarmsList().filter {
            it.isEnabled &&
                    it.useBridgeDayCheck &&
                    (it.holidayCountry.isHiddenOptionEnabled() || it.schoolHolidayCountry.isHiddenOptionEnabled()) &&
                    it.bridgeDayReminderHour == checkHour &&
                    it.bridgeDayReminderMinute == checkMinute
        }
        if (allAlarms.isEmpty()) return

        val alarmsTomorrow = mutableListOf<AlarmOccurrence>()

        allAlarms.forEach { alarm ->
            val publicHolidayEnabled = alarm.holidayCountry.isHiddenOptionEnabled()
            val schoolHolidayEnabled = alarm.schoolHolidayCountry.isHiddenOptionEnabled()
            val holidayCountry = alarm.holidayCountry.decodeHiddenOptionValue()
            val schoolHolidayCountry = alarm.schoolHolidayCountry.decodeHiddenOptionValue()
            val todayIsPublicHoliday = publicHolidayEnabled && holidayRepository.isHoliday(
                today,
                holidayCountry,
                alarm.holidayRegion
            )
            val tomorrowIsPublicHoliday = publicHolidayEnabled && holidayRepository.isHoliday(
                tomorrow,
                holidayCountry,
                alarm.holidayRegion
            )
            val dayAfterTomorrowIsPublicHoliday =
                publicHolidayEnabled && holidayRepository.isHoliday(
                    dayAfterTomorrow,
                    holidayCountry,
                    alarm.holidayRegion
                )
            val todayIsSchoolHoliday = schoolHolidayEnabled && holidayRepository.isSchoolHoliday(
                today,
                schoolHolidayCountry,
                alarm.schoolHolidayRegion
            )
            val tomorrowIsSchoolHoliday = schoolHolidayEnabled && holidayRepository.isSchoolHoliday(
                tomorrow,
                schoolHolidayCountry,
                alarm.schoolHolidayRegion
            )
            val dayAfterTomorrowIsSchoolHoliday =
                schoolHolidayEnabled && holidayRepository.isSchoolHoliday(
                    dayAfterTomorrow,
                    schoolHolidayCountry,
                    alarm.schoolHolidayRegion
                )

            val tomorrowOccurrence = alarmOccurrenceForDate(
                alarm = alarm,
                dao = dao,
                date = tomorrow,
                useEventOverrides = true,
                dateIsPublicHoliday = tomorrowIsPublicHoliday,
                dateIsSchoolHoliday = tomorrowIsSchoolHoliday
            ) ?: return@forEach

            val hasTodayOccurrence = alarmOccurrenceForDate(
                alarm = alarm,
                dao = dao,
                date = today,
                useEventOverrides = false,
                dateIsPublicHoliday = todayIsPublicHoliday,
                dateIsSchoolHoliday = todayIsSchoolHoliday
            ) != null
            if (hasTodayOccurrence) return@forEach

            val hasDayAfterTomorrowOccurrence = alarmOccurrenceForDate(
                alarm = alarm,
                dao = dao,
                date = dayAfterTomorrow,
                useEventOverrides = false,
                dateIsPublicHoliday = dayAfterTomorrowIsPublicHoliday,
                dateIsSchoolHoliday = dayAfterTomorrowIsSchoolHoliday
            ) != null
            if (hasDayAfterTomorrowOccurrence) return@forEach

            val hasHolidaySuppressedToday = isHolidaySuppressedScheduledAlarm(
                alarm,
                today,
                todayIsPublicHoliday,
                todayIsSchoolHoliday,
                dao
            )
            val hasHolidaySuppressedDayAfterTomorrow =
                isHolidaySuppressedScheduledAlarm(
                    alarm,
                    dayAfterTomorrow,
                    dayAfterTomorrowIsPublicHoliday,
                    dayAfterTomorrowIsSchoolHoliday,
                    dao
                )
            val isIsolatedByHolidaySuppression =
                hasHolidaySuppressedToday || hasHolidaySuppressedDayAfterTomorrow
            if (!isIsolatedByHolidaySuppression) return@forEach

            alarmsTomorrow.add(tomorrowOccurrence)
        }

        if (alarmsTomorrow.isEmpty()) return

        createNotificationChannel(context)
        alarmsTomorrow.forEach { occurrence ->
            val notificationTag = buildNotificationTag(occurrence.alarm.id, tomorrow)
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, occurrence.hour)
                set(Calendar.MINUTE, occurrence.minute)
            }
            val formattedTime = android.text.format.DateFormat.getTimeFormat(context).format(cal.time)
            NotificationManagerCompat.from(context).notify(
                notificationTag,
                NOTIFICATION_ID,
                buildNotification(context, occurrence, tomorrow, notificationTag, formattedTime)
            )
        }
    }

    private suspend fun alarmOccurrenceForDate(
        alarm: Alarm,
        dao: AlarmDao,
        date: LocalDate,
        useEventOverrides: Boolean,
        dateIsPublicHoliday: Boolean,
        dateIsSchoolHoliday: Boolean
    ): AlarmOccurrence? {
        if (!alarm.isEnabled) return null
        if (!isScheduledByRecurringRule(alarm, date)) return null

        val eventOverride =
            if (useEventOverrides) dao.getEventOverride(alarm.id, date) else null
        if (eventOverride != null && eventOverride.isDisabled) return null

        if (eventOverride == null) {
            if (alarm.holidayCountry.isHiddenOptionEnabled() && dateIsPublicHoliday) return null
            if (alarm.schoolHolidayCountry.isHiddenOptionEnabled() && dateIsSchoolHoliday) return null
        }

        val hour = eventOverride?.overrideHour ?: alarm.hour
        val minute = eventOverride?.overrideMinute ?: alarm.minute
        return AlarmOccurrence(alarm = alarm, hour = hour, minute = minute)
    }

    private suspend fun isHolidaySuppressedScheduledAlarm(
        alarm: Alarm,
        date: LocalDate,
        dateIsPublicHoliday: Boolean,
        dateIsSchoolHoliday: Boolean,
        dao: AlarmDao
    ): Boolean {
        if (!isScheduledByRecurringRule(alarm, date)) return false

        val eventOverride = dao.getEventOverride(alarm.id, date)
        if (eventOverride != null) return false // If there's any override, it's not "suppressed by holiday" (it's either explicitly disabled or explicitly enabled)

        return (alarm.holidayCountry.isHiddenOptionEnabled() && dateIsPublicHoliday ||
                alarm.schoolHolidayCountry.isHiddenOptionEnabled() && dateIsSchoolHoliday)
    }

    private fun isScheduledByRecurringRule(alarm: Alarm, date: LocalDate): Boolean {
        val calendarDow = toCalendarDow(date.dayOfWeek.value)
        return calendarDow in alarm.enabledDaysOfWeek()
    }

    private suspend fun disableTomorrowAlarm(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
        val dateStr = intent.getStringExtra(EXTRA_DATE)
        val notificationTag = intent.getStringExtra(EXTRA_NOTIFICATION_TAG)
        if (alarmId < 0 || dateStr.isNullOrBlank()) return

        val date = try { LocalDate.parse(dateStr) } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to parse date $dateStr", e)
            return
        }

        val db = AppDatabase.getInstance(context)
        val dao = db.alarmDao()
        val existing = dao.getEventOverride(alarmId, date)
        if (existing != null) {
            dao.insertOrUpdateEvent(existing.copy(isDisabled = true))
        } else {
            dao.insertOrUpdateEvent(AlarmEvent(alarmId = alarmId, date = date, isDisabled = true))
        }

        val alarm = dao.getAlarmById(alarmId)
        if (alarm != null && alarm.isEnabled) {
            val scheduled = AlarmScheduler(context).scheduleNext(alarm)
            if (scheduled) {
                AppLogger.i(TAG, "Bridge day check rescheduled alarm ${alarm.id} (${alarm.name})")
            } else {
                AppLogger.e(TAG, "Bridge day check failed to reschedule alarm ${alarm.id} (${alarm.name})")
            }
        }

        if (!notificationTag.isNullOrBlank()) {
            NotificationManagerCompat.from(context).cancel(notificationTag, NOTIFICATION_ID)
        }
    }

    private fun toCalendarDow(dayOfWeekValue: Int): Int = when (dayOfWeekValue) {
        7 -> Calendar.SUNDAY
        1 -> Calendar.MONDAY
        2 -> Calendar.TUESDAY
        3 -> Calendar.WEDNESDAY
        4 -> Calendar.THURSDAY
        5 -> Calendar.FRIDAY
        else -> Calendar.SATURDAY
    }

    private fun buildNotification(
        context: Context,
        occurrence: AlarmOccurrence,
        date: LocalDate,
        notificationTag: String,
        formattedTime: String
    ) = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle(context.getString(R.string.bridge_day_notification_title))
        .setContentText(
            context.getString(
                R.string.bridge_day_notification_message,
                occurrence.alarm.name.ifBlank { context.getString(R.string.bridge_day_default_alarm_name) },
                formattedTime
            )
        )
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setAutoCancel(true)
        .setContentIntent(
            buildOpenUpcomingEventsPendingIntent(
                context,
                occurrence.alarm.id,
                date
            )
        )
        .addAction(
            0,
            context.getString(R.string.bridge_day_disable_tomorrow_action),
            buildDisablePendingIntent(context, occurrence.alarm.id, date, notificationTag)
        )
        .build()

    private fun buildOpenUpcomingEventsPendingIntent(
        context: Context,
        alarmId: Long,
        date: LocalDate
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_SELECT_TAB, MainActivity.TAB_UPCOMING)
        }
        return PendingIntent.getActivity(
            context,
            buildRequestCode(alarmId, date, OPEN_UPCOMING_REQUEST_CODE_OFFSET),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildDisablePendingIntent(
        context: Context,
        alarmId: Long,
        date: LocalDate,
        notificationTag: String
    ): PendingIntent {
        val intent = Intent(context, BridgeDayCheckReceiver::class.java).apply {
            action = ACTION_DISABLE_TOMORROW_ALARM
            data = "$DISABLE_INTENT_DATA_PREFIX/$alarmId/$date".toUri()
            putExtra(EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_DATE, date.toString())
            putExtra(EXTRA_NOTIFICATION_TAG, notificationTag)
        }
        return PendingIntent.getBroadcast(
            context,
            buildRequestCode(alarmId, date, DISABLE_ACTION_REQUEST_CODE_OFFSET),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildNotificationTag(alarmId: Long, date: LocalDate): String =
        "bridge-day-$alarmId-$date"

    private fun buildRequestCode(alarmId: Long, date: LocalDate, offset: Int): Int {
        val raw = longArrayOf(alarmId, date.toEpochDay(), offset.toLong()).contentHashCode()
        return raw and Int.MAX_VALUE
    }

    private fun createNotificationChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = CHANNEL_DESCRIPTION
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)
    }

    private data class AlarmOccurrence(
        val alarm: Alarm,
        val hour: Int,
        val minute: Int
    )
}
