package app.youralarm

import android.content.Context
import android.text.format.DateFormat
import android.widget.Toast
import app.youralarm.data.Alarm
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Calendar

object AlarmUtils {
    private fun getAlarmName(context: Context, alarm: Alarm): String {
        return alarm.name.ifBlank { context.getString(R.string.default_alarm_name) }
    }

    suspend fun showNextEventToast(context: Context, alarm: Alarm, scheduler: AlarmScheduler) {
        val nextTrigger = scheduler.computeNextTriggerDateTime(alarm)
        if (alarm.isEnabled && nextTrigger != null) {
            showEventToast(context, alarm, nextTrigger)
        }
    }

    fun showStatusToast(context: Context, alarm: Alarm, enabled: Boolean) {
        val name = getAlarmName(context, alarm)
        val stringRes = if (enabled) R.string.alarm_enabled else R.string.alarm_disabled
        Toast.makeText(context, context.getString(stringRes, name), Toast.LENGTH_SHORT).show()
    }

    fun showEventToast(context: Context, alarm: Alarm, date: LocalDate, hour: Int, minute: Int) {
        val triggerDateTime = LocalDateTime.of(date, LocalTime.of(hour, minute))
        showEventToast(context, alarm, triggerDateTime)
    }

    fun showEventToast(context: Context, alarm: Alarm, triggerDateTime: LocalDateTime) {
        val now = LocalDateTime.now()
        val duration = Duration.between(now, triggerDateTime)
        val totalSeconds = duration.seconds

        if (totalSeconds <= 0) {
            return
        }

        val name = getAlarmName(context, alarm)

        val message = when {
            totalSeconds < 86400 -> { // Less than 24 hours
                if (totalSeconds < 60) {
                    val secondsStr = context.resources.getQuantityString(
                        R.plurals.seconds_remaining,
                        totalSeconds.toInt(),
                        totalSeconds.toInt(),
                    )
                    context.getString(R.string.alarm_ring_in, name, secondsStr)
                } else {
                    // Round up to nearest minute like the widget
                    val totalMinutes = (totalSeconds + 59) / 60
                    val hours = totalMinutes / 60
                    val minutes = totalMinutes % 60

                    val parts = mutableListOf<String>()
                    if (hours > 0) {
                        parts.add(context.resources.getQuantityString(R.plurals.hours_remaining, hours.toInt(), hours.toInt()))
                    }
                    if (minutes > 0) {
                        parts.add(context.resources.getQuantityString(R.plurals.minutes_remaining, minutes.toInt(), minutes.toInt()))
                    }
                    val timeStr = parts.joinToString(" ")
                    context.getString(R.string.alarm_ring_in, name, timeStr)
                }
            }
            triggerDateTime.toLocalDate() == now.toLocalDate().plusDays(1) -> {
                val timePart = DateFormat.getTimeFormat(context).format(
                    Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY, triggerDateTime.hour)
                        set(Calendar.MINUTE, triggerDateTime.minute)
                    }.time,
                )
                context.getString(R.string.alarm_ring_tomorrow, name, timePart)
            }
            else -> {
                val cal = Calendar.getInstance().apply {
                    set(triggerDateTime.year, triggerDateTime.monthValue - 1, triggerDateTime.dayOfMonth)
                }
                val datePart = DateFormat.getDateFormat(context).format(cal.time)
                val timePart = DateFormat.getTimeFormat(context).format(
                    Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY, triggerDateTime.hour)
                        set(Calendar.MINUTE, triggerDateTime.minute)
                    }.time,
                )
                context.getString(R.string.alarm_ring_on, name, datePart, timePart)
            }
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
}
