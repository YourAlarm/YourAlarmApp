package app.youralarm

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayoutMediator
import app.youralarm.data.AppDatabase
import app.youralarm.data.BackupManager
import app.youralarm.data.ConfiguredLocation
import app.youralarm.data.HolidayCountryOption
import app.youralarm.data.HolidayRegionOption
import app.youralarm.data.HolidayRepository
import app.youralarm.data.SettingsRepository
import app.youralarm.databinding.ActivityOnboardingBinding
import app.youralarm.databinding.DialogAddLocationBinding
import app.youralarm.databinding.ItemOnboardingPageBinding
import app.youralarm.ui.LocationAdapter
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import java.util.Locale

class OnboardingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnboardingBinding
    private val settings by lazy { SettingsRepository(this) }
    private val backupManager by lazy { BackupManager(this) }
    private val db by lazy { AppDatabase.getInstance(this) }
    private val holidayRepository by lazy { HolidayRepository(this) }

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let {
                lifecycleScope.launch {
                    val result = backupManager.importBackup(it)
                    handleImportResult(it, result)
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(
                left = systemBars.left,
                top = systemBars.top,
                right = systemBars.right,
                bottom = systemBars.bottom
            )
            insets
        }

        val pages = listOf(
            OnboardingPage(
                OnboardingPageType.WELCOME,
                R.drawable.ic_alarm,
                getString(R.string.onboarding_page1_title),
                getString(R.string.onboarding_page1_desc)
            ),
            OnboardingPage(
                OnboardingPageType.HOLIDAYS,
                R.drawable.ic_calendar_range,
                getString(R.string.onboarding_page2_title),
                getString(R.string.onboarding_page2_desc)
            ),
            OnboardingPage(
                OnboardingPageType.OTHER,
                R.drawable.ic_numeric,
                getString(R.string.onboarding_page3_title),
                getString(R.string.onboarding_page3_desc)
            )
        )

        binding.viewPager.adapter = OnboardingAdapter(pages)
        TabLayoutMediator(binding.tabLayout, binding.viewPager) { _, _ -> }.attach()

        binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                val isLastPage = position == pages.size - 1
                binding.btnNext.isVisible = !isLastPage
                binding.btnGetStarted.isVisible = isLastPage
                binding.btnSkip.isVisible = !isLastPage
            }
        })

        binding.btnNext.setOnClickListener {
            binding.viewPager.currentItem += 1
        }

        binding.btnSkip.setOnClickListener {
            finishOnboarding()
        }

        binding.btnGetStarted.setOnClickListener {
            AppLogger.i("OnboardingActivity", "Get Started clicked")
            finishOnboarding()
        }
    }

    private fun handleImportResult(uri: Uri, result: BackupManager.ImportResult) {
        when (result) {
            is BackupManager.ImportResult.Success -> {
                Toast.makeText(this, R.string.import_success, Toast.LENGTH_SHORT).show()
                settings.onboardingCompleted = true
                val intent = Intent(this, MainActivity::class.java)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                startActivity(intent)
                Runtime.getRuntime().exit(0)
            }

            is BackupManager.ImportResult.VersionMismatch -> {
                AlertDialog.Builder(this)
                    .setTitle(R.string.import_confirm_title)
                    .setMessage(getString(R.string.import_version_warning, result.backupVersion, result.currentVersion))
                    .setPositiveButton(R.string.ok) { _, _ ->
                        lifecycleScope.launch {
                            val forcedResult = backupManager.importBackup(uri, force = true)
                            handleImportResult(uri, forcedResult)
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }

            is BackupManager.ImportResult.Error -> {
                Toast.makeText(this, R.string.import_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun finishOnboarding() {
        settings.onboardingCompleted = true
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    enum class OnboardingPageType { WELCOME, HOLIDAYS, OTHER }

    data class OnboardingPage(
        val type: OnboardingPageType,
        val iconRes: Int,
        val title: String,
        val description: String
    )

    private inner class OnboardingAdapter(private val pages: List<OnboardingPage>) :
        RecyclerView.Adapter<OnboardingAdapter.ViewHolder>() {

        private val locationAdapter = LocationAdapter { location ->
            lifecycleScope.launch {
                db.alarmDao().deleteLocation(location)
            }
        }

        init {
            lifecycleScope.launch {
                db.alarmDao().getAllConfiguredLocations().collect { locations ->
                    locationAdapter.submitList(locations)
                }
            }
        }

        private inner class ViewHolder(val binding: ItemOnboardingPageBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding = ItemOnboardingPageBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return ViewHolder(binding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val page = pages[position]
            holder.binding.imageOnboarding.setImageResource(page.iconRes)
            holder.binding.textTitle.text = page.title
            holder.binding.textDescription.text = page.description

            holder.binding.btnImportData.isVisible = page.type == OnboardingPageType.WELCOME
            holder.binding.btnImportData.setOnClickListener {
                importLauncher.launch(arrayOf("application/zip"))
            }

            holder.binding.recyclerRegions.isVisible = page.type == OnboardingPageType.HOLIDAYS
            holder.binding.btnAddRegion.isVisible = page.type == OnboardingPageType.HOLIDAYS

            if (page.type == OnboardingPageType.HOLIDAYS) {
                holder.binding.recyclerRegions.layoutManager = LinearLayoutManager(holder.itemView.context)
                holder.binding.recyclerRegions.adapter = locationAdapter
                holder.binding.btnAddRegion.setOnClickListener {
                    withRegionalHolidayDisclaimer { showAddLocationDialog() }
                }
            }
        }

        override fun getItemCount(): Int = pages.size
    }

    private fun showAddLocationDialog() {
        val dialogBinding = DialogAddLocationBinding.inflate(layoutInflater)
        var countries: List<HolidayCountryOption>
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
                    this@OnboardingActivity,
                    R.string.error_loading_countries,
                    Toast.LENGTH_SHORT
                ).show()
                dialog.dismiss()
                return@launch
            }
            val countryNames = countries.map { it.displayName }
            val countryAdapter = ArrayAdapter(
                this@OnboardingActivity,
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

            dialogBinding.spinnerCountry.onItemSelectedListener =
                object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: AdapterView<*>?,
                        view: View?,
                        position: Int,
                        id: Long
                    ) {
                        val country = countries[position]
                        dialogScope.launch {
                            dialogBinding.layoutRegion.isVisible = false
                            dialogBinding.progressRegion.isVisible = true
                            regions = holidayRepository.getRegions(country.code)
                            dialogBinding.progressRegion.isVisible = false

                            if (regions.isNotEmpty()) {
                                dialogBinding.layoutRegion.isVisible = true
                                val regionNames = regions.map { it.displayName }
                                val regionAdapter = ArrayAdapter(
                                    this@OnboardingActivity,
                                    android.R.layout.simple_spinner_item,
                                    regionNames
                                )
                                regionAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                                dialogBinding.spinnerRegion.adapter = regionAdapter
                                addButton.isEnabled = true
                            } else {
                                addButton.isEnabled = true
                            }
                        }
                    }

                    override fun onNothingSelected(parent: AdapterView<*>?) {}
                }

            addButton.setOnClickListener {
                val country = countries[dialogBinding.spinnerCountry.selectedItemPosition]
                val region = if (regions.isNotEmpty()) {
                    regions[dialogBinding.spinnerRegion.selectedItemPosition]
                } else {
                    null
                }

                lifecycleScope.launch {
                    if (db.alarmDao().locationExists(country.code, region?.code ?: "")) {
                        Toast.makeText(
                            this@OnboardingActivity,
                            R.string.location_already_exists,
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        db.alarmDao().insertLocation(
                            ConfiguredLocation(
                                countryCode = country.code,
                                countryName = country.displayName,
                                regionCode = region?.code ?: "",
                                regionName = region?.displayName ?: ""
                            )
                        )
                        dialog.dismiss()
                    }
                }
            }
        }
    }
}
