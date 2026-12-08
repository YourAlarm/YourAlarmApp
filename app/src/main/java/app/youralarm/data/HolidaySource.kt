package app.youralarm.data

data class HolidayCountryOption(val code: String, val displayName: String)
data class HolidayRegionOption(val code: String, val displayName: String)
enum class HolidayType { PUBLIC, SCHOOL }

interface HolidaySource {
    val id: String
    suspend fun getSupportedCountries(): List<HolidayCountryOption>
    suspend fun getRegions(countryCode: String): List<HolidayRegionOption>
    suspend fun fetchHolidays(
        countryCode: String,
        regionCode: String,
        year: Int,
        type: HolidayType
    ): Map<String, String>?

    suspend fun supportsHolidayType(countryCode: String, type: HolidayType): Boolean
}
