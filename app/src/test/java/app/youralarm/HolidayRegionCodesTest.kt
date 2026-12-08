package app.youralarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HolidayRegionCodesTest {

    @Test
    fun normalizeHolidayRegionCode_addsCountryPrefixAndUppercases() {
        val normalized = normalizeHolidayRegionCode("nw", "de")

        assertEquals("DE-NW", normalized)
    }

    @Test
    fun normalizeHolidayRegionCode_keepsExistingPrefix() {
        val normalized = normalizeHolidayRegionCode("de-nw", "de")

        assertEquals("DE-NW", normalized)
    }

    @Test
    fun holidayRegionCodesMatch_matchesPrefixedAndLegacyCode() {
        assertTrue(holidayRegionCodesMatch("NW", "DE-NW", "DE"))
        assertTrue(holidayRegionCodesMatch("DE-BY", "by", "DE"))
    }

    @Test
    fun holidayRegionCodesMatch_returnsFalseForBlankValues() {
        assertFalse(holidayRegionCodesMatch("", "DE-NW", "DE"))
        assertFalse(holidayRegionCodesMatch("NW", "", "DE"))
    }
}
