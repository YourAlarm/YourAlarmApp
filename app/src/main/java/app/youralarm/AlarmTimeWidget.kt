package app.youralarm

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import app.youralarm.data.Alarm
import app.youralarm.data.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors

class AlarmTimeWidget : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED -> {
                val pendingResult = goAsync()
                refreshExecutor.execute {
                    try {
                        refreshNow(context)
                    } finally {
                        pendingResult.finish()
                    }
                }
                return
            }
        }
        super.onReceive(context, intent)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        refreshExecutor.execute {
            try {
                refreshNow(context, appWidgetManager, appWidgetIds)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        for (appWidgetId in appWidgetIds) {
            WidgetPrefs.deleteWidgetPrefs(context, appWidgetId)
        }
        if (AppWidgetManager.getInstance(context)
                .getAppWidgetIds(ComponentName(context, AlarmTimeWidget::class.java))
                .isEmpty()
        ) {
            cancelScheduledRefresh(context)
        }
    }

    companion object {
        private const val ACTION_REFRESH = "app.your-alarm.action.REFRESH_ALARM_TIME_WIDGET"
        private const val REFRESH_REQUEST_CODE = 19348
        private const val ONE_MINUTE_MS = 60_000L
        private val refreshExecutor = Executors.newSingleThreadExecutor()

        fun updateAll(context: Context) {
            val intent = Intent(context, AlarmTimeWidget::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                val ids = AppWidgetManager.getInstance(context)
                    .getAppWidgetIds(ComponentName(context, AlarmTimeWidget::class.java))
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            }
            context.sendBroadcast(intent)
        }

        private fun refreshNow(
            context: Context,
            appWidgetManager: AppWidgetManager = AppWidgetManager.getInstance(context),
            appWidgetIds: IntArray = appWidgetManager.getAppWidgetIds(
                ComponentName(context, AlarmTimeWidget::class.java)
            )
        ) = runBlocking(Dispatchers.IO) {
            if (appWidgetIds.isEmpty()) {
                cancelScheduledRefresh(context)
                return@runBlocking
            }

            val scheduler = AlarmScheduler(context)
            val db = AppDatabase.getInstance(context)

            val allAlarms = db.alarmDao().getAllAlarmsList()
            val alarmsMap = allAlarms.associateBy { it.id }

            val nextEnabledPair = if (appWidgetIds.any {
                    WidgetPrefs.getAlarmId(
                        context,
                        it
                    ) == WidgetPrefs.ALARM_ID_NEXT_ANY
                }) {
                allAlarms.filter { it.isEnabled }
                    .mapNotNull { alarm ->
                        scheduler.computeNextTrigger(alarm)?.let { alarm to it }
                    }
                    .minByOrNull { it.second }
            } else null

            val nextRecurringPair = if (appWidgetIds.any {
                    WidgetPrefs.getAlarmId(
                        context,
                        it
                    ) == WidgetPrefs.ALARM_ID_NEXT_RECURRING
                }) {
                allAlarms.filter { it.isEnabled && it.type == Alarm.TYPE_RECURRING }
                    .mapNotNull { alarm ->
                        scheduler.computeNextTrigger(alarm)?.let { alarm to it }
                    }
                    .minByOrNull { it.second }
            } else null

            val nextOnetimePair = if (appWidgetIds.any {
                    WidgetPrefs.getAlarmId(
                        context,
                        it
                    ) == WidgetPrefs.ALARM_ID_NEXT_ONETIME
                }) {
                allAlarms.filter { it.isEnabled && it.type == Alarm.TYPE_ONETIME }
                    .mapNotNull { alarm ->
                        scheduler.computeNextTrigger(alarm)?.let { alarm to it }
                    }
                    .minByOrNull { it.second }
            } else null

            val specificTriggerCache = mutableMapOf<Long, Long?>()

            var minNextTime: Long? = null

            for (id in appWidgetIds) {
                val alarmId = WidgetPrefs.getAlarmId(context, id)
                var alarmName: String? = null
                val nextTime: Long? = when (alarmId) {
                    WidgetPrefs.ALARM_ID_NEXT_ANY -> {
                        nextEnabledPair?.let {
                            alarmName = it.first.name
                            it.second
                        }
                    }

                    WidgetPrefs.ALARM_ID_NEXT_RECURRING -> {
                        nextRecurringPair?.let {
                            alarmName = it.first.name
                            it.second
                        }
                    }

                    WidgetPrefs.ALARM_ID_NEXT_ONETIME -> {
                        nextOnetimePair?.let {
                            alarmName = it.first.name
                            it.second
                        }
                    }

                    else -> {
                        alarmsMap[alarmId]?.let { alarm ->
                            alarmName = alarm.name
                            if (alarm.isEnabled) {
                                specificTriggerCache.getOrPut(alarmId) {
                                    scheduler.computeNextTrigger(alarm)
                                }
                            } else null
                        }
                    }
                }

                updateWidget(context, appWidgetManager, id, nextTime, alarmName)

                if (nextTime != null) {
                    if (minNextTime == null || nextTime < minNextTime) {
                        minNextTime = nextTime
                    }
                }
            }
            scheduleNextRefresh(context, minNextTime)
        }

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            nextAlarmMs: Long?,
            alarmName: String? = null
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_next_alarm)

            val useVisibilityThreshold = WidgetPrefs.getUseVisibilityThreshold(context, appWidgetId)
            val visibilityThresholdHours =
                WidgetPrefs.getVisibilityHours(context, appWidgetId).coerceAtLeast(0)
            val visibilityThresholdMs = visibilityThresholdHours.toLong() * 60 * 60 * 1000L

            if (nextAlarmMs != null && (!useVisibilityThreshold || (nextAlarmMs - System.currentTimeMillis()) <= visibilityThresholdMs)) {
                val alarmTime = Calendar.getInstance().apply { timeInMillis = nextAlarmMs }
                val now = Calendar.getInstance()

                val dayText = when {
                    isSameDay(now, alarmTime) -> context.getString(R.string.today)
                    isTomorrow(now, alarmTime) -> context.getString(R.string.tomorrow)
                    else -> {
                        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "Md")
                        java.text.SimpleDateFormat(pattern, Locale.getDefault())
                            .format(alarmTime.time)
                    }
                }

                val timeFormat = DateFormat.getTimeFormat(context)
                val timeText = context.getString(
                    R.string.widget_time_format,
                    dayText,
                    timeFormat.format(alarmTime.time)
                )

                views.setTextViewText(R.id.widget_text_time, timeText)

                val showAlarmName = WidgetPrefs.getShowAlarmName(context, appWidgetId)
                if (showAlarmName) {
                    val displayName = if (alarmName.isNullOrBlank()) {
                        context.getString(R.string.bridge_day_default_alarm_name)
                    } else {
                        alarmName
                    }
                    views.setTextViewText(R.id.widget_text_name, displayName)
                    views.setViewVisibility(R.id.widget_text_name, View.VISIBLE)
                } else {
                    views.setViewVisibility(R.id.widget_text_name, View.GONE)
                }

                val textColor = WidgetPrefs.getTextColor(context, appWidgetId)
                val textOpacity = WidgetPrefs.getTextOpacity(context, appWidgetId)
                val finalTextColor = (textColor and 0x00FFFFFF) or (textOpacity shl 24)

                views.setTextColor(R.id.widget_text_time, finalTextColor)
                views.setTextColor(R.id.widget_text_name, finalTextColor)

                val textSize = WidgetPrefs.getTextSize(context, appWidgetId)
                views.setTextViewTextSize(
                    R.id.widget_text_time,
                    TypedValue.COMPLEX_UNIT_SP,
                    textSize.toFloat()
                )
                views.setTextViewTextSize(
                    R.id.widget_text_name,
                    TypedValue.COMPLEX_UNIT_SP,
                    (textSize * 0.75f)
                )

                val bgColor = WidgetPrefs.getBgColor(context, appWidgetId)
                val bgOpacity = WidgetPrefs.getBgOpacity(context, appWidgetId)
                val finalBgColor = (bgColor and 0x00FFFFFF) or (bgOpacity shl 24)

                views.setColorStateList(
                    R.id.widget_root,
                    "setBackgroundTintList",
                    android.content.res.ColorStateList.valueOf(finalBgColor)
                )

                views.setViewVisibility(R.id.widget_root, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_root, View.INVISIBLE)
            }

            val launchIntent = PendingIntent.getActivity(
                context, appWidgetId,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, launchIntent)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun isSameDay(cal1: Calendar, cal2: Calendar): Boolean {
            return cal1.get(Calendar.YEAR) == cal2.get(Calendar.YEAR) &&
                    cal1.get(Calendar.DAY_OF_YEAR) == cal2.get(Calendar.DAY_OF_YEAR)
        }

        private fun isTomorrow(cal1: Calendar, cal2: Calendar): Boolean {
            val tomorrow = cal1.clone() as Calendar
            tomorrow.add(Calendar.DAY_OF_YEAR, 1)
            return isSameDay(tomorrow, cal2)
        }

        @SuppressLint("MissingPermission")
        private fun scheduleNextRefresh(context: Context, nextAlarmMs: Long?) {
            val appWidgetIds = AppWidgetManager.getInstance(context)
                .getAppWidgetIds(ComponentName(context, AlarmTimeWidget::class.java))
            if (appWidgetIds.isEmpty()) {
                cancelScheduledRefresh(context)
                return
            }

            val now = System.currentTimeMillis()
            // The widget needs to refresh at midnight to update "Today/Tomorrow" labels,
            // or when the next alarm time is reached to update its display state.

            val midnight = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

            val triggerAtMillis = when {
                nextAlarmMs == null -> midnight
                nextAlarmMs <= now -> now + ONE_MINUTE_MS
                else -> midnight.coerceAtMost(nextAlarmMs)
            }

            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val refreshIntent = buildRefreshPendingIntent(context)
            alarmManager.cancel(refreshIntent)
            val alarmType = AlarmManager.RTC_WAKEUP
            if (!alarmManager.canScheduleExactAlarms()) {
                alarmManager.setAndAllowWhileIdle(alarmType, triggerAtMillis, refreshIntent)
            } else {
                alarmManager.setExactAndAllowWhileIdle(alarmType, triggerAtMillis, refreshIntent)
            }
        }

        private fun cancelScheduledRefresh(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarmManager.cancel(buildRefreshPendingIntent(context))
        }

        private fun buildRefreshPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, AlarmTimeWidget::class.java).apply {
                action = ACTION_REFRESH
            }
            return PendingIntent.getBroadcast(
                context,
                REFRESH_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
