package app.youralarm

import java.util.Locale

private val countryPrefixRegex = Regex("^[A-Z]{2}-")

internal fun normalizeHolidayRegionCode(region: String, country: String): String {
    val trimmedRegion = region.trim()
    if (trimmedRegion.isEmpty()) return ""
    val uppercaseRegion = trimmedRegion.uppercase(Locale.US)
    val uppercaseCountry = country.trim().uppercase(Locale.US)
    val hasCountryPrefix = countryPrefixRegex.containsMatchIn(uppercaseRegion)
    return if (hasCountryPrefix) uppercaseRegion else "$uppercaseCountry-$uppercaseRegion"
}

internal fun holidayRegionCodesMatch(left: String, right: String, country: String): Boolean {
    val leftUpper = if (country.isBlank()) left.trim().uppercase(Locale.US) else normalizeHolidayRegionCode(left, country)
    val rightUpper = if (country.isBlank()) right.trim().uppercase(Locale.US) else normalizeHolidayRegionCode(right, country)
    if (leftUpper.isBlank() || rightUpper.isBlank()) return false
    if (leftUpper == rightUpper) return true

    val leftHasCountryPrefix = '-' in leftUpper
    val rightHasCountryPrefix = '-' in rightUpper
    return when {
        leftHasCountryPrefix && !rightHasCountryPrefix -> leftUpper.substringAfterLast('-') == rightUpper
        !leftHasCountryPrefix && rightHasCountryPrefix -> leftUpper == rightUpper.substringAfterLast('-')
        else -> false
    }
}
