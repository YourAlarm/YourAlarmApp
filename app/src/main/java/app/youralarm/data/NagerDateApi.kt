package app.youralarm.data

import retrofit2.http.GET
import retrofit2.http.Path

interface NagerDateApi {
    @GET("/api/v3/AvailableCountries")
    suspend fun getAvailableCountries(): List<NagerCountry>

    @GET("/api/v3/PublicHolidays/{year}/{countryCode}")
    suspend fun getPublicHolidays(
        @Path("year") year: Int,
        @Path("countryCode") countryCode: String
    ): List<NagerHoliday>
}

data class NagerCountry(
    val countryCode: String,
    val name: String
)

data class NagerHoliday(
    val date: String,
    val localName: String,
    val name: String,
    val countryCode: String,
    val fixed: Boolean,
    val global: Boolean,
    val counties: List<String>?,
    val launchYear: Int?,
    val types: List<String>?
)
