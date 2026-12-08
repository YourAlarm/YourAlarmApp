package app.youralarm

import app.youralarm.data.Alarm
import java.time.LocalDate

data class UpcomingEvent(
    val alarm: Alarm,
    val date: LocalDate,
    val displayHour: Int,
    val displayMinute: Int,
    val isDisabled: Boolean,
    val isPaused: Boolean = false,
    val hasOverride: Boolean,
    val eventId: Long = 0L,
    val holidayName: String? = null
)
