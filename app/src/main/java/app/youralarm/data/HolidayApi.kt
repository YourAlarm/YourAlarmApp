package app.youralarm.data

import retrofit2.http.GET
import retrofit2.http.Query

interface HolidayApi {
    @GET("/Countries")
    suspend fun getCountries(): List<OpenHolidaysCountry>

    @GET("/Subdivisions")
    suspend fun getSubdivisions(
        @Query("countryIsoCode") countryIsoCode: String,
    ): List<OpenHolidaysSubdivision>

    @GET("/PublicHolidays")
    suspend fun getPublicHolidays(
        @Query("countryIsoCode") countryIsoCode: String,
        @Query("validFrom") validFrom: String,
        @Query("validTo") validTo: String,
    ): List<OpenHolidaysHoliday>

    @GET("/SchoolHolidays")
    suspend fun getSchoolHolidays(
        @Query("countryIsoCode") countryIsoCode: String,
        @Query("validFrom") validFrom: String,
        @Query("validTo") validTo: String,
    ): List<OpenHolidaysHoliday>
}
