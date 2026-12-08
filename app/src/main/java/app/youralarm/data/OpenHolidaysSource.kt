package app.youralarm.data

import app.youralarm.AppLogger
import app.youralarm.holidayRegionCodesMatch
import app.youralarm.normalizeHolidayRegionCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.Locale
import kotlin.streams.asSequence

class OpenHolidaysSource(
    private val api: HolidayApi
) : HolidaySource {
    override val id: String = "openholidays"

    private suspend fun <T> requestSafely(
        requestLabel: String,
        request: suspend () -> T
    ): T? {
        return try {
            request()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.w("OpenHolidaysSource", "Request '$requestLabel' failed", e)
            null
        }
    }

    override suspend fun getSupportedCountries(): List<HolidayCountryOption> =
        withContext(Dispatchers.IO) {
            (requestSafely("countries") {
                api.getCountries()
            } ?: emptyList())
                .mapNotNull { country ->
                    val countryCode =
                        country.isoCode?.uppercase(Locale.US)?.takeIf { it.isNotBlank() }
                            ?: return@mapNotNull null
                    val displayName = localizedName(country.name, countryCode)
                    HolidayCountryOption(countryCode, displayName)
                }
                .distinctBy { it.code }
        }

    override suspend fun getRegions(countryCode: String): List<HolidayRegionOption> =
        withContext(Dispatchers.IO) {
            val normalizedCountry = countryCode.uppercase(Locale.US)
            (requestSafely("subdivisions:$normalizedCountry") {
                api.getSubdivisions(countryIsoCode = normalizedCountry)
            } ?: emptyList())
                .mapNotNull { subdivision ->
                    val nonBlankSubdivisionCode =
                        subdivision.code?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val subdivisionCode =
                        normalizeHolidayRegionCode(nonBlankSubdivisionCode, normalizedCountry)
                    val displayName =
                        localizedName(subdivision.name, subdivision.shortName ?: subdivisionCode)
                    HolidayRegionOption(subdivisionCode, displayName)
                }
                .distinctBy { it.code }
        }

    override suspend fun fetchHolidays(
        countryCode: String,
        regionCode: String,
        year: Int,
        type: HolidayType
    ): Map<String, String>? = withContext(Dispatchers.IO) {
        val normalizedCountry = countryCode.uppercase(Locale.US)
        val normalizedRegion = normalizeHolidayRegionCode(regionCode, normalizedCountry)
        val startDate = LocalDate.of(year, 1, 1)
        val endDate = LocalDate.of(year, 12, 31)

        val holidays = requestSafely("$type:$normalizedCountry") {
            when (type) {
                HolidayType.PUBLIC -> api.getPublicHolidays(
                    countryIsoCode = normalizedCountry,
                    validFrom = startDate.toString(),
                    validTo = endDate.toString()
                )

                HolidayType.SCHOOL -> api.getSchoolHolidays(
                    countryIsoCode = normalizedCountry,
                    validFrom = startDate.toString(),
                    validTo = endDate.toString()
                )
            }
        } ?: return@withContext null

        holidays
            .asSequence()
            .filter { holiday ->
                holidayAppliesToRegion(
                    holiday,
                    normalizedCountry,
                    normalizedRegion
                )
            }
            .flatMap { holiday ->
                val name = localizedName(holiday.name, "").takeUnless { it.isBlank() }
                    ?: return@flatMap emptySequence<Pair<String, String>>()
                val parsedStart =
                    holiday.startDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                val parsedEnd =
                    holiday.endDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                val rangeStart =
                    parsedStart ?: parsedEnd ?: return@flatMap emptySequence<Pair<String, String>>()
                val rangeEnd = parsedEnd ?: parsedStart ?: rangeStart
                rangeStart.datesUntil(rangeEnd.plusDays(1)).asSequence()
                    .map { it.toString() to name }
            }
            .toMap()
    }

    override suspend fun supportsHolidayType(countryCode: String, type: HolidayType): Boolean =
        withContext(Dispatchers.IO) {
            val supportedCountries = getSupportedCountries()
            val isCountrySupported =
                supportedCountries.any { it.code.equals(countryCode, ignoreCase = true) }
            if (!isCountrySupported) return@withContext false

            if (type == HolidayType.PUBLIC) return@withContext true
            if (type != HolidayType.SCHOOL) return@withContext false

            val normalizedCountry = countryCode.uppercase(Locale.US)
            val today = LocalDate.now()

            // Probe current and next year to ensure we don't miss data due to timing.
            val yearsToProbe = listOf(today.year, today.year + 1)

            yearsToProbe.any { year ->
                val startDate = LocalDate.of(year, 1, 1)
                val endDate = LocalDate.of(year, 12, 31)

                val holidays = requestSafely("probe-school:$normalizedCountry-$year") {
                    api.getSchoolHolidays(
                        countryIsoCode = normalizedCountry,
                        validFrom = startDate.toString(),
                        validTo = endDate.toString()
                    )
                }
                !holidays.isNullOrEmpty()
            }
        }

    private fun localizedName(
        localizedText: List<OpenHolidaysLocalizedText>?,
        fallback: String
    ): String {
        if (localizedText.isNullOrEmpty()) return fallback
        val deviceLang = Locale.getDefault().language
        val preferred = localizedText.firstOrNull {
            it.language.equals(deviceLang, ignoreCase = true) && !it.text.isNullOrBlank()
        }?.text
        val english = localizedText.firstOrNull {
            it.language.equals("en", ignoreCase = true) && !it.text.isNullOrBlank()
        }?.text
        val first = localizedText.firstOrNull { !it.text.isNullOrBlank() }?.text
        return preferred ?: english ?: first ?: fallback
    }

    private fun holidayAppliesToRegion(
        holiday: OpenHolidaysHoliday,
        countryCode: String,
        normalizedRegion: String
    ): Boolean {
        val isNationwide = holiday.nationwide ?: holiday.subdivisions.isNullOrEmpty()
        if (normalizedRegion.isBlank()) return isNationwide
        if (isNationwide) return true
        return holiday.subdivisions.orEmpty().any { subdivision ->
            subdivision.code?.let {
                holidayRegionCodesMatch(
                    it,
                    normalizedRegion,
                    countryCode
                )
            } == true ||
                    subdivision.shortName?.let {
                        holidayRegionCodesMatch(
                            it,
                            normalizedRegion,
                            countryCode
                        )
                    } == true
        }
    }
}
