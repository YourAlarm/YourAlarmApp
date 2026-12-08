package app.youralarm

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import app.youralarm.data.AppDatabase
import app.youralarm.data.SettingsRepository
import app.youralarm.databinding.ActivitySettingsBinding
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private val db by lazy { AppDatabase.getInstance(this) }
    private val settings by lazy { SettingsRepository(this) }
    private val scheduler by lazy { AlarmScheduler(this) }

    private var initialShowSnoozing = true
    private var initialShowGestures = true
    private var initialShowVibration = true
    private var initialShowNotifications = true
    private var initialShowButtonSettings = true
    private var initialShowChallenges = true
    private var initialShowPausedEvents = true
    private var initialUpcomingLimitType = SettingsRepository.UPCOMING_LIMIT_MONTHS
    private var initialUpcomingLimitValue = 3
    private var initialTheme = SettingsRepository.THEME_SYSTEM
    private var initialSortOrder = SettingsRepository.SORT_BY_NEXT_EVENT
    private var initialShowDisabledLast = true
    private var initialMinLogLevel = SettingsRepository.LOG_LEVEL_INFO
    private var initialLogRetentionDays = 7
    private var pendingTheme: Int? = null

    private var snoozeBulkDisablePending = false
    private var gesturesBulkDisablePending = false
    private var vibrationBulkDisablePending = false
    private var notificationsBulkDisablePending = false
    private var buttonSettingsBulkResetPending = false
    private var challengesBulkDisablePending = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        initialShowSnoozing = settings.showSnoozing
        initialShowGestures = settings.showGestures
        initialShowVibration = settings.showVibration
        initialShowNotifications = settings.showNotifications
        initialShowButtonSettings = settings.showButtonSettings
        initialShowChallenges = settings.showChallenges
        initialShowPausedEvents = settings.showPausedEvents
        initialUpcomingLimitType = settings.upcomingLimitType
        initialUpcomingLimitValue = settings.upcomingLimitValue
        initialTheme = settings.theme
        initialSortOrder = settings.sortOrder
        initialShowDisabledLast = settings.showDisabledLast
        initialMinLogLevel = settings.minLogLevel
        initialLogRetentionDays = settings.logRetentionDays

        savedInstanceState?.let {
            pendingTheme = it.getInt("pendingTheme", -1).takeIf { it != -1 }
            snoozeBulkDisablePending = it.getBoolean("snoozeBulkDisablePending")
            gesturesBulkDisablePending = it.getBoolean("gesturesBulkDisablePending")
            vibrationBulkDisablePending = it.getBoolean("vibrationBulkDisablePending")
            notificationsBulkDisablePending = it.getBoolean("notificationsBulkDisablePending")
            buttonSettingsBulkResetPending = it.getBoolean("buttonSettingsBulkResetPending")
            challengesBulkDisablePending = it.getBoolean("challengesBulkDisablePending")
        }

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

        setupSwitches()
        setupThemeToggle()
        setupSortOrderToggle()
        setupUpcomingEventsLimit()
        setupLoggingSettings()

        binding.fabSave.setOnClickListener { saveSettings() }

        onBackPressedDispatcher.addCallback(this) {
            handleNavigateBack()
        }

        updateSaveFabVisibility()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingTheme?.let { outState.putInt("pendingTheme", it) }
        outState.putBoolean("snoozeBulkDisablePending", snoozeBulkDisablePending)
        outState.putBoolean("gesturesBulkDisablePending", gesturesBulkDisablePending)
        outState.putBoolean("vibrationBulkDisablePending", vibrationBulkDisablePending)
        outState.putBoolean("notificationsBulkDisablePending", notificationsBulkDisablePending)
        outState.putBoolean("buttonSettingsBulkResetPending", buttonSettingsBulkResetPending)
        outState.putBoolean("challengesBulkDisablePending", challengesBulkDisablePending)
    }

    private fun setupThemeToggle() {
        val themeToShow = pendingTheme ?: initialTheme
        val checkedId = when (themeToShow) {
            SettingsRepository.THEME_LIGHT -> R.id.btnThemeLight
            SettingsRepository.THEME_DARK -> R.id.btnThemeDark
            else -> R.id.btnThemeSystem
        }
        binding.toggleTheme.check(checkedId)
        binding.toggleTheme.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                val selectedTheme = when (checkedId) {
                    R.id.btnThemeLight -> SettingsRepository.THEME_LIGHT
                    R.id.btnThemeDark -> SettingsRepository.THEME_DARK
                    else -> SettingsRepository.THEME_SYSTEM
                }
                if (selectedTheme != (pendingTheme ?: initialTheme)) {
                    pendingTheme = selectedTheme
                    YourAlarmApplication.applyTheme(selectedTheme)
                }
                updateSaveFabVisibility()
            }
        }
    }

    private fun setupSortOrderToggle() {
        val checkedId = when (initialSortOrder) {
            SettingsRepository.SORT_BY_NAME -> R.id.btnSortByName
            else -> R.id.btnSortByNextEvent
        }
        binding.toggleSortOrder.check(checkedId)
        binding.toggleSortOrder.addOnButtonCheckedListener { _, _, isChecked ->
            if (isChecked) updateSaveFabVisibility()
        }
    }

    private fun setupUpcomingEventsLimit() {
        val checkedId =
            if (initialUpcomingLimitType == SettingsRepository.UPCOMING_LIMIT_COUNT) R.id.btnLimitCount else R.id.btnLimitMonths
        binding.toggleUpcomingLimitType.check(checkedId)
        binding.editUpcomingLimitValue.setText(initialUpcomingLimitValue.toString())

        binding.toggleUpcomingLimitType.addOnButtonCheckedListener { _, _, isChecked ->
            if (isChecked) updateSaveFabVisibility()
        }

        binding.editUpcomingLimitValue.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                updateSaveFabVisibility()
            }
        })
    }

    private fun setupLoggingSettings() {
        val checkedId = when (initialMinLogLevel) {
            SettingsRepository.LOG_LEVEL_DEBUG -> R.id.btnLogLevelDebug
            SettingsRepository.LOG_LEVEL_INFO -> R.id.btnLogLevelInfo
            SettingsRepository.LOG_LEVEL_WARN -> R.id.btnLogLevelWarn
            SettingsRepository.LOG_LEVEL_ERROR -> R.id.btnLogLevelError
            else -> R.id.btnLogLevelInfo
        }
        binding.toggleLogLevel.check(checkedId)
        binding.editLogRetention.setText(initialLogRetentionDays.toString())

        binding.toggleLogLevel.addOnButtonCheckedListener { _, _, isChecked ->
            if (isChecked) updateSaveFabVisibility()
        }

        binding.editLogRetention.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                updateSaveFabVisibility()
            }
        })
    }

    private fun setupSwitches() {
        binding.switchShowDisabledLast.isChecked = initialShowDisabledLast
        binding.switchShowDisabledLast.setOnCheckedChangeListener { _, _ -> updateSaveFabVisibility() }

        binding.switchShowSnoozing.isChecked = initialShowSnoozing
        binding.switchShowSnoozing.setOnCheckedChangeListener { _, isChecked ->
            if (!isChecked && initialShowSnoozing) {
                if (snoozeBulkDisablePending) {
                    updateSaveFabVisibility()
                    return@setOnCheckedChangeListener
                }
                lifecycleScope.launch {
                    val count = db.alarmDao().countAlarmsWithSnooze()
                    if (count > 0) {
                        MaterialAlertDialogBuilder(this@SettingsActivity)
                            .setTitle(R.string.disable_snooze_confirm_title)
                            .setMessage(R.string.disable_snooze_confirm_message)
                            .setPositiveButton(R.string.apply_changes) { _, _ ->
                                snoozeBulkDisablePending = true
                                updateSaveFabVisibility()
                            }
                            .setNegativeButton(R.string.abort) { _, _ ->
                                binding.switchShowSnoozing.isChecked = true
                            }
                            .setOnCancelListener {
                                binding.switchShowSnoozing.isChecked = true
                            }
                            .show()
                    } else {
                        updateSaveFabVisibility()
                    }
                }
            } else {
                if (isChecked) snoozeBulkDisablePending = false
                updateSaveFabVisibility()
            }
        }

        binding.switchShowGestures.isChecked = initialShowGestures
        binding.switchShowGestures.setOnCheckedChangeListener { _, isChecked ->
            if (!isChecked && initialShowGestures) {
                if (gesturesBulkDisablePending) {
                    updateSaveFabVisibility()
                    return@setOnCheckedChangeListener
                }
                lifecycleScope.launch {
                    val count = db.alarmDao().countAlarmsWithGestures()
                    if (count > 0) {
                        MaterialAlertDialogBuilder(this@SettingsActivity)
                            .setTitle(R.string.disable_gestures_confirm_title)
                            .setMessage(R.string.disable_gestures_confirm_message)
                            .setPositiveButton(R.string.apply_changes) { _, _ ->
                                gesturesBulkDisablePending = true
                                updateSaveFabVisibility()
                            }
                            .setNegativeButton(R.string.abort) { _, _ ->
                                binding.switchShowGestures.isChecked = true
                            }
                            .setOnCancelListener {
                                binding.switchShowGestures.isChecked = true
                            }
                            .show()
                    } else {
                        updateSaveFabVisibility()
                    }
                }
            } else {
                if (isChecked) gesturesBulkDisablePending = false
                updateSaveFabVisibility()
            }
        }

        binding.switchShowVibration.isChecked = initialShowVibration
        binding.switchShowVibration.setOnCheckedChangeListener { _, isChecked ->
            if (!isChecked && initialShowVibration) {
                if (vibrationBulkDisablePending) {
                    updateSaveFabVisibility()
                    return@setOnCheckedChangeListener
                }
                lifecycleScope.launch {
                    val count = db.alarmDao().countAlarmsWithVibration()
                    if (count > 0) {
                        MaterialAlertDialogBuilder(this@SettingsActivity)
                            .setTitle(R.string.disable_vibration_confirm_title)
                            .setMessage(R.string.disable_vibration_confirm_message)
                            .setPositiveButton(R.string.apply_changes) { _, _ ->
                                vibrationBulkDisablePending = true
                                updateSaveFabVisibility()
                            }
                            .setNegativeButton(R.string.abort) { _, _ ->
                                binding.switchShowVibration.isChecked = true
                            }
                            .setOnCancelListener {
                                binding.switchShowVibration.isChecked = true
                            }
                            .show()
                    } else {
                        updateSaveFabVisibility()
                    }
                }
            } else {
                if (isChecked) vibrationBulkDisablePending = false
                updateSaveFabVisibility()
            }
        }

        binding.switchShowNotifications.isChecked = initialShowNotifications
        binding.switchShowNotifications.setOnCheckedChangeListener { _, isChecked ->
            if (!isChecked && initialShowNotifications) {
                if (notificationsBulkDisablePending) {
                    updateSaveFabVisibility()
                    return@setOnCheckedChangeListener
                }
                lifecycleScope.launch {
                    val count = db.alarmDao().countAlarmsWithNotifications()
                    if (count > 0) {
                        MaterialAlertDialogBuilder(this@SettingsActivity)
                            .setTitle(R.string.disable_notifications_confirm_title)
                            .setMessage(R.string.disable_notifications_confirm_message)
                            .setPositiveButton(R.string.apply_changes) { _, _ ->
                                notificationsBulkDisablePending = true
                                updateSaveFabVisibility()
                            }
                            .setNegativeButton(R.string.abort) { _, _ ->
                                binding.switchShowNotifications.isChecked = true
                            }
                            .setOnCancelListener {
                                binding.switchShowNotifications.isChecked = true
                            }
                            .show()
                    } else {
                        updateSaveFabVisibility()
                    }
                }
            } else {
                if (isChecked) notificationsBulkDisablePending = false
                updateSaveFabVisibility()
            }
        }

        binding.switchShowButtonSettings.isChecked = initialShowButtonSettings
        binding.switchShowButtonSettings.setOnCheckedChangeListener { _, isChecked ->
            if (!isChecked && initialShowButtonSettings) {
                if (buttonSettingsBulkResetPending) {
                    updateSaveFabVisibility()
                    return@setOnCheckedChangeListener
                }
                lifecycleScope.launch {
                    val count = db.alarmDao().countAlarmsWithCustomButtonSizes()
                    if (count > 0) {
                        MaterialAlertDialogBuilder(this@SettingsActivity)
                            .setTitle(R.string.disable_button_settings_confirm_title)
                            .setMessage(R.string.disable_button_settings_confirm_message)
                            .setPositiveButton(R.string.apply_changes) { _, _ ->
                                buttonSettingsBulkResetPending = true
                                updateSaveFabVisibility()
                            }
                            .setNegativeButton(R.string.abort) { _, _ ->
                                binding.switchShowButtonSettings.isChecked = true
                            }
                            .setOnCancelListener {
                                binding.switchShowButtonSettings.isChecked = true
                            }
                            .show()
                    } else {
                        updateSaveFabVisibility()
                    }
                }
            } else {
                if (isChecked) buttonSettingsBulkResetPending = false
                updateSaveFabVisibility()
            }
        }

        binding.switchShowChallenges.isChecked = initialShowChallenges
        binding.switchShowChallenges.setOnCheckedChangeListener { _, isChecked ->
            if (!isChecked && initialShowChallenges) {
                if (challengesBulkDisablePending) {
                    updateSaveFabVisibility()
                    return@setOnCheckedChangeListener
                }
                lifecycleScope.launch {
                    val count = db.alarmDao().countAlarmsWithChallenges()
                    if (count > 0) {
                        MaterialAlertDialogBuilder(this@SettingsActivity)
                            .setTitle(R.string.disable_challenges_confirm_title)
                            .setMessage(R.string.disable_challenges_confirm_message)
                            .setPositiveButton(R.string.apply_changes) { _, _ ->
                                challengesBulkDisablePending = true
                                updateSaveFabVisibility()
                            }
                            .setNegativeButton(R.string.abort) { _, _ ->
                                binding.switchShowChallenges.isChecked = true
                            }
                            .setOnCancelListener {
                                binding.switchShowChallenges.isChecked = true
                            }
                            .show()
                    } else {
                        updateSaveFabVisibility()
                    }
                }
            } else {
                if (isChecked) challengesBulkDisablePending = false
                updateSaveFabVisibility()
            }
        }

        binding.switchShowPausedEvents.isChecked = initialShowPausedEvents
        binding.switchShowPausedEvents.setOnCheckedChangeListener { _, _ -> updateSaveFabVisibility() }
    }

    private fun saveSettings() {
        lifecycleScope.launch {
            if (snoozeBulkDisablePending) {
                db.alarmDao().disableSnoozeForAll()
                snoozeBulkDisablePending = false
            }
            if (gesturesBulkDisablePending) {
                db.alarmDao().disableGesturesForAll()
                gesturesBulkDisablePending = false
            }
            if (vibrationBulkDisablePending) {
                db.alarmDao().disableVibrationForAll()
                vibrationBulkDisablePending = false
            }
            if (notificationsBulkDisablePending) {
                db.alarmDao().disableNotificationsForAll()
                notificationsBulkDisablePending = false
            }
            if (buttonSettingsBulkResetPending) {
                db.alarmDao().resetButtonSizesForAll()
                buttonSettingsBulkResetPending = false
            }
            if (challengesBulkDisablePending) {
                db.alarmDao().disableChallengesForAll()
                challengesBulkDisablePending = false
            }

            settings.showSnoozing = binding.switchShowSnoozing.isChecked
            settings.showGestures = binding.switchShowGestures.isChecked
            settings.showVibration = binding.switchShowVibration.isChecked
            settings.showNotifications = binding.switchShowNotifications.isChecked
            settings.showButtonSettings = binding.switchShowButtonSettings.isChecked
            settings.showChallenges = binding.switchShowChallenges.isChecked
            settings.showPausedEvents = binding.switchShowPausedEvents.isChecked
            settings.upcomingLimitType =
                if (binding.toggleUpcomingLimitType.checkedButtonId == R.id.btnLimitCount) {
                    SettingsRepository.UPCOMING_LIMIT_COUNT
                } else {
                    SettingsRepository.UPCOMING_LIMIT_MONTHS
                }
            settings.upcomingLimitValue =
                binding.editUpcomingLimitValue.text.toString().toIntOrNull()
                    ?: initialUpcomingLimitValue

            val selectedSortOrder = when (binding.toggleSortOrder.checkedButtonId) {
                R.id.btnSortByName -> SettingsRepository.SORT_BY_NAME
                else -> SettingsRepository.SORT_BY_NEXT_EVENT
            }
            settings.sortOrder = selectedSortOrder
            settings.showDisabledLast = binding.switchShowDisabledLast.isChecked

            val selectedLogLevel = when (binding.toggleLogLevel.checkedButtonId) {
                R.id.btnLogLevelDebug -> SettingsRepository.LOG_LEVEL_DEBUG
                R.id.btnLogLevelWarn -> SettingsRepository.LOG_LEVEL_WARN
                R.id.btnLogLevelError -> SettingsRepository.LOG_LEVEL_ERROR
                else -> SettingsRepository.LOG_LEVEL_INFO
            }
            settings.minLogLevel = selectedLogLevel
            settings.logRetentionDays =
                binding.editLogRetention.text.toString().toIntOrNull() ?: initialLogRetentionDays

            val selectedTheme = when (binding.toggleTheme.checkedButtonId) {
                R.id.btnThemeLight -> SettingsRepository.THEME_LIGHT
                R.id.btnThemeDark -> SettingsRepository.THEME_DARK
                else -> SettingsRepository.THEME_SYSTEM
            }
            settings.theme = selectedTheme
            pendingTheme = null

            initialShowSnoozing = settings.showSnoozing
            initialShowGestures = settings.showGestures
            initialShowVibration = settings.showVibration
            initialShowNotifications = settings.showNotifications
            initialShowButtonSettings = settings.showButtonSettings
            initialShowChallenges = settings.showChallenges
            initialShowPausedEvents = settings.showPausedEvents
            initialUpcomingLimitType = settings.upcomingLimitType
            initialUpcomingLimitValue = settings.upcomingLimitValue
            initialTheme = settings.theme
            initialSortOrder = settings.sortOrder
            initialShowDisabledLast = settings.showDisabledLast
            initialMinLogLevel = settings.minLogLevel
            initialLogRetentionDays = settings.logRetentionDays

            val scheduled = scheduler.scheduleAll()
            if (!scheduled) {
                Toast.makeText(
                    this@SettingsActivity,
                    R.string.exact_alarm_permission_warning_title,
                    Toast.LENGTH_SHORT
                ).show()
            }

            val appLoggerLevel = when (settings.minLogLevel) {
                SettingsRepository.LOG_LEVEL_DEBUG -> AppLogger.Level.DEBUG
                SettingsRepository.LOG_LEVEL_INFO -> AppLogger.Level.INFO
                SettingsRepository.LOG_LEVEL_WARN -> AppLogger.Level.WARN
                SettingsRepository.LOG_LEVEL_ERROR -> AppLogger.Level.ERROR
                else -> AppLogger.Level.INFO
            }
            AppLogger.setMinLevel(appLoggerLevel)
            AppLogger.setRetentionDays(settings.logRetentionDays)

            YourAlarmApplication.applyTheme(settings.theme)

            updateSaveFabVisibility()
            Toast.makeText(this@SettingsActivity, R.string.settings_saved, Toast.LENGTH_SHORT)
                .show()
        }
    }

    private fun hasUnsavedChanges(): Boolean {
        if (binding.switchShowDisabledLast.isChecked != initialShowDisabledLast) return true
        if (binding.switchShowSnoozing.isChecked != initialShowSnoozing) return true
        if (binding.switchShowGestures.isChecked != initialShowGestures) return true
        if (binding.switchShowVibration.isChecked != initialShowVibration) return true
        if (binding.switchShowNotifications.isChecked != initialShowNotifications) return true
        if (binding.switchShowButtonSettings.isChecked != initialShowButtonSettings) return true
        if (binding.switchShowChallenges.isChecked != initialShowChallenges) return true
        if (binding.switchShowPausedEvents.isChecked != initialShowPausedEvents) return true

        val selectedLimitType =
            if (binding.toggleUpcomingLimitType.checkedButtonId == R.id.btnLimitCount) {
                SettingsRepository.UPCOMING_LIMIT_COUNT
            } else {
                SettingsRepository.UPCOMING_LIMIT_MONTHS
            }
        if (selectedLimitType != initialUpcomingLimitType) return true
        val selectedLimitValue = binding.editUpcomingLimitValue.text.toString().toIntOrNull()
            ?: initialUpcomingLimitValue
        if (selectedLimitValue != initialUpcomingLimitValue) return true

        val selectedSortOrder = when (binding.toggleSortOrder.checkedButtonId) {
            R.id.btnSortByName -> SettingsRepository.SORT_BY_NAME
            else -> SettingsRepository.SORT_BY_NEXT_EVENT
        }
        if (selectedSortOrder != initialSortOrder) return true

        val selectedLogLevel = when (binding.toggleLogLevel.checkedButtonId) {
            R.id.btnLogLevelDebug -> SettingsRepository.LOG_LEVEL_DEBUG
            R.id.btnLogLevelWarn -> SettingsRepository.LOG_LEVEL_WARN
            R.id.btnLogLevelError -> SettingsRepository.LOG_LEVEL_ERROR
            else -> SettingsRepository.LOG_LEVEL_INFO
        }
        if (selectedLogLevel != initialMinLogLevel) return true
        val selectedLogRetention = binding.editLogRetention.text.toString().toIntOrNull()
            ?: initialLogRetentionDays
        if (selectedLogRetention != initialLogRetentionDays) return true

        val selectedTheme = pendingTheme ?: initialTheme
        if (selectedTheme != initialTheme) return true

        return snoozeBulkDisablePending || gesturesBulkDisablePending || vibrationBulkDisablePending || notificationsBulkDisablePending || buttonSettingsBulkResetPending || challengesBulkDisablePending
    }

    private fun updateSaveFabVisibility() {
        binding.fabSave.isVisible = hasUnsavedChanges()
        updateBottomContentPadding()
    }

    private fun updateBottomContentPadding() {
        val defaultBottomPaddingPx = (16 * resources.displayMetrics.density).toInt()
        val bottomPaddingPx = if (binding.fabSave.isVisible) {
            val fabHeight = maxOf(binding.fabSave.height, binding.fabSave.measuredHeight)
            if (fabHeight == 0) {
                binding.fabSave.post { updateBottomContentPadding() }
                defaultBottomPaddingPx
            } else {
                val fabLayoutParams = binding.fabSave.layoutParams as? ViewGroup.MarginLayoutParams
                val fabBottomMargin = fabLayoutParams?.bottomMargin ?: 0
                defaultBottomPaddingPx + fabHeight + fabBottomMargin
            }
        } else {
            defaultBottomPaddingPx
        }
        binding.settingsContent.updatePadding(bottom = bottomPaddingPx)
    }

    private fun saveSettingsAndFinish() {
        lifecycleScope.launch {
            saveSettings()
            finish()
        }
    }

    private fun handleNavigateBack() {
        if (hasUnsavedChanges()) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.unsaved_changes_title)
                .setMessage(R.string.unsaved_changes_message)
                .setPositiveButton(R.string.apply_changes) { _, _ ->
                    saveSettingsAndFinish()
                }
                .setNegativeButton(R.string.discard_changes) { _, _ ->
                    YourAlarmApplication.applyTheme(initialTheme)
                    finish()
                }
                .setNeutralButton(android.R.string.cancel, null)
                .show()
        } else {
            finish()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        handleNavigateBack()
        return true
    }
}
