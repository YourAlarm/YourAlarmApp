package app.youralarm.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "configured_locations",
    indices = [Index(value = ["countryCode", "regionCode"], unique = true)]
)
data class ConfiguredLocation(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val countryCode: String,
    val countryName: String,
    val regionCode: String = "",
    val regionName: String = ""
) {
    fun getLocalizedDisplayName(): String {
        val localizedCountry = java.util.Locale.Builder().setRegion(countryCode).build()
            .getDisplayCountry(java.util.Locale.getDefault())
        val finalCountry = if (localizedCountry.isNotBlank() && localizedCountry != countryCode) localizedCountry else countryName
        return if (regionCode.isBlank()) finalCountry else "$regionName ($finalCountry)"
    }

    fun matches(otherCountryCode: String, otherRegionCode: String): Boolean {
        return countryCode.equals(otherCountryCode, ignoreCase = true) &&
               regionCode.equals(otherRegionCode, ignoreCase = true)
    }
}
