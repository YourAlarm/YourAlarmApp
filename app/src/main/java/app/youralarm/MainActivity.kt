package app.youralarm

import android.Manifest
import android.app.AlarmManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.get
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import app.youralarm.data.BackupManager
import app.youralarm.data.SettingsRepository
import app.youralarm.data.AppDatabase
import app.youralarm.util.FileUtils
import app.youralarm.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The main entry point of the application.
 * Displays the list of alarms and upcoming alarm events in a ViewPager.
 * Handles app-level navigation, permissions, and backup/import operations.
 */
class MainActivity : AppCompatActivity() {
    companion object {
        private const val TAG = "MainActivity"
        const val EXTRA_SELECT_TAB = "select_tab"
        const val TAB_UPCOMING = "upcoming"
        private var hasShownInaccessibleWarning = false
    }

    private lateinit var binding: ActivityMainBinding
    private val scheduler by lazy { AlarmScheduler(this) }
    private val settings by lazy { SettingsRepository(this) }
    private val backupManager by lazy { BackupManager(this) }
    private var hasShownExactAlarmPermissionWarningThisSession = false

    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            uri?.let {
                lifecycleScope.launch {
                    if (backupManager.exportBackup(it)) {
                        Toast.makeText(this@MainActivity, R.string.export_success, Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this@MainActivity, R.string.export_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let {
                lifecycleScope.launch {
                    val result = backupManager.importBackup(it)
                    handleImportResult(it, result)
                }
            }
        }

    private fun handleImportResult(uri: Uri, result: BackupManager.ImportResult) {
        when (result) {
            is BackupManager.ImportResult.Success -> {
                Toast.makeText(this@MainActivity, R.string.import_success, Toast.LENGTH_SHORT)
                    .show()
                restartApp()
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
                Toast.makeText(this@MainActivity, R.string.import_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun restartApp() {
        val intent = Intent(this@MainActivity, MainActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(intent)
        Runtime.getRuntime().exit(0)
    }

    private fun checkInaccessibleAlarms() {
        if (hasShownInaccessibleWarning) return
        lifecycleScope.launch {
            val db = AppDatabase.getInstance(this@MainActivity)
            val hasInaccessible = withContext(Dispatchers.IO) {
                db.alarmDao().getAllAlarmsList().any { alarm ->
                    alarm.playSound && alarm.soundUri.isNotBlank() && !FileUtils.isUriAccessible(
                        this@MainActivity,
                        alarm.soundUri
                    )
                }
            }

            if (hasInaccessible) {
                hasShownInaccessibleWarning = true
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(R.string.inaccessible_audio_warning_title)
                    .setMessage(R.string.inaccessible_audio_warning_message)
                    .setPositiveButton(R.string.ok, null)
                    .show()
            }
        }
    }

    private fun checkExactAlarmPermission() {
        if (isChangingConfigurations()) return
        if (hasShownExactAlarmPermissionWarningThisSession) return
        val alarmManager = getSystemService(ALARM_SERVICE) as AlarmManager
        if (!alarmManager.canScheduleExactAlarms()) {
            hasShownExactAlarmPermissionWarningThisSession = true
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.exact_alarm_permission_warning_title)
                .setMessage(R.string.exact_alarm_permission_warning_message)
                .setPositiveButton(R.string.grant_permission) { _, _ ->
                    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                        data = "package:$packageName".toUri()
                    }
                    startActivity(intent)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        checkExactAlarmPermission()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations()) {
            hasShownExactAlarmPermissionWarningThisSession = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        AppLogger.i(TAG, "onCreate")

        if (!settings.disclaimerAccepted) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.disclaimer_title)
                .setMessage(R.string.disclaimer_message)
                .setCancelable(false)
                .setNegativeButton(R.string.disclaimer_reject) { _, _ ->
                    finishAndRemoveTask()
                }
                .setPositiveButton(R.string.disclaimer_accept) { _, _ ->
                    settings.disclaimerAccepted = true
                    continueStartup(savedInstanceState)
                }
                .show()
            return
        }

        continueStartup(savedInstanceState)
    }

    private fun continueStartup(savedInstanceState: Bundle?) {
        if (!settings.onboardingCompleted) {
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)

        requestPermissions()
        BridgeDayCheckReceiver.scheduleNextCheck(this)

        if (savedInstanceState == null) {
            lifecycleScope.launch {
                scheduler.scheduleAll()
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(
                left = systemBars.left,
                top = systemBars.top,
                right = systemBars.right,
                bottom = 0
            )
            binding.bottomNavigation.updatePadding(bottom = systemBars.bottom)
            insets
        }

        setupNavigation()
        handleIntent(intent)
        checkInaccessibleAlarms()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getStringExtra(EXTRA_SELECT_TAB) == TAB_UPCOMING) {
            binding.viewPager.currentItem = 1
        }
    }

    private fun setupNavigation() {
        binding.viewPager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount(): Int = 2
            override fun createFragment(position: Int): Fragment {
                return when (position) {
                    0 -> AlarmsFragment()
                    1 -> UpcomingEventsFragment()
                    else -> throw IllegalArgumentException("Invalid position")
                }
            }
        }

        binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                binding.bottomNavigation.menu[position].isChecked = true
            }
        })

        binding.bottomNavigation.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_alarms -> {
                    binding.viewPager.currentItem = 0
                    true
                }

                R.id.nav_upcoming -> {
                    binding.viewPager.currentItem = 1
                    true
                }

                else -> false
            }
        }
    }

    private fun requestPermissions() {
        val permissionsToRequest = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (permissionsToRequest.isNotEmpty()) {
            val launcher =
                registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
                    if (results[Manifest.permission.POST_NOTIFICATIONS] == false) {
                        Toast.makeText(
                            this,
                            R.string.notification_permission_required,
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            launcher.launch(permissionsToRequest.toTypedArray())
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_pauses -> {
                startActivity(Intent(this, PausesActivity::class.java))
                true
            }

            R.id.action_regions -> {
                startActivity(Intent(this, RegionsActivity::class.java))
                true
            }

            R.id.action_webhooks -> {
                startActivity(Intent(this, WebhooksActivity::class.java))
                true
            }

            R.id.action_settings -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                true
            }

            R.id.action_logs -> {
                startActivity(Intent(this, LogViewerActivity::class.java))
                true
            }

            R.id.action_import_export -> {
                val options = arrayOf(getString(R.string.export_data), getString(R.string.import_data))
                AlertDialog.Builder(this)
                    .setTitle(R.string.import_export_data)
                    .setItems(options) { _, which ->
                        when (which) {
                            0 -> exportLauncher.launch(getString(R.string.default_backup_filename))
                            1 -> {
                                AlertDialog.Builder(this)
                                    .setTitle(R.string.import_confirm_title)
                                    .setMessage(R.string.import_confirm_message)
                                    .setPositiveButton(R.string.ok) { _, _ ->
                                        importLauncher.launch(arrayOf("application/zip"))
                                    }
                                    .setNegativeButton(R.string.cancel, null)
                                    .show()
                            }
                        }
                    }
                    .show()
                true
            }

            else -> super.onOptionsItemSelected(item)
        }
    }
}
