package app.youralarm

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import app.youralarm.data.AppDatabase
import app.youralarm.data.ConfiguredLocation
import app.youralarm.data.HolidayCountryOption
import app.youralarm.data.HolidayRegionOption
import app.youralarm.data.HolidayRepository
import app.youralarm.data.HolidayType
import app.youralarm.data.SettingsRepository
import app.youralarm.databinding.ActivityRegionsBinding
import app.youralarm.databinding.DialogAddLocationBinding
import app.youralarm.ui.LocationAdapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

class RegionsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRegionsBinding
    private val db by lazy { AppDatabase.getInstance(this) }
    private val holidayRepository by lazy { HolidayRepository(this) }
    private val scheduler by lazy { AlarmScheduler(this) }
    private val settings by lazy { SettingsRepository(this) }
    private lateinit var locationAdapter: LocationAdapter

    private var currentLocations = emptyList<ConfiguredLocation>()

    private var supportIndicatorsJob: Job? = null
    private val schoolSupportCache = mutableMapOf<String, Boolean>()

    companion object {
        private const val TAG = "RegionsActivity"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityRegionsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(
                left = systemBars.left,
                top = systemBars.top,
                right = systemBars.right,
                bottom = systemBars.bottom
            )
            updateBottomContentPadding()
            insets
        }

        setupLocationList()

        binding.btnAddLocation.setOnClickListener { showAddLocationDialog() }
        binding.btnRefreshData.setOnClickListener { refreshRegionData() }
    }

    private fun setupLocationList() {
        locationAdapter = LocationAdapter { location ->
            lifecycleScope.launch {
                val count = db.alarmDao()
                    .countAlarmsUsingLocation(location.countryCode, location.regionCode)
                if (count > 0) {
                    MaterialAlertDialogBuilder(this@RegionsActivity)
                        .setTitle(R.string.delete_location_confirm_title)
                        .setMessage(
                            getString(
                                R.string.delete_location_confirm_message,
                                location.getLocalizedDisplayName()
                            )
                        )
                        .setPositiveButton(R.string.delete) { _, _ ->
                            lifecycleScope.launch {
                                removeLocation(location)
                            }
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                } else {
                    removeLocation(location)
                }
            }
        }
        binding.recyclerLocations.layoutManager = LinearLayoutManager(this)
        binding.recyclerLocations.adapter = locationAdapter

        lifecycleScope.launch {
            db.alarmDao().getAllConfiguredLocations().collect { locations ->
                currentLocations = locations
                locationAdapter.submitList(locations)
                binding.textNoLocations.isVisible = locations.isEmpty()
                updateBottomContentPadding()
            }
        }
    }

    private suspend fun removeLocation(location: ConfiguredLocation) {
        db.alarmDao().deleteLocation(location)
        db.alarmDao().deactivateHolidaySkipping(location.countryCode, location.regionCode)
        syncGlobalSettingsAndReschedule()
    }

    private fun showAddLocationDialog() {
        val dialogBinding = DialogAddLocationBinding.inflate(layoutInflater)
        var countries = emptyList<HolidayCountryOption>()
        var regions = emptyList<HolidayRegionOption>()

        val dialogJob = Job(lifecycleScope.coroutineContext[Job])
        val dialogScope = lifecycleScope + dialogJob

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.add_location_title)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.add_location, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        dialog.setOnDismissListener {
            dialogJob.cancel()
        }

        dialog.show()

        val addButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        addButton.isEnabled = false

        dialogScope.launch {
            dialogBinding.progressCountry.isVisible = true
            dialogBinding.spinnerCountry.isVisible = false
            countries = holidayRepository.getSupportedCountries()
            dialogBinding.progressCountry.isVisible = false
            dialogBinding.spinnerCountry.isVisible = true

            if (countries.isEmpty()) {
                Toast.makeText(
                    this@RegionsActivity,
                    R.string.error_loading_countries,
                    Toast.LENGTH_SHORT
                ).show()
                dialog.dismiss()
                return@launch
            }
            val countryNames = countries.map { it.displayName }
            val countryAdapter = ArrayAdapter(
                this@RegionsActivity,
                android.R.layout.simple_spinner_item,
                countryNames
            )
            countryAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            dialogBinding.spinnerCountry.adapter = countryAdapter

            // Select current country by default
            val currentCountry = Locale.getDefault().country
            val index = countries.indexOfFirst { it.code.equals(currentCountry, ignoreCase = true) }
                .takeIf { it >= 0 } ?: 0
            dialogBinding.spinnerCountry.setSelection(index)
        }

        dialogBinding.spinnerCountry.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long
                ) {
                    if (countries.isEmpty() || position < 0 || position >= countries.size) return
                    val country = countries[position]
                    dialogScope.launch {
                        dialogBinding.progressRegion.isVisible = true
                        dialogBinding.layoutRegion.isVisible = false
                        dialogBinding.textRegionsNotSupported.isVisible = false
                        dialogBinding.layoutSupport.isVisible = false

                        regions = holidayRepository.getRegions(country.code)

                        dialogBinding.progressRegion.isVisible = false
                        dialogBinding.layoutSupport.isVisible = true

                        if (regions.isNotEmpty()) {
                            dialogBinding.layoutRegion.isVisible = true
                            dialogBinding.textRegionsNotSupported.isVisible = false
                            val regionNames =
                                listOf(getString(R.string.holiday_region_all)) + regions.map { it.displayName }
                            val regionAdapter = ArrayAdapter(
                                this@RegionsActivity,
                                android.R.layout.simple_spinner_item,
                                regionNames
                            )
                            regionAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                            dialogBinding.spinnerRegion.adapter = regionAdapter
                        } else {
                            dialogBinding.layoutRegion.isVisible = false
                            dialogBinding.textRegionsNotSupported.isVisible = true
                        }
                        updateSupportIndicators(dialogScope, dialogBinding, country.code, "")
                        addButton.isEnabled = true
                    }
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }

        dialogBinding.spinnerRegion.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long
                ) {
                    val countryPos = dialogBinding.spinnerCountry.selectedItemPosition
                    if (countries.isEmpty() || countryPos < 0 || countryPos >= countries.size) return
                    val region = if (position <= 0) null else regions.getOrNull(position - 1)
                    updateSupportIndicators(
                        dialogScope,
                        dialogBinding,
                        countries[countryPos].code,
                        region?.code ?: ""
                    )
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }

        dialogBinding.btnPreviewHolidays.setOnClickListener {
            val countryPos = dialogBinding.spinnerCountry.selectedItemPosition
            if (countries.isEmpty() || countryPos < 0 || countryPos >= countries.size) return@setOnClickListener
            val country = countries[countryPos]
            val region = if (dialogBinding.layoutRegion.isVisible) {
                val pos = dialogBinding.spinnerRegion.selectedItemPosition
                if (pos <= 0) null else regions[pos - 1]
            } else null

            showHolidayPreview(dialogBinding, country.code, region?.code ?: "", HolidayType.PUBLIC)
        }

        dialogBinding.btnPreviewSchoolHolidays.setOnClickListener {
            val countryPos = dialogBinding.spinnerCountry.selectedItemPosition
            if (countries.isEmpty() || countryPos < 0 || countryPos >= countries.size) return@setOnClickListener
            val country = countries[countryPos]
            val region = if (dialogBinding.layoutRegion.isVisible) {
                val pos = dialogBinding.spinnerRegion.selectedItemPosition
                if (pos <= 0) null else regions[pos - 1]
            } else null

            showHolidayPreview(dialogBinding, country.code, region?.code ?: "", HolidayType.SCHOOL)
        }

        addButton.setOnClickListener {
            val selectedPos = dialogBinding.spinnerCountry.selectedItemPosition
            if (countries.isEmpty() || selectedPos < 0 || selectedPos >= countries.size) return@setOnClickListener
            val country = countries[selectedPos]
            val region = if (dialogBinding.layoutRegion.isVisible) {
                val pos = dialogBinding.spinnerRegion.selectedItemPosition
                if (pos == 0) null else regions[pos - 1]
            } else null

            val newLocation = ConfiguredLocation(
                countryCode = country.code,
                countryName = country.displayName,
                regionCode = region?.code ?: "",
                regionName = region?.displayName ?: ""
            )

            if (currentLocations.any { it.countryCode == newLocation.countryCode && it.regionCode == newLocation.regionCode }) {
                Toast.makeText(
                    this@RegionsActivity,
                    R.string.location_already_exists,
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                val addLocation = {
                    lifecycleScope.launch {
                        db.alarmDao().insertLocation(newLocation)
                        syncGlobalSettingsAndReschedule()
                        dialog.dismiss()
                    }
                }
                if (settings.regionalHolidayDataDisclaimerAccepted) {
                    addLocation()
                } else {
                    MaterialAlertDialogBuilder(this@RegionsActivity)
                        .setTitle(R.string.disclaimer_title)
                        .setMessage(R.string.regional_holiday_data_disclaimer_message)
                        .setNegativeButton(R.string.disclaimer_reject, null)
                        .setPositiveButton(R.string.disclaimer_accept) { _, _ ->
                            settings.regionalHolidayDataDisclaimerAccepted = true
                            addLocation()
                        }
                        .show()
                }
            }
        }
    }

    private suspend fun syncGlobalSettingsAndReschedule() {
        binding.progressGlobal.isVisible = true

        val locations = db.alarmDao().getAllConfiguredLocationsList()

        if (locations.isEmpty()) {
            db.alarmDao().disableAllHolidaySkipping()
        } else {
            var anySchoolHolidaysSupported = false
            for (loc in locations) {
                if (holidayRepository.hasSchoolHolidays(loc.countryCode)) {
                    anySchoolHolidaysSupported = true
                    break
                }
            }
            if (!anySchoolHolidaysSupported) {
                db.alarmDao().disableSchoolHolidaySkippingForAll()
            }
        }

        val scheduled = scheduler.scheduleAll()
        if (!scheduled) {
            Toast.makeText(
                this@RegionsActivity,
                R.string.exact_alarm_permission_warning_title,
                Toast.LENGTH_SHORT
            ).show()
        }
        binding.progressGlobal.isVisible = false
    }

    private fun updateBottomContentPadding() {
        val defaultBottomPaddingPx = (16 * resources.displayMetrics.density).toInt()
        val fabHeight = maxOf(binding.btnAddLocation.height, binding.btnAddLocation.measuredHeight)

        val bottomPaddingPx = if (fabHeight == 0) {
            binding.btnAddLocation.post { updateBottomContentPadding() }
            defaultBottomPaddingPx
        } else {
            val fabLayoutParams =
                binding.btnAddLocation.layoutParams as? ViewGroup.MarginLayoutParams
            val fabBottomMargin = fabLayoutParams?.bottomMargin ?: 0

            defaultBottomPaddingPx + fabHeight + fabBottomMargin
        }
        binding.regionsScrollView.getChildAt(0).updatePadding(bottom = bottomPaddingPx)
    }

    private fun refreshRegionData() {
        lifecycleScope.launch {
            binding.btnRefreshData.isEnabled = false
            binding.btnRefreshData.text = getString(R.string.refreshing)
            binding.progressGlobal.isVisible = true
            try {
                // Clear all cached holiday data
                holidayRepository.clearCache()
                schoolSupportCache.clear()

                // Re-fetch countries
                holidayRepository.getSupportedCountries()

                // Re-fetch regions for all currently configured countries
                val countriesToRefresh = currentLocations.map { it.countryCode }.distinct()
                countriesToRefresh.forEach { countryCode ->
                    holidayRepository.getRegions(countryCode)
                }

                Toast.makeText(this@RegionsActivity, R.string.data_refreshed, Toast.LENGTH_SHORT)
                    .show()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Failed to refresh region data.", e)
                Toast.makeText(
                    this@RegionsActivity,
                    R.string.error_loading_countries,
                    Toast.LENGTH_SHORT
                ).show()
            } finally {
                binding.btnRefreshData.isEnabled = true
                binding.btnRefreshData.text = getString(R.string.refresh_region_data)
                binding.progressGlobal.isVisible = false
            }
        }
    }

    private fun updateSupportIndicators(
        scope: CoroutineScope,
        binding: DialogAddLocationBinding,
        countryCode: String,
        regionCode: String
    ) {
        supportIndicatorsJob?.cancel()

        val cacheKey = "$countryCode-$regionCode"
        schoolSupportCache[cacheKey]?.let { hasSupport ->
            binding.progressSupport.isVisible = false
            binding.textSupportSchoolHolidays.isVisible = hasSupport
            binding.btnPreviewSchoolHolidays.isVisible = hasSupport
            return
        }

        // Hide while potentially loading
        binding.textSupportSchoolHolidays.isVisible = false
        binding.btnPreviewSchoolHolidays.isVisible = false
        binding.progressSupport.isVisible = true

        supportIndicatorsJob = scope.launch {
            delay(500.milliseconds)
            val isAllRegions = regionCode.isBlank()
            val hasSchoolSupport = if (isAllRegions) {
                false
            } else {
                holidayRepository.hasFutureSchoolHolidays(countryCode, regionCode)
            }
            schoolSupportCache[cacheKey] = hasSchoolSupport
            binding.progressSupport.isVisible = false
            binding.textSupportSchoolHolidays.isVisible = hasSchoolSupport
            binding.btnPreviewSchoolHolidays.isVisible = hasSchoolSupport
        }
    }

    private val dateFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

    private fun bundleHolidays(holidays: Map<String, String>): List<String> {
        if (holidays.isEmpty()) return emptyList()

        val sortedDates =
            holidays.keys.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.sorted()
        if (sortedDates.isEmpty()) return emptyList()

        val result = mutableListOf<String>()
        var currentStart = sortedDates[0]
        var currentEnd = sortedDates[0]
        var currentName = holidays[currentStart.toString()]

        for (i in 1 until sortedDates.size) {
            val date = sortedDates[i]
            val name = holidays[date.toString()]

            if (name == currentName && date == currentEnd.plusDays(1)) {
                currentEnd = date
            } else {
                result.add(formatRange(currentStart, currentEnd, currentName))
                currentStart = date
                currentEnd = date
                currentName = name
            }
        }
        result.add(formatRange(currentStart, currentEnd, currentName))

        return result
    }

    private fun formatRange(start: LocalDate, end: LocalDate, name: String?): String {
        return if (start == end) {
            "${start.format(dateFormatter)}: $name"
        } else {
            "${start.format(dateFormatter)} - ${end.format(dateFormatter)}: $name"
        }
    }

    private fun showHolidayPreview(
        dialogBinding: DialogAddLocationBinding,
        countryCode: String,
        regionCode: String,
        type: HolidayType
    ) {
        val today = LocalDate.now()
        val oneYearLater = today.plusYears(1)
        lifecycleScope.launch {
            dialogBinding.progressPreview.isVisible = true
            dialogBinding.btnPreviewHolidays.isEnabled = false
            dialogBinding.btnPreviewSchoolHolidays.isEnabled = false
            try {
                val holidays = when (type) {
                    HolidayType.PUBLIC -> holidayRepository.getHolidayDates(countryCode, regionCode)
                    HolidayType.SCHOOL -> holidayRepository.getSchoolHolidayDates(
                        countryCode,
                        regionCode
                    )
                }.filter { entry ->
                    runCatching { LocalDate.parse(entry.key) }.getOrNull()?.let {
                        !it.isBefore(today) && it.isBefore(oneYearLater)
                    } ?: false
                }
                dialogBinding.progressPreview.isVisible = false
                dialogBinding.btnPreviewHolidays.isEnabled = true
                dialogBinding.btnPreviewSchoolHolidays.isEnabled = true

                val formattedHolidays = if (type == HolidayType.SCHOOL) {
                    bundleHolidays(holidays)
                } else {
                    holidays.map { (date, name) ->
                        val parsed = LocalDate.parse(date)
                        "${parsed.format(dateFormatter)}: $name"
                    }.sorted()
                }

                val message = if (formattedHolidays.isEmpty()) {
                    getString(R.string.no_holidays_found)
                } else {
                    formattedHolidays.joinToString("\n")
                }

                MaterialAlertDialogBuilder(this@RegionsActivity)
                    .setTitle(if (type == HolidayType.PUBLIC) R.string.preview_holidays else R.string.preview_school_holidays)
                    .setMessage(message)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            } catch (e: Exception) {
                dialogBinding.progressPreview.isVisible = false
                dialogBinding.btnPreviewHolidays.isEnabled = true
                dialogBinding.btnPreviewSchoolHolidays.isEnabled = true
                Toast.makeText(
                    this@RegionsActivity,
                    R.string.error_loading_holidays,
                    Toast.LENGTH_SHORT
                ).show()
                AppLogger.e(TAG, "Could not load holiday preview.", e)
            }
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

}
