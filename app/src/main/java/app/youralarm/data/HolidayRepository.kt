package app.youralarm.data

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import app.youralarm.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.time.LocalDate
import java.util.Locale

class HolidayRepository(context: Context) {
    companion object {
        private const val TAG = "HolidayRepository"
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences("holiday_cache", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val openHolidaysUserAgent =
        "YourAlarm/${resolveAppVersion(context)} (Android ${Build.VERSION.SDK_INT})"

    private val okHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            chain.proceed(
                chain.request()
                    .newBuilder()
                    .header("Accept", "application/json")
                    .header("User-Agent", openHolidaysUserAgent)
                    .build()
            )
        }
        .build()

    private val sources: List<HolidaySource>

    init {
        val openHolidaysApi = Retrofit.Builder()
            .baseUrl("https://openholidaysapi.org/")
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(HolidayApi::class.java)

        val nagerDateApi = Retrofit.Builder()
            .baseUrl("https://date.nager.at/")
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(NagerDateApi::class.java)

        val iso3166Api = Retrofit.Builder()
            .baseUrl("https://iso3166-2-api.vercel.app/")
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(Iso3166Api::class.java)

        sources = listOf(
            OpenHolidaysSource(openHolidaysApi),
            NagerDateSource(nagerDateApi, iso3166Api)
        )
    }

    /**
     * Returns a set of holiday dates as "YYYY-MM-DD" strings for the given country and region.
     * [country] is an ISO 3166-1 alpha-2 code (e.g. "DE").
     * [region] is a country-specific region/state code (e.g. "DE-NW" or legacy "NW"),
     * or empty for national-only holidays.
     */
    suspend fun getHolidayDates(country: String, region: String): Map<String, String> {
        val cached = getCached(country, region, HolidayType.PUBLIC)
        if (cached != null) return cached
        return fetchAndCache(country, region, HolidayType.PUBLIC)
    }

    suspend fun getSchoolHolidayDates(country: String, region: String): Map<String, String> {
        val cached = getCached(country, region, HolidayType.SCHOOL)
        if (cached != null) return cached
        return fetchAndCache(country, region, HolidayType.SCHOOL)
    }

    suspend fun hasSchoolHolidays(country: String): Boolean {
        val normalizedCountry = country.uppercase(Locale.US)
        val cacheKey = "has_school_holidays_$normalizedCountry"
        val cacheDateKey = "has_school_holidays_date_$normalizedCountry"

        val cachedDate = prefs.getString(cacheDateKey, null)
        if (prefs.contains(cacheKey) && cachedDate != null && isCacheFresh(cachedDate)) {
            return prefs.getBoolean(cacheKey, true)
        }

        var countrySources = getSourcesForCountry(normalizedCountry)
        if (countrySources.isEmpty() && !prefs.contains(countriesCacheDateKey())) {
            // Mapping might be missing because countries haven't been loaded yet.
            getSupportedCountries()
            countrySources = getSourcesForCountry(normalizedCountry)
        }

        // Only cache if we have successfully loaded country-to-source mappings at least once.
        // If the mapping is still missing (e.g. due to network error), return a fallback without caching.
        if (countrySources.isEmpty() && !prefs.contains(countriesCacheDateKey())) {
            return sources.any { it.supportsHolidayType(normalizedCountry, HolidayType.SCHOOL) }
        }

        val hasSupport = sources
            .filter { it.id in countrySources }
            .any { it.supportsHolidayType(normalizedCountry, HolidayType.SCHOOL) }

        prefs.edit {
            putBoolean(cacheKey, hasSupport)
            putString(cacheDateKey, LocalDate.now().toString())
        }
        return hasSupport
    }

    suspend fun hasFutureSchoolHolidays(country: String, region: String): Boolean {
        if (!hasSchoolHolidays(country)) return false
        if (region.isBlank()) return false

        val holidays = getSchoolHolidayDates(country, region)
        val today = LocalDate.now()
        val oneYearLater = today.plusYears(1)

        return holidays.keys.any {
            runCatching { LocalDate.parse(it) }.getOrNull()?.let {
                !it.isBefore(today) && it.isBefore(oneYearLater)
            } ?: false
        }
    }

    private fun cachePrefix(type: HolidayType): String = when (type) {
        HolidayType.PUBLIC -> "holidays"
        HolidayType.SCHOOL -> "school_holidays"
    }

    private fun cacheDatePrefix(type: HolidayType): String = when (type) {
        HolidayType.PUBLIC -> "cache_date"
        HolidayType.SCHOOL -> "school_cache_date"
    }

    private fun cacheKey(country: String, region: String, type: HolidayType): String =
        "${cachePrefix(type)}_${country}_${region.ifEmpty { "all" }}"

    private fun cacheDateKey(country: String, region: String, type: HolidayType): String =
        "${cacheDatePrefix(type)}_${country}_${region.ifEmpty { "all" }}"

    private fun resolveAppVersion(context: Context): String =
        runCatching {
            context.packageManager
                .getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
                .versionName
                ?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: "unknown"

    private fun countriesCacheKey(): String = "countries"
    private fun countriesCacheDateKey(): String = "countries_cache_date"
    private fun regionsCacheKey(country: String): String = "regions_$country"
    private fun regionsCacheDateKey(country: String): String = "regions_cache_date_$country"

    private fun isCacheFresh(cacheDate: String): Boolean =
        runCatching { LocalDate.parse(cacheDate) }
            .getOrNull()
            ?.let { !LocalDate.now().isAfter(it.plusDays(30)) }
            ?: false

    private fun getCached(
        country: String,
        region: String,
        type: HolidayType
    ): Map<String, String>? {
        val json = prefs.getString(cacheKey(country, region, type), null) ?: return null
        val cacheDate = prefs.getString(cacheDateKey(country, region, type), null) ?: return null
        if (!isCacheFresh(cacheDate)) return null

        // Try parsing as Map first (new format)
        val mapType = object : TypeToken<Map<String, String>>() {}.type
        return runCatching { gson.fromJson<Map<String, String>>(json, mapType) }.getOrNull()
    }

    suspend fun getSupportedCountries(forceRefresh: Boolean = false): List<HolidayCountryOption> {
        val cachedJson = prefs.getString(countriesCacheKey(), null)
        val cachedDate = prefs.getString(countriesCacheDateKey(), null)
        val countries: List<HolidayCountryOption>? =
            if (!forceRefresh && !cachedJson.isNullOrBlank() && !cachedDate.isNullOrBlank() && isCacheFresh(
                    cachedDate
                )
            ) {
                val type = object : TypeToken<List<HolidayCountryOption>>() {}.type
                val cached = runCatching {
                    gson.fromJson<List<HolidayCountryOption>>(
                        cachedJson,
                        type
                    )
                }.getOrNull()
                // Ensure we also have the source mapping cached, otherwise force refresh
                if (cached != null && cached.all { prefs.contains("sources_${it.code}") }) {
                    cached
                } else {
                    null
                }
            } else {
                null
            }

        val result = if (countries != null && countries.isNotEmpty()) {
            countries
        } else {
            withContext(Dispatchers.IO) {
                val countryMap = mutableMapOf<String, HolidayCountryOption>()
                val countryToSources = mutableMapOf<String, MutableSet<String>>()
                var anySourceFailed = false

                sources.forEach { source ->
                    val sourceCountries = source.getSupportedCountries()
                    if (sourceCountries.isEmpty()) {
                        // If a source that usually provides data returns nothing, it's likely a network error.
                        anySourceFailed = true
                    }
                    sourceCountries.forEach { country ->
                        countryMap[country.code] = country
                        countryToSources.getOrPut(country.code) { mutableSetOf() }.add(source.id)
                    }
                }

                val fetchedCountries = countryMap.values.toList()

                // Only cache if we have results and all sources responded successfully.
                if (fetchedCountries.isNotEmpty() && !anySourceFailed) {
                    prefs.edit {
                        putString(countriesCacheKey(), gson.toJson(fetchedCountries))
                        putString(countriesCacheDateKey(), LocalDate.now().toString())
                        countryToSources.forEach { (code, sourceIds) ->
                            putString("sources_$code", gson.toJson(sourceIds))
                        }
                    }
                }
                fetchedCountries
            }
        }

        val collator = java.text.Collator.getInstance(Locale.getDefault())
        return result.map { country ->
            val localizedName = Locale.Builder().setRegion(country.code).build()
                .getDisplayCountry(Locale.getDefault())
            if (localizedName.isNotBlank() && localizedName != country.code) {
                country.copy(displayName = localizedName)
            } else {
                country
            }
        }.sortedWith(compareBy(collator) { it.displayName })
    }

    fun clearCache() {
        prefs.edit { clear() }
    }

    suspend fun getRegions(
        country: String,
        forceRefresh: Boolean = false
    ): List<HolidayRegionOption> {
        val normalizedCountry = country.uppercase(Locale.US)

        val cachedJson = prefs.getString(regionsCacheKey(normalizedCountry), null)
        val cachedDate = prefs.getString(regionsCacheDateKey(normalizedCountry), null)
        if (!forceRefresh && !cachedJson.isNullOrBlank() && !cachedDate.isNullOrBlank() && isCacheFresh(
                cachedDate
            )
        ) {
            val type = object : TypeToken<List<HolidayRegionOption>>() {}.type
            val cached = runCatching {
                gson.fromJson<List<HolidayRegionOption>>(cachedJson, type)
            }.getOrNull()
            if (!cached.isNullOrEmpty()) return cached
        }

        return withContext(Dispatchers.IO) {
            var countrySources = getSourcesForCountry(normalizedCountry)
            if (countrySources.isEmpty() && !prefs.contains(countriesCacheDateKey())) {
                getSupportedCountries()
                countrySources = getSourcesForCountry(normalizedCountry)
            }

            val regionMap = mutableMapOf<String, HolidayRegionOption>()
            var anySourceFailed = false
            sources.filter { it.id in countrySources }.forEach { source ->
                val sourceRegions = source.getRegions(normalizedCountry)
                if (sourceRegions.isEmpty() && countrySources.isNotEmpty()) {
                    anySourceFailed = true
                }
                sourceRegions.forEach { region ->
                    regionMap[region.code] = region
                }
            }

            val collator = java.text.Collator.getInstance(Locale.getDefault())
            val regions = regionMap.values
                .sortedWith(compareBy(collator) { it.displayName })

            if (regions.isNotEmpty() && !anySourceFailed) {
                prefs.edit {
                    putString(regionsCacheKey(normalizedCountry), gson.toJson(regions))
                    putString(regionsCacheDateKey(normalizedCountry), LocalDate.now().toString())
                }
            }
            regions
        }
    }

    private fun getSourcesForCountry(countryCode: String): Set<String> {
        val json = prefs.getString("sources_$countryCode", null) ?: return emptySet()
        val type = object : TypeToken<Set<String>>() {}.type
        return runCatching { gson.fromJson<Set<String>>(json, type) }.getOrNull() ?: emptySet()
    }

    private suspend fun fetchAndCache(
        country: String,
        region: String,
        holidayType: HolidayType
    ): Map<String, String> =
        withContext(Dispatchers.IO) {
            try {
                val today = LocalDate.now()
                val normalizedCountry = country.uppercase(Locale.US)

                var countrySources = getSourcesForCountry(normalizedCountry)
                if (countrySources.isEmpty() && !prefs.contains(countriesCacheDateKey())) {
                    getSupportedCountries()
                    countrySources = getSourcesForCountry(normalizedCountry)
                }

                val filteredSources = sources
                    .filter {
                        it.id in countrySources && it.supportsHolidayType(
                            normalizedCountry,
                            holidayType
                        )
                    }

                var holidayMap: Map<String, String>? = null
                for (source in filteredSources) {
                    val year1 =
                        source.fetchHolidays(normalizedCountry, region, today.year, holidayType)
                    val year2 =
                        source.fetchHolidays(normalizedCountry, region, today.year + 1, holidayType)
                    val year3 =
                        source.fetchHolidays(normalizedCountry, region, today.year + 2, holidayType)

                    if (year1 != null || year2 != null || year3 != null) {
                        holidayMap = (year1.orEmpty() + year2.orEmpty() + year3.orEmpty())
                        break
                    }
                }

                val result = holidayMap ?: emptyMap()
                // Only cache if we successfully fetched data from at least one source.
                // Do not cache failures/empty results if we didn't actually get a response.
                if (holidayMap != null) {
                    prefs.edit {
                        putString(cacheKey(country, region, holidayType), gson.toJson(result))
                        putString(cacheDateKey(country, region, holidayType), today.toString())
                    }
                }
                result
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                AppLogger.w(
                    TAG,
                    "Failed to fetch and cache $holidayType holidays for $country/$region",
                    e
                )
                emptyMap()
            }
        }

    suspend fun isHoliday(date: LocalDate, country: String, region: String): Boolean {
        val holidays = getHolidayDates(country, region)
        return holidays.containsKey(date.toString())
    }

    suspend fun isSchoolHoliday(date: LocalDate, country: String, region: String): Boolean {
        val holidays = getSchoolHolidayDates(country, region)
        return holidays.containsKey(date.toString())
    }

    suspend fun getHolidayName(date: LocalDate, country: String, region: String): String? {
        return getHolidayDates(country, region)[date.toString()]
    }

    suspend fun getSchoolHolidayName(date: LocalDate, country: String, region: String): String? {
        return getSchoolHolidayDates(country, region)[date.toString()]
    }
}
