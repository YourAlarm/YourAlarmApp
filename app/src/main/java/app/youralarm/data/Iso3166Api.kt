package app.youralarm.data

import retrofit2.http.GET

interface Iso3166Api {
    @GET("/api/all")
    suspend fun getAll(): Map<String, Map<String, Iso3166RegionDetails>>
}

data class Iso3166RegionDetails(
    val name: String,
    val type: String? = null
)
