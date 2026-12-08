package app.youralarm.data

data class OpenHolidaysLocalizedText(
    val language: String?,
    val text: String?
)

data class OpenHolidaysCountry(
    val isoCode: String?,
    val name: List<OpenHolidaysLocalizedText>?
)

data class OpenHolidaysSubdivision(
    val code: String?,
    val name: List<OpenHolidaysLocalizedText>?,
    val shortName: String?
)

data class OpenHolidaysSubdivisionReference(
    val code: String?,
    val shortName: String?
)

data class OpenHolidaysHoliday(
    val startDate: String?,
    val endDate: String?,
    val name: List<OpenHolidaysLocalizedText>? = null,
    val nationwide: Boolean? = null,
    val subdivisions: List<OpenHolidaysSubdivisionReference>? = null
)
