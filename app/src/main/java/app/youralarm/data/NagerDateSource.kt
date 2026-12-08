package app.youralarm.data

import app.youralarm.AppLogger
import app.youralarm.holidayRegionCodesMatch
import app.youralarm.normalizeHolidayRegionCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

class NagerDateSource(
    private val nagerApi: NagerDateApi,
    private val isoApi: Iso3166Api
) : HolidaySource {
    override val id: String = "nager"

    private suspend fun <T> requestSafely(
        requestLabel: String,
        request: suspend () -> T
    ): T? {
        return try {
            request()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.w("NagerDateSource", "Request '$requestLabel' failed", e)
            null
        }
    }

    override suspend fun getSupportedCountries(): List<HolidayCountryOption> =
        withContext(Dispatchers.IO) {
            (requestSafely("countries") {
                nagerApi.getAvailableCountries()
            } ?: emptyList())
                .map { HolidayCountryOption(it.countryCode.uppercase(Locale.US), it.name) }
                .distinctBy { it.code }
        }

    override suspend fun getRegions(countryCode: String): List<HolidayRegionOption> =
        withContext(Dispatchers.IO) {
            val normalizedCountry = countryCode.uppercase(Locale.US)
            val isoData = requestSafely("iso3166") { isoApi.getAll() }
            val countryInfo = isoData?.get(normalizedCountry)

            countryInfo?.map { (regionIso, details) ->
                val regionCode = normalizeHolidayRegionCode(regionIso, normalizedCountry)
                HolidayRegionOption(regionCode, details.name)
            } ?: emptyList()
        }

    override suspend fun fetchHolidays(
        countryCode: String,
        regionCode: String,
        year: Int,
        type: HolidayType
    ): Map<String, String>? = withContext(Dispatchers.IO) {
        if (type != HolidayType.PUBLIC) return@withContext null

        val normalizedCountry = countryCode.uppercase(Locale.US)
        val normalizedRegion = normalizeHolidayRegionCode(regionCode, normalizedCountry)

        val holidays = requestSafely("holidays:$normalizedCountry:$year") {
            nagerApi.getPublicHolidays(year, normalizedCountry)
        } ?: return@withContext null

        holidays
            .filter { holiday ->
                holiday.global || holiday.counties?.any { county ->
                    holidayRegionCodesMatch(county, normalizedRegion, normalizedCountry)
                } == true
            }
            .associate { it.date to (it.localName.takeIf { name -> name.isNotBlank() } ?: it.name) }
    }

    override suspend fun supportsHolidayType(countryCode: String, type: HolidayType): Boolean =
        withContext(Dispatchers.IO) {
            if (type != HolidayType.PUBLIC) return@withContext false
            getSupportedCountries().any { it.code.equals(countryCode, ignoreCase = true) }
        }
}
