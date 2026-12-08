package app.youralarm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class AlarmExtensionsTest {

    @Test
    fun enabledDaysOfWeek_mapsBitmaskToCalendarDays() {
        val alarm = Alarm(daysBitmask = (1 shl 0) or (1 shl 6))

        val enabledDays = alarm.enabledDaysOfWeek()

        assertEquals(setOf(Calendar.MONDAY, Calendar.SUNDAY), enabledDays)
    }

    @Test
    fun hiddenOptionEncoding_roundTripsForEnabledAndDisabledValues() {
        val enabledValue = "DE".encodeHiddenOptionValue(enabled = true)
        val disabledValue = "DE".encodeHiddenOptionValue(enabled = false)

        assertEquals("DE", enabledValue)
        assertEquals("!DE", disabledValue)
        assertEquals("DE", disabledValue.decodeHiddenOptionValue())
        assertTrue(enabledValue.isHiddenOptionEnabled())
        assertFalse(disabledValue.isHiddenOptionEnabled())
    }

    @Test
    fun fadeInEncoding_usesSignToPreserveToggleState() {
        assertEquals(15, (-15).encodeFadeInSeconds(enabled = true))
        assertEquals(-15, 15.encodeFadeInSeconds(enabled = false))
        assertEquals(15, (-15).decodeFadeInSeconds())
    }

    @Test
    fun isInPast_worksForOneTimeAlarms() {
        val now = java.time.LocalDateTime.now()
        
        val pastAlarm = Alarm(
            type = Alarm.TYPE_ONETIME,
            oneTimeDate = now.toLocalDate().minusYears(1),
            hour = now.hour,
            minute = now.minute
        )
        assertTrue(pastAlarm.isInPast())

        val futureAlarm = Alarm(
            type = Alarm.TYPE_ONETIME,
            oneTimeDate = now.toLocalDate().plusYears(1),
            hour = now.hour,
            minute = now.minute
        )
        assertFalse(futureAlarm.isInPast())

        val recurringAlarm = Alarm(
            type = Alarm.TYPE_RECURRING,
            oneTimeDate = now.toLocalDate().minusYears(1),
            hour = now.hour,
            minute = now.minute
        )
        assertFalse(recurringAlarm.isInPast())
    }
}
