package app.youralarm

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.text.format.DateFormat
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.URLUtil
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Checkable
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.addTextChangedListener
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointForward
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import app.youralarm.AlarmService.Companion.GESTURE_ACTION_DISMISS
import app.youralarm.AlarmService.Companion.GESTURE_ACTION_NONE
import app.youralarm.AlarmService.Companion.GESTURE_ACTION_SNOOZE
import app.youralarm.data.Alarm
import app.youralarm.data.AppDatabase
import app.youralarm.data.ConfiguredLocation
import app.youralarm.data.HolidayRepository
import app.youralarm.data.SettingsRepository
import app.youralarm.data.Webhook
import app.youralarm.data.decodeFadeInSeconds
import app.youralarm.data.decodeHiddenOptionValue
import app.youralarm.data.encodeFadeInSeconds
import app.youralarm.data.encodeHiddenOptionValue
import app.youralarm.data.isHiddenOptionEnabled
import app.youralarm.data.isInPast
import app.youralarm.util.FileUtils
import app.youralarm.databinding.ActivityEditAlarmBinding
import app.youralarm.databinding.DialogPickAudioBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

class EditAlarmActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "EditAlarmActivity"
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_ALARM_TYPE = "alarm_type"
        private const val DEFAULT_SHAKE_COUNT = 3
        private const val DEFAULT_SNOOZE_MINUTES = 10
        private const val DEFAULT_MAX_SNOOZE_COUNT = 3
        private const val DEFAULT_FADE_IN_SECONDS = 10
        private const val DEFAULT_MAX_RING_DURATION_MINUTES = 10
        private const val DEFAULT_BRIDGE_DAY_REMINDER_HOUR = 20
        private const val DEFAULT_BRIDGE_DAY_REMINDER_MINUTE = 0
        private const val DEFAULT_PRE_ALARM_MINUTES = 60
        private const val DEFAULT_CHALLENGE_SNOOZE_NTH = 1
    }

    private lateinit var binding: ActivityEditAlarmBinding
    private val db by lazy { AppDatabase.getInstance(this) }
    private val scheduler by lazy { AlarmScheduler(this) }
    private val settings by lazy { SettingsRepository(this) }
    private val holidayRepository by lazy { HolidayRepository(this) }
    private val viewModel: EditAlarmViewModel by viewModels {
        EditAlarmViewModel.Factory(
            db.alarmDao(),
            db.webhookDao(),
            holidayRepository,
            scheduler,
            intent.getLongExtra(EXTRA_ALARM_ID, -1L)
        )
    }

    private var existingAlarm: Alarm? = null
    private var selectedSoundUri: String = ""
    private var initialSoundAccessible: Boolean = true
    private var initialFormState: AlarmFormState? = null
    private var configuredLocations: List<ConfiguredLocation> = emptyList()
    private var schoolHolidayLocations: List<ConfiguredLocation> = emptyList()
    private var allWebhooks: List<Webhook> = emptyList()
    private var locationsLoaded: Boolean = false
    private var webhooksLoaded: Boolean = false
    private var selectedWebhooksStart = mutableSetOf<String>()
    private var selectedWebhooksStop = mutableSetOf<String>()
    private var selectedWebhooksSnooze = mutableSetOf<String>()
    private var isNewAlarm: Boolean = false
    private var hasBridgeDayReminderBeenInitialized: Boolean = false

    private var previewMediaPlayer: MediaPlayer? = null
    private var currentDialogBinding: DialogPickAudioBinding? = null
    private var dialogTempSoundUri: String = ""
    private var dialogTempVolume: Int = 100
    private var dialogTempShuffleAfterSnooze: Boolean = false
    private var isPreviewPlaying: Boolean = false
    private var isPreviewLoading: Boolean = false
    private var currentPreviewUri: String? = null
    private var previewUris: List<Uri> = emptyList()
    private var previewCurrentIndex: Int = 0

    private var isProgrammaticChange = false

    private var currentBottomInset = 0
    private var currentLeftInset = 0
    private var currentRightInset = 0

    private var alarmType: Int = Alarm.TYPE_RECURRING
    private var selectedHour: Int = 8
    private var selectedMinute: Int = 0
    private var selectedOneTimeDate: LocalDate? = null
    private var selectedCustomScheduleStartDate: LocalDate = LocalDate.now()
    private var selectedCustomScheduleDays: Int = 7
    private var selectedBridgeDayReminderHour: Int = DEFAULT_BRIDGE_DAY_REMINDER_HOUR
    private var selectedBridgeDayReminderMinute: Int = DEFAULT_BRIDGE_DAY_REMINDER_MINUTE
    private var sameTimeEveryDay: Boolean = true
    private var daysHours: IntArray = IntArray(28) { 8 }
    private var daysMinutes: IntArray = IntArray(28)
    private var selectedStopButtonColor: Int = 0
    private var selectedSnoozeButtonColor: Int = 0
    private var selectedAlarmColor: Int = 0

    private val pastelColors = listOf(
        0xFFFFB3BA.toInt(), // Light Red
        0xFFFFDFBA.toInt(), // Apricot
        0xFFFFFFBA.toInt(), // Pale Yellow
        0xFFBAFFC9.toInt(), // Light Green
        0xFFBAE1FF.toInt(), // Light Blue
        0xFFE0BBE4.toInt(), // Lavender
        0xFFF49AC2.toInt(), // Pale Pink
        0xFFB2F7EF.toInt(), // Mint
        0xFF7BDFF2.toInt(), // Sky Blue
        0xFFD0D1FF.toInt(), // Lilac
        0xFFF2F5FF.toInt(), // Lemon
        0xFFFFCAD4.toInt(), // Peach
        0xFFF4ACB7.toInt(), // Rose
        0xFFFFB4A2.toInt(), // Coral
        0xFFE5989B.toInt(), // Sand
        0xFFB5C99A.toInt(), // Sage
        0xFF84A59D.toInt(), // Teal
        0xFFB79CED.toInt(), // Mauve
        0xFFCFBAF0.toInt(), // Orchid
        0xFFA0C4FF.toInt()  // Baby Blue
    )

    private val pickAudioLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val uri: Uri? = result.data?.data
                if (uri != null) {
                    try {
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (e: Exception) {
                        AppLogger.w(TAG, "Failed to take persistable URI permission for $uri", e)
                    }
                    val uriString = uri.toString()
                    if (currentDialogBinding != null) {
                        dialogTempSoundUri = uriString
                        onSoundPickedInDialog(uriString)
                    } else {
                        selectedSoundUri = uriString
                        updateSelectedSoundDisplay()
                        updateSaveFabVisibility()
                    }
                }
            }
        }

    private val pickFolderLauncher =
        registerForActivityResult(object : ActivityResultContracts.OpenDocumentTree() {
            override fun createIntent(context: Context, input: Uri?): Intent {
                return super.createIntent(context, input).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                }
            }
        }) { uri ->
            if (uri != null) {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (e: Exception) {
                    AppLogger.w(TAG, "Failed to take persistable URI permission for $uri", e)
                }

                // Validate folder contains at least one audio file
                val df = DocumentFile.fromTreeUri(this, uri)
                val hasAudio = df?.listFiles()?.any {
                    it.exists() && it.isFile && it.type?.startsWith("audio/") == true && it.name?.startsWith(
                        "."
                    ) == false
                } ?: false

                if (!hasAudio) {
                    Toast.makeText(this, R.string.folder_contains_no_audio, Toast.LENGTH_LONG)
                        .show()
                } else {
                    val uriString = uri.toString()
                    if (currentDialogBinding != null) {
                        dialogTempSoundUri = uriString
                        onSoundPickedInDialog(uriString)
                    } else {
                        selectedSoundUri = uriString
                        updateSelectedSoundDisplay()
                        updateSaveFabVisibility()
                    }
                }
            }
        }

    private fun onSoundPickedInDialog(uriString: String) {
        currentDialogBinding?.let { db ->
            db.textSelectedSoundDialog.text = getDisplayNameForUri(uriString.toUri())
            isPreviewPlaying = true
            db.btnResetSoundDialog.isVisible = true
            if (FileUtils.isPlaylistOrFolder(this, uriString)) {
                dialogTempShuffleAfterSnooze = true
                db.cbShuffleAfterSnooze.isChecked = true
            }
            previewUris = emptyList() // Force reload
            startPreview(uriString, dialogTempVolume)
            updateAudioDialogUi()
        }
    }

    private val shouldUseSmallChipText: Boolean by lazy {
        val weekdayStrings = listOf(
            getString(R.string.mon),
            getString(R.string.tue),
            getString(R.string.wed),
            getString(R.string.thu),
            getString(R.string.fri),
            getString(R.string.sat),
            getString(R.string.sun)
        )
        weekdayStrings.any { it.length > 2 }
    }

    private val dayViews
        get() = if (alarmType == Alarm.TYPE_CUSTOM_SCHEDULE) {
            // Custom schedule views are managed dynamically in layoutDaysOfWeekChips
            emptyList()
        } else if (sameTimeEveryDay) {
            listOf(
                binding.cbMonday,
                binding.cbTuesday,
                binding.cbWednesday,
                binding.cbThursday,
                binding.cbFriday,
                binding.cbSaturday,
                binding.cbSunday
            )
        } else {
            listOf(
                binding.btnMonday,
                binding.btnTuesday,
                binding.btnWednesday,
                binding.btnThursday,
                binding.btnFriday,
                binding.btnSaturday,
                binding.btnSunday
            )
        }

    private val firstDayOfWeek = Calendar.getInstance().firstDayOfWeek
    private val orderedDayIndices: List<Int> by lazy {
        val firstDayIndex = (firstDayOfWeek + 5) % 7
        (0..6).map { (firstDayIndex + it) % 7 }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityEditAlarmBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.navigationIcon?.setTint(ContextCompat.getColor(this, android.R.color.white))

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.alarmState.collect { alarm ->
                    if (alarm != null && existingAlarm == null) {
                        existingAlarm = alarm
                        isNewAlarm = alarm.id == 0L
                        if (!isNewAlarm) {
                            alarmType = alarm.type
                        }
                        populateUi(alarm)
                    }
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.allWebhooks.collect { webhooks ->
                    allWebhooks = webhooks
                    webhooksLoaded = true
                    updateWebhookSettingsVisibility()
                    updateWebhookChips()
                }
            }
        }

        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
        isNewAlarm = alarmId < 0
        alarmType = if (isNewAlarm) {
            intent.getIntExtra(EXTRA_ALARM_TYPE, Alarm.TYPE_RECURRING)
        } else {
            Alarm.TYPE_RECURRING // Will be updated when alarm is loaded
        }

        if (isNewAlarm && alarmType == Alarm.TYPE_ONETIME) {
            selectedOneTimeDate = LocalDate.now()
        }

        if (isNewAlarm && alarmType == Alarm.TYPE_CUSTOM_SCHEDULE) {
            selectedCustomScheduleStartDate = LocalDate.now()
            selectedCustomScheduleDays = 7
        }

        reorderDayChips()

        lifecycleScope.launch {
            if (isNewAlarm) {
                val alarms = db.alarmDao().getAllAlarmsList()
                val usedNumbers = alarms.mapNotNull { alarm ->
                    val match = Regex(getString(R.string.default_alarm_name) + " (\\d+)").find(alarm.name)
                    match?.groupValues?.get(1)?.toIntOrNull()
                }.toSet()
                var n = 1
                while (usedNumbers.contains(n)) {
                    n++
                }
                val defaultName = getString(R.string.default_alarm_name_format, n)
                binding.viewAlarmName.text = defaultName
                binding.editAlarmName.setText(defaultName)
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            currentBottomInset = systemBars.bottom
            currentLeftInset = systemBars.left
            currentRightInset = systemBars.right

            // Pad AppBarLayout for status bar
            binding.appBarLayout.updatePadding(top = systemBars.top)

            // Adjust FAB margins for navigation bar and side insets
            val fabParams = binding.fabSave.layoutParams as? ViewGroup.MarginLayoutParams
            fabParams?.let {
                val margin16 = (16 * resources.displayMetrics.density).toInt()
                it.bottomMargin = margin16 + systemBars.bottom
                it.rightMargin = margin16 + systemBars.right
                binding.fabSave.layoutParams = it
            }

            updateBottomContentPadding()
            insets
        }

        updateTimeDisplay()

        binding.editAlarmNameIcon.setOnClickListener {
            if (binding.viewAlarmName.isVisible) {
                binding.viewAlarmName.visibility = View.GONE
                binding.editAlarmName.visibility = View.VISIBLE
                val params = binding.editAlarmNameIcon.layoutParams as ConstraintLayout.LayoutParams
                params.startToEnd = ConstraintLayout.LayoutParams.UNSET
                params.horizontalBias = 1.0f
                binding.editAlarmNameIcon.layoutParams = params
                binding.editAlarmName.requestFocus()
                binding.editAlarmName.selectAll()
                binding.abortEditAlarmNameIcon.visibility = View.VISIBLE
                binding.editAlarmNameIcon.setImageResource(R.drawable.ic_check)

                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(binding.editAlarmName, 0)
            } else {
                finishEditingAlarmName()
            }
        }

        binding.abortEditAlarmNameIcon.setOnClickListener {
            binding.editAlarmName.setText(binding.viewAlarmName.text)
            binding.editAlarmName.error = null
            finishEditingAlarmName()
        }

        binding.editAlarmName.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus && binding.editAlarmName.isVisible) {
                finishEditingAlarmName()
            }
        }

        binding.textAlarmTime.setOnClickListener { showTimePicker() }
        binding.switchSameTimeEveryDay.setOnCheckedChangeListener { buttonView, isChecked ->
            sameTimeEveryDay = isChecked
            updateTimePickerVisibility()
            if (!isChecked) {
                // Apply currently set time to all days
                for (i in 0..6) {
                    daysHours[i] = selectedHour
                    daysMinutes[i] = selectedMinute
                }
                if (buttonView.isPressed) {
                    Toast.makeText(this, R.string.same_time_every_day_info, Toast.LENGTH_LONG)
                        .show()
                }
            }
            reorderDayChips()
            updateDayChips()
            updateSaveFabVisibility()
        }
        updateTimePickerVisibility()
        updateDateDisplay()
        binding.textAlarmDate.setOnClickListener { showDatePicker() }
        updateCustomScheduleDisplay()
        binding.textCustomScheduleStartDate.setOnClickListener { showCustomScheduleStartDatePicker() }
        binding.labelDaysOfWeek.text =
            if (alarmType == Alarm.TYPE_CUSTOM_SCHEDULE) getString(R.string.custom_schedule_label) else getString(
                R.string.days_of_week
            )
        binding.editCustomScheduleDays.addTextChangedListener {
            val text = it?.toString() ?: ""
            val days = text.toIntOrNull()
            if (days != null && days in 1..28) {
                binding.layoutCustomScheduleDays.error = null
                selectedCustomScheduleDays = days
                reorderDayChips()
                updateDayChips()
            } else if (alarmType == Alarm.TYPE_CUSTOM_SCHEDULE) {
                binding.layoutCustomScheduleDays.error = if (text.isEmpty()) {
                    getString(R.string.error_custom_schedule_days_required)
                } else {
                    getString(R.string.error_custom_schedule_days_invalid)
                }
            }
            updateSaveFabVisibility()
        }

        binding.editAlarmName.addTextChangedListener {
            if (it?.toString()?.trim()?.isNotEmpty() == true) {
                binding.editAlarmName.error = null
            }
            updateSaveFabVisibility()
        }

        binding.editMaxRingDurationMinutes.addTextChangedListener {
            if (it?.toString()?.toIntOrNull()?.let { it > 0 } == true) {
                binding.layoutMaxRingDurationMinutes.error = null
            }
            updateSaveFabVisibility()
        }

        binding.editFadeInSoundSeconds.addTextChangedListener {
            if (it?.toString()?.toIntOrNull()?.let { it >= 0 } == true) {
                binding.layoutFadeInSoundSeconds.error = null
            }
            updateSaveFabVisibility()
        }

        binding.editFadeInVibrationSeconds.addTextChangedListener {
            if (it?.toString()?.toIntOrNull()?.let { it >= 0 } == true) {
                binding.layoutFadeInVibrationSeconds.error = null
            }
            updateSaveFabVisibility()
        }

        binding.editSnoozeMinutes.addTextChangedListener {
            if (it?.toString()?.toIntOrNull()?.let { it > 0 } == true) {
                binding.layoutSnoozeMinutes.error = null
            }
            updateSaveFabVisibility()
        }

        binding.editPreAlarmMinutes.addTextChangedListener {
            if (it?.toString()?.toIntOrNull()?.let { it > 0 } == true) {
                binding.layoutPreAlarmMinutes.error = null
            }
            updateSaveFabVisibility()
        }

        binding.editMaxSnoozeCount.addTextChangedListener { updateSaveFabVisibility() }
        binding.editShakeCount.addTextChangedListener { updateSaveFabVisibility() }
        binding.editChallengeSnoozeNth.addTextChangedListener { updateSaveFabVisibility() }

        binding.switchBridgeDayCheck.setOnCheckedChangeListener { buttonView, isChecked ->
            updateBridgeDayReminderVisibility()
            if (isChecked && buttonView.isPressed && !hasBridgeDayReminderBeenInitialized) {
                hasBridgeDayReminderBeenInitialized = true
            }
            updateSaveFabVisibility()
        }
        binding.textBridgeDayReminderTime.setOnClickListener {
            if (binding.switchBridgeDayCheck.isChecked && binding.switchBridgeDayCheck.isVisible) {
                showBridgeDayReminderTimePicker()
            }
        }
        updateBridgeDayCheckAvailability()

        binding.btnPickAudio.setOnClickListener { showAudioPickerDialog() }
        binding.fabSave.setOnClickListener { saveAlarm() }

        binding.seekBarVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                updateVolumeLabel(progress)
                updateSaveFabVisibility()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        updateVolumeLabel(binding.seekBarVolume.progress)

        val gestureListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                updateSaveFabVisibility()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        binding.spinnerShakeAction.onItemSelectedListener = gestureListener
        binding.spinnerFlipAction.onItemSelectedListener = gestureListener
        binding.spinnerStopButtonSize.onItemSelectedListener = gestureListener
        binding.spinnerSnoozeButtonSize.onItemSelectedListener = gestureListener
        binding.spinnerStopButtonPosition.onItemSelectedListener = gestureListener
        binding.viewStopButtonColor.setOnClickListener { showColorPicker(isStopButton = true) }
        binding.viewSnoozeButtonColor.setOnClickListener { showColorPicker(isStopButton = false) }
        binding.viewAlarmColor.setOnClickListener { showPastelColorPicker() }
        binding.switchShakeGesture.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isProgrammaticChange) return@setOnCheckedChangeListener
            val action = spinnerIndexToAction(binding.spinnerShakeAction.selectedItemPosition)
            if (isChecked && isChallengeEnabledForAction(action)) {
                isProgrammaticChange = true
                buttonView.isChecked = false
                isProgrammaticChange = false
                val msg =
                    if (action == GESTURE_ACTION_DISMISS) R.string.gesture_challenge_conflict_stop_message else R.string.gesture_challenge_conflict_snooze_message
                showConflictDialog(R.string.gesture_challenge_conflict_title, msg)
            } else {
                updateGestureOptionsVisibility(isShakeGestureEnabled = isChecked)
                updateSaveFabVisibility()
            }
        }
        binding.switchFlipGesture.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isProgrammaticChange) return@setOnCheckedChangeListener
            val action = spinnerIndexToAction(binding.spinnerFlipAction.selectedItemPosition)
            if (isChecked && isChallengeEnabledForAction(action)) {
                isProgrammaticChange = true
                buttonView.isChecked = false
                isProgrammaticChange = false
                val msg =
                    if (action == GESTURE_ACTION_DISMISS) R.string.gesture_challenge_conflict_stop_message else R.string.gesture_challenge_conflict_snooze_message
                showConflictDialog(R.string.gesture_challenge_conflict_title, msg)
            } else {
                updateGestureOptionsVisibility(isFlipGestureEnabled = isChecked)
                updateSaveFabVisibility()
            }
        }
        updateGestureOptionsVisibility()

        binding.spinnerShakeAction.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                private var previousPosition = 0
                override fun onItemSelected(
                    parent: AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long
                ) {
                    if (isProgrammaticChange) {
                        previousPosition = position
                        return
                    }
                    val action = spinnerIndexToAction(position)
                    if (binding.switchShakeGesture.isChecked && isChallengeEnabledForAction(action)) {
                        isProgrammaticChange = true
                        binding.spinnerShakeAction.setSelection(previousPosition)
                        isProgrammaticChange = false
                        val msg =
                            if (action == GESTURE_ACTION_DISMISS) R.string.gesture_challenge_conflict_stop_message else R.string.gesture_challenge_conflict_snooze_message
                        showConflictDialog(R.string.gesture_challenge_conflict_title, msg)
                    } else {
                        previousPosition = position
                        updateSaveFabVisibility()
                    }
                }

                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        binding.spinnerFlipAction.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                private var previousPosition = 0
                override fun onItemSelected(
                    parent: AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long
                ) {
                    if (isProgrammaticChange) {
                        previousPosition = position
                        return
                    }
                    val action = spinnerIndexToAction(position)
                    if (binding.switchFlipGesture.isChecked && isChallengeEnabledForAction(action)) {
                        isProgrammaticChange = true
                        binding.spinnerFlipAction.setSelection(previousPosition)
                        isProgrammaticChange = false
                        val msg =
                            if (action == GESTURE_ACTION_DISMISS) R.string.gesture_challenge_conflict_stop_message else R.string.gesture_challenge_conflict_snooze_message
                        showConflictDialog(R.string.gesture_challenge_conflict_title, msg)
                    } else {
                        previousPosition = position
                        updateSaveFabVisibility()
                    }
                }

                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }

        binding.switchFadeInSound.setOnCheckedChangeListener { _, _ ->
            updateFadeInVisibility()
            updateSaveFabVisibility()
        }
        binding.switchVibrateFadeIn.setOnCheckedChangeListener { _, _ ->
            updateFadeInVibrationVisibility()
            updateSaveFabVisibility()
        }
        binding.switchMaxRingDuration.setOnCheckedChangeListener { _, _ ->
            updateMaxRingDurationVisibility()
            updateSaveFabVisibility()
        }
        binding.switchPlaySound.setOnCheckedChangeListener { _, _ ->
            updateSoundSettingsVisibility()
            updateSaveFabVisibility()
        }
        binding.switchVibrate.setOnCheckedChangeListener { _, _ ->
            updateVibrateOptionsVisibility()
            updateSaveFabVisibility()
        }
        binding.switchSnoozeEnabled.setOnCheckedChangeListener { _, _ ->
            updateSnoozeInputVisibility()
            updateGestureSpinners()
            updateButtonSettingsVisibility()
            updateChallengeVisibility()
            updateWebhookSnoozeVisibility()
            updateSaveFabVisibility()
        }
        binding.switchLimitSnoozeCount.setOnCheckedChangeListener { _, _ ->
            updateSnoozeInputVisibility()
            updateSaveFabVisibility()
        }

        binding.switchChallengeStop.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isProgrammaticChange) return@setOnCheckedChangeListener
            if (isChecked && isGestureSetForAction(GESTURE_ACTION_DISMISS)) {
                isProgrammaticChange = true
                buttonView.isChecked = false
                isProgrammaticChange = false
                showConflictDialog(
                    R.string.challenge_gesture_conflict_title,
                    R.string.challenge_gesture_conflict_stop_message
                )
            } else {
                updateChallengeVisibility()
                updateSaveFabVisibility()
            }
        }
        binding.switchChallengeSnooze.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isProgrammaticChange) return@setOnCheckedChangeListener
            if (isChecked && isGestureSetForAction(GESTURE_ACTION_SNOOZE)) {
                isProgrammaticChange = true
                buttonView.isChecked = false
                isProgrammaticChange = false
                showConflictDialog(
                    R.string.challenge_gesture_conflict_title,
                    R.string.challenge_gesture_conflict_snooze_message
                )
            } else {
                updateChallengeVisibility()
                updateSaveFabVisibility()
            }
        }
        binding.chipChallengeStopMath.setOnCheckedChangeListener { _, _ -> updateSaveFabVisibility() }
        binding.chipChallengeStopMemory.setOnCheckedChangeListener { _, _ -> updateSaveFabVisibility() }
        binding.chipChallengeStopTyping.setOnCheckedChangeListener { _, _ -> updateSaveFabVisibility() }
        binding.chipChallengeSnoozeMath.setOnCheckedChangeListener { _, _ -> updateSaveFabVisibility() }
        binding.chipChallengeSnoozeMemory.setOnCheckedChangeListener { _, _ -> updateSaveFabVisibility() }
        binding.chipChallengeSnoozeTyping.setOnCheckedChangeListener { _, _ -> updateSaveFabVisibility() }

        binding.switchEnablePreAlarmNotification.setOnCheckedChangeListener { _, _ ->
            updatePreAlarmVisibility()
            updateSaveFabVisibility()
        }

        binding.layoutSnoozeSettings.isVisible = settings.showSnoozing
        binding.layoutGestureSettings.isVisible = settings.showGestures
        binding.layoutVibrationSettings.isVisible = settings.showVibration
        binding.layoutNotificationSettings.isVisible = settings.showNotifications
        binding.layoutButtonSettings.isVisible = settings.showButtonSettings
        binding.layoutChallengesSettings.isVisible = settings.showChallenges

        setupHolidayControls()
        setupWebhookControls()
        setupSaveFabStateTracking()

        if (alarmId >= 0) {
            lifecycleScope.launch {
                val alarm = db.alarmDao().getAlarmById(alarmId)
                if (alarm != null) {
                    existingAlarm = alarm
                    invalidateOptionsMenu()
                    populateUi(alarm)
                    trySetInitialFormState()
                }
            }
        } else {
            // Default: all weekdays enabled
            val chips = listOf(
                binding.cbMonday,
                binding.cbTuesday,
                binding.cbWednesday,
                binding.cbThursday,
                binding.cbFriday,
                binding.cbSaturday,
                binding.cbSunday
            )
            val buttons = listOf(
                binding.btnMonday,
                binding.btnTuesday,
                binding.btnWednesday,
                binding.btnThursday,
                binding.btnFriday,
                binding.btnSaturday,
                binding.btnSunday
            )
            for (i in 0..4) {
                chips[i].isChecked = true
                buttons[i].isChecked = true
            }
            binding.editShakeCount.setText(DEFAULT_SHAKE_COUNT.toString())
            binding.editSnoozeMinutes.setText(DEFAULT_SNOOZE_MINUTES.toString())
            binding.editChallengeSnoozeNth.setText(DEFAULT_CHALLENGE_SNOOZE_NTH.toString())
            binding.switchMaxRingDuration.isChecked = true
            binding.editMaxRingDurationMinutes.setText(DEFAULT_MAX_RING_DURATION_MINUTES.toString())
            updateColorPreviews()
            updateFadeInVisibility()
            updateVibrateOptionsVisibility()
            updateMaxRingDurationVisibility()
            updateSnoozeInputVisibility()
            updateGestureSpinners()
            updateSelectedSoundDisplay()
            updateButtonSettingsVisibility()
            updatePreAlarmVisibility()
            updateDayChips()
            trySetInitialFormState()
        }

        onBackPressedDispatcher.addCallback(this) {
            handleNavigateBack()
        }
    }

    private fun reorderDayChips() {
        val layout = binding.layoutRecurringOptions
        if (layout.childCount > 1) {
            layout.removeViews(1, layout.childCount - 1)
        }

        // Hide all standard views
        val allStandardDayViews = listOf(
            binding.cbMonday, binding.cbTuesday, binding.cbWednesday,
            binding.cbThursday, binding.cbFriday, binding.cbSaturday, binding.cbSunday,
            binding.btnMonday, binding.btnTuesday, binding.btnWednesday,
            binding.btnThursday, binding.btnFriday, binding.btnSaturday, binding.btnSunday
        )
        allStandardDayViews.forEach { it.visibility = View.GONE }
        binding.rowStandardDays.visibility = View.GONE

        if (alarmType == Alarm.TYPE_CUSTOM_SCHEDULE) {
            binding.labelDaysOfWeek.text = getString(R.string.custom_schedule_label)
            val numDays = selectedCustomScheduleDays.coerceIn(1, 28)
            val bitmask = existingAlarm?.daysBitmask ?: ((1 shl numDays) - 1)
            val margin = (4 * resources.displayMetrics.density).toInt()

            val maxPerRow = 5
            val numRows = (numDays + (maxPerRow - 1)) / maxPerRow
            for (row in 0 until numRows) {
                val rowLayout = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = if (row > 0) margin else (8 * resources.displayMetrics.density).toInt()
                    }
                }

                val startDay = row * maxPerRow
                val endDay = minOf(startDay + maxPerRow, numDays)

                for (i in startDay until endDay) {
                    val dayIdx = i
                    val isChecked = (bitmask and (1 shl dayIdx)) != 0
                    val view: View = if (sameTimeEveryDay) {
                        Chip(this).apply {
                            id = View.generateViewId()
                            text = getString(R.string.day_n, dayIdx + 1)
                            isCheckable = true
                            setEnsureMinTouchTargetSize(true)
                            minHeight = (48 * resources.displayMetrics.density).toInt()
                            this.isChecked = isChecked
                            setOnClickListener {
                                updateSaveFabVisibility()
                            }
                        }
                    } else {
                        MaterialButton(
                            this,
                            null,
                            com.google.android.material.R.attr.materialButtonOutlinedStyle
                        ).apply {
                            id = View.generateViewId()
                            insetTop = 0
                            insetBottom = 0
                            setPadding(0, 0, 0, 0)
                            textSize = 11f
                            isAllCaps = false
                            cornerRadius = (8 * resources.displayMetrics.density).toInt()
                            layoutParams = LinearLayout.LayoutParams(
                                0,
                                (64 * resources.displayMetrics.density).toInt(),
                                1f
                            )
                            text = getString(R.string.day_n, dayIdx + 1)
                            isCheckable = true
                            this.isChecked = isChecked
                            setOnLongClickListener {
                                showTimePickerForDay(dayIdx)
                                updateSaveFabVisibility()
                                true
                            }
                        }
                    }

                    val params = if (view.layoutParams is LinearLayout.LayoutParams) {
                        view.layoutParams as LinearLayout.LayoutParams
                    } else {
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    if (i < endDay - 1) params.marginEnd = margin
                    view.layoutParams = params
                    rowLayout.addView(view)
                }

                // Add empty spacers to align items if the last row has fewer than maxPerRow items
                val itemsInRow = endDay - startDay
                repeat(maxPerRow - itemsInRow) {
                    val spacer = View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, 0, 1f)
                    }
                    rowLayout.addView(spacer)
                }

                layout.addView(rowLayout)
            }
        } else {
            binding.labelDaysOfWeek.text = getString(R.string.days_of_week)
            binding.rowStandardDays.visibility = View.VISIBLE
            val views = dayViews
            binding.rowStandardDays.removeAllViews()
            val margin = (2 * resources.displayMetrics.density).toInt()
            for (i in 0..6) {
                val index = orderedDayIndices[i]
                val view = views[index] as View
                view.visibility = View.VISIBLE
                val params = view.layoutParams as LinearLayout.LayoutParams
                params.width = 0
                params.height = ViewGroup.LayoutParams.WRAP_CONTENT
                params.weight = 1f
                params.marginEnd = if (i < 6) margin else 0
                view.layoutParams = params
                if (view is Chip && shouldUseSmallChipText) {
                    view.textSize = 11f
                }
                binding.rowStandardDays.addView(view)
            }
            layout.addView(binding.rowStandardDays)
        }
    }

    private fun updateVolumeLabel(progress: Int) {
        binding.labelVolume.text = getString(R.string.ringtone_volume, progress)
    }

    private fun updateSelectedSoundDisplay() {
        binding.textSelectedSound.text = when {
            selectedSoundUri.isBlank() -> getString(R.string.default_sound)
            URLUtil.isHttpUrl(selectedSoundUri) || URLUtil.isHttpsUrl(selectedSoundUri) -> selectedSoundUri
            else -> getDisplayNameForUri(selectedSoundUri.toUri())
        }
        val isAccessible = FileUtils.isUriAccessible(this, selectedSoundUri)
        if (isAccessible) {
            binding.textSelectedSound.paintFlags = binding.textSelectedSound.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            binding.textSelectedSound.setTextColor(ContextCompat.getColor(this, R.color.colorSecondaryText))
        } else {
            binding.textSelectedSound.paintFlags = binding.textSelectedSound.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            binding.textSelectedSound.setTextColor(ContextCompat.getColor(this, android.R.color.holo_red_dark))
        }
    }

    private fun populateUi(alarm: Alarm) {
        binding.viewAlarmName.text = alarm.name
        binding.editAlarmName.setText(alarm.name)
        if (!isNewAlarm) {
            alarmType = alarm.type
        }
        selectedAlarmColor = alarm.color
        selectedHour = alarm.hour
        selectedMinute = alarm.minute
        selectedOneTimeDate = alarm.oneTimeDate
        selectedCustomScheduleDays = alarm.customScheduleDays
        selectedCustomScheduleStartDate = alarm.customScheduleStartDate
        sameTimeEveryDay = alarm.sameTimeEveryDay
        binding.switchSameTimeEveryDay.isChecked = sameTimeEveryDay
        val hList = alarm.daysHours.split(",").map { it.trim().toIntOrNull() ?: alarm.hour }
        val mList = alarm.daysMinutes.split(",").map { it.trim().toIntOrNull() ?: alarm.minute }
        for (i in 0 until 28) {
            daysHours[i] = hList.getOrElse(i) { alarm.hour }
            daysMinutes[i] = mList.getOrElse(i) { alarm.minute }
        }
        updateTimeDisplay()
        updateTimePickerVisibility()
        updateDateDisplay()
        updateCustomScheduleDisplay()
        binding.labelDaysOfWeek.text =
            if (alarmType == Alarm.TYPE_CUSTOM_SCHEDULE) getString(R.string.custom_schedule_label) else getString(
                R.string.days_of_week
            )
        reorderDayChips()
        val chips = listOf(
            binding.cbMonday,
            binding.cbTuesday,
            binding.cbWednesday,
            binding.cbThursday,
            binding.cbFriday,
            binding.cbSaturday,
            binding.cbSunday
        )
        val buttons = listOf(
            binding.btnMonday,
            binding.btnTuesday,
            binding.btnWednesday,
            binding.btnThursday,
            binding.btnFriday,
            binding.btnSaturday,
            binding.btnSunday
        )
        for (i in 0..6) {
            val isChecked = alarm.daysBitmask and (1 shl i) != 0
            chips[i].isChecked = isChecked
            buttons[i].isChecked = isChecked
        }
        updateDayChips()
        val holidayEnabled = alarm.holidayCountry.isHiddenOptionEnabled()
        val schoolHolidayEnabled = alarm.schoolHolidayCountry.isHiddenOptionEnabled()

        binding.switchHoliday.isChecked = holidayEnabled
        binding.switchSchoolHoliday.isChecked = schoolHolidayEnabled

        updateHolidayOptionsVisibility(holidayEnabled)
        updateSchoolHolidayOptionsVisibility(schoolHolidayEnabled)

        // Holiday location selection will be applied after locations are loaded in setupHolidayControls
        binding.switchBridgeDayCheck.isChecked = alarm.useBridgeDayCheck
        selectedBridgeDayReminderHour = alarm.bridgeDayReminderHour
        selectedBridgeDayReminderMinute = alarm.bridgeDayReminderMinute
        hasBridgeDayReminderBeenInitialized =
            alarm.useBridgeDayCheck ||
                    alarm.bridgeDayReminderHour != DEFAULT_BRIDGE_DAY_REMINDER_HOUR ||
                    alarm.bridgeDayReminderMinute != DEFAULT_BRIDGE_DAY_REMINDER_MINUTE
        updateBridgeDayCheckAvailability()
        updateBridgeDayReminderTimeDisplay()
        binding.editSnoozeMinutes.setText(alarm.snoozeMinutes.toString())
        binding.switchLimitSnoozeCount.isChecked = alarm.limitSnoozeCount
        binding.editMaxSnoozeCount.setText(alarm.maxSnoozeCount.toString())
        binding.switchPlaySound.isChecked = alarm.playSound
        selectedSoundUri = alarm.soundUri
        selectedShuffleAfterSnooze = alarm.shuffleAudioAfterSnooze
        updateSelectedSoundDisplay()
        val volume = alarm.volume.coerceIn(1, 100)
        binding.seekBarVolume.progress = volume
        updateVolumeLabel(volume)
        binding.switchFadeInSound.isChecked = alarm.fadeInSeconds > 0
        binding.editFadeInSoundSeconds.setText(
            if (alarm.fadeInSeconds != 0) alarm.fadeInSeconds.decodeFadeInSeconds().toString()
            else ""
        )
        binding.switchVibrate.isChecked = alarm.vibrate
        binding.switchVibrateFadeIn.isChecked = alarm.fadeInVibrationSeconds > 0
        binding.editFadeInVibrationSeconds.setText(
            if (alarm.fadeInVibrationSeconds != 0) alarm.fadeInVibrationSeconds.decodeFadeInSeconds()
                .toString()
            else ""
        )
        binding.switchSnoozeEnabled.isChecked = alarm.snoozeEnabled
        binding.editShakeCount.setText(alarm.shakeCount.toString())
        binding.switchShakeGesture.isChecked = alarm.shakeAction != GESTURE_ACTION_NONE
        binding.switchFlipGesture.isChecked = alarm.flipAction != GESTURE_ACTION_NONE
        updateGestureSpinners()
        val maxIndex = binding.spinnerShakeAction.adapter.count - 1
        binding.spinnerShakeAction.setSelection(actionToSpinnerIndex(alarm.shakeAction, maxIndex))
        binding.spinnerFlipAction.setSelection(actionToSpinnerIndex(alarm.flipAction, maxIndex))
        binding.switchMaxRingDuration.isChecked = alarm.useMaxRingDuration
        binding.editMaxRingDurationMinutes.setText(alarm.maxRingDurationMinutes.toString())
        binding.switchEnablePreAlarmNotification.isChecked = alarm.enablePreAlarmNotification
        binding.editPreAlarmMinutes.setText(alarm.preAlarmMinutes.toString())
        binding.spinnerSnoozeButtonSize.setSelection(alarm.snoozeButtonSize)
        binding.spinnerStopButtonSize.setSelection(alarm.stopButtonSize)
        binding.spinnerStopButtonPosition.setSelection(if (alarm.stopButtonAtTop) 0 else 1)
        selectedStopButtonColor = alarm.stopButtonColor
        selectedSnoozeButtonColor = alarm.snoozeButtonColor
        binding.switchChallengeStop.isChecked = alarm.challengeStop
        binding.switchChallengeSnooze.isChecked = alarm.challengeSnooze
        binding.editChallengeSnoozeNth.setText(alarm.challengeSnoozeNth.toString())
        val challengesStop = alarm.selectedChallengesStop.split(",").toSet()
        binding.chipChallengeStopMath.isChecked = challengesStop.contains("math")
        binding.chipChallengeStopMemory.isChecked = challengesStop.contains("memory")
        binding.chipChallengeStopTyping.isChecked = challengesStop.contains("typing")
        val challengesSnooze = alarm.selectedChallengesSnooze.split(",").toSet()
        binding.chipChallengeSnoozeMath.isChecked = challengesSnooze.contains("math")
        binding.chipChallengeSnoozeMemory.isChecked = challengesSnooze.contains("memory")
        binding.chipChallengeSnoozeTyping.isChecked = challengesSnooze.contains("typing")

        updateColorPreviews()
        updateFadeInVisibility()
        updateFadeInVibrationVisibility()
        updateVibrateOptionsVisibility()
        updateMaxRingDurationVisibility()
        updateSoundSettingsVisibility()
        updateGestureOptionsVisibility()
        updateSnoozeInputVisibility()
        updateButtonSettingsVisibility()
        updateChallengeVisibility()
        updatePreAlarmVisibility()
    }

    private fun updateColorPreviews() {
        val defaultStopColor = ContextCompat.getColor(this, R.color.colorPrimary)
        val defaultSnoozeColor = ContextCompat.getColor(this, R.color.colorAccent)

        val stopColor =
            if (selectedStopButtonColor != 0) selectedStopButtonColor else defaultStopColor
        val snoozeColor =
            if (selectedSnoozeButtonColor != 0) selectedSnoozeButtonColor else defaultSnoozeColor

        (binding.viewStopButtonColor.background?.mutate() as? GradientDrawable)?.setColor(
            stopColor
        )
        (binding.viewSnoozeButtonColor.background?.mutate() as? GradientDrawable)?.setColor(
            snoozeColor
        )
        (binding.viewAlarmColor.background?.mutate() as? GradientDrawable)?.setColor(
            if (selectedAlarmColor != 0) selectedAlarmColor else Color.TRANSPARENT
        )
    }

    private fun showColorPicker(isStopButton: Boolean) {
        var currentColor = if (isStopButton) {
            if (selectedStopButtonColor != 0) selectedStopButtonColor else ContextCompat.getColor(
                this,
                R.color.colorPrimary
            )
        } else {
            if (selectedSnoozeButtonColor != 0) selectedSnoozeButtonColor else ContextCompat.getColor(
                this,
                R.color.colorAccent
            )
        }

        val dialogBinding =
            app.youralarm.databinding.DialogColorPickerBinding.inflate(layoutInflater)
        dialogBinding.textTitle.visibility = View.GONE
        dialogBinding.colorWheel.setColor(currentColor)
        (dialogBinding.colorPreview.background?.mutate() as? GradientDrawable)?.setColor(
            currentColor
        )
        dialogBinding.editHexColor.setText(String.format("#%06X", (0xFFFFFF and currentColor)))

        dialogBinding.colorWheel.onColorChanged = { color ->
            currentColor = color
            (dialogBinding.colorPreview.background?.mutate() as? GradientDrawable)?.setColor(
                color
            )
            dialogBinding.editHexColor.setText(String.format("#%06X", (0xFFFFFF and color)))
        }

        dialogBinding.editHexColor.addTextChangedListener {
            val text = it?.toString() ?: ""
            try {
                val color = text.toColorInt()
                currentColor = color
                dialogBinding.colorWheel.setColor(color)
                (dialogBinding.colorPreview.background?.mutate() as? GradientDrawable)?.setColor(
                    color
                )
                dialogBinding.textError.visibility = View.GONE
            } catch (e: Exception) {
                AppLogger.d(TAG, "Invalid hex color entered: $text (${e.message})")
                dialogBinding.textError.visibility = View.VISIBLE
            }
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(if (isStopButton) R.string.stop_button_color else R.string.snooze_button_color)
            .setView(dialogBinding.root)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (isStopButton) {
                    selectedStopButtonColor = currentColor
                } else {
                    selectedSnoozeButtonColor = currentColor
                }
                updateColorPreviews()
                updateSaveFabVisibility()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.reset_to_default) { _, _ ->
                if (isStopButton) {
                    selectedStopButtonColor = 0
                } else {
                    selectedSnoozeButtonColor = 0
                }
                updateColorPreviews()
                updateSaveFabVisibility()
            }
            .show()
    }

    private fun updateTimeDisplay() {
        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, selectedHour)
            set(Calendar.MINUTE, selectedMinute)
        }
        binding.textAlarmTime.text = DateFormat.getTimeFormat(this).format(calendar.time)
        if (sameTimeEveryDay) {
            updateDayChips()
        }
    }

    private fun updateDateDisplay() {
        if (alarmType == Alarm.TYPE_ONETIME) {
            val date = selectedOneTimeDate ?: LocalDate.now()
            val calendar = Calendar.getInstance().apply {
                set(date.year, date.monthValue - 1, date.dayOfMonth)
            }
            binding.textAlarmDate.text = DateFormat.getDateFormat(this).format(calendar.time)
            binding.labelAlarmDate.isVisible = true
            binding.textAlarmDate.isVisible = true
            binding.layoutRecurringOptions.isVisible = false
            binding.layoutCustomScheduleOptions.isVisible = false
        } else if (alarmType == Alarm.TYPE_CUSTOM_SCHEDULE) {
            binding.labelAlarmDate.isVisible = false
            binding.textAlarmDate.isVisible = false
            binding.layoutRecurringOptions.isVisible = true
            binding.layoutCustomScheduleOptions.isVisible = true
            updateCustomScheduleDisplay()
        } else {
            binding.labelAlarmDate.isVisible = false
            binding.textAlarmDate.isVisible = false
            binding.layoutRecurringOptions.isVisible = true
            binding.layoutCustomScheduleOptions.isVisible = false
        }
    }

    private fun updateCustomScheduleDisplay() {
        binding.editCustomScheduleDays.setText(selectedCustomScheduleDays.toString())
        val date = selectedCustomScheduleStartDate
        val calendar = Calendar.getInstance().apply {
            set(date.year, date.monthValue - 1, date.dayOfMonth)
        }
        binding.textCustomScheduleStartDate.text =
            DateFormat.getDateFormat(this).format(calendar.time)
    }

    private fun showCustomScheduleStartDatePicker() {
        val constraintsBuilder = CalendarConstraints.Builder()
        val currentSelection = selectedCustomScheduleStartDate.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()

        val picker = MaterialDatePicker.Builder.datePicker()
            .setTheme(R.style.Theme_YourAlarm_DatePicker)
            .setTitleText(R.string.custom_schedule_start_date)
            .setSelection(currentSelection)
            .setCalendarConstraints(constraintsBuilder.build())
            .build()

        picker.addOnPositiveButtonClickListener { selection ->
            selectedCustomScheduleStartDate = Instant.ofEpochMilli(selection).atZone(ZoneId.of("UTC")).toLocalDate()
            updateCustomScheduleDisplay()
            updateSaveFabVisibility()
        }

        picker.show(supportFragmentManager, "custom_schedule_start_date_picker")
    }

    private fun showDatePicker() {
        val constraintsBuilder = CalendarConstraints.Builder()
            .setValidator(DateValidatorPointForward.now())

        val date = selectedOneTimeDate ?: LocalDate.now()
        val currentSelection = date.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()

        val picker = MaterialDatePicker.Builder.datePicker()
            .setTheme(R.style.Theme_YourAlarm_DatePicker)
            .setTitleText(R.string.alarm_date)
            .setSelection(currentSelection)
            .setCalendarConstraints(constraintsBuilder.build())
            .build()

        picker.addOnPositiveButtonClickListener { selection ->
            selectedOneTimeDate = Instant.ofEpochMilli(selection).atZone(ZoneId.of("UTC")).toLocalDate()
            updateDateDisplay()
            updateSaveFabVisibility()
        }

        picker.show(supportFragmentManager, "date_picker")
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(binding.root.windowToken, 0)
    }

    private fun finishEditingAlarmName() {
        if (binding.editAlarmName.isVisible) {
            val name = binding.editAlarmName.text.toString().trim()
            if (name.isEmpty()) {
                binding.editAlarmName.error = getString(R.string.error_name_required)
                return
            }
            binding.editAlarmName.error = null
            binding.viewAlarmName.text = name
            binding.viewAlarmName.visibility = View.VISIBLE
            binding.editAlarmName.visibility = View.GONE
            binding.abortEditAlarmNameIcon.visibility = View.GONE
            val params = binding.editAlarmNameIcon.layoutParams as ConstraintLayout.LayoutParams
            params.startToEnd = R.id.viewAlarmName
            params.horizontalBias = 0.0f
            binding.editAlarmNameIcon.layoutParams = params
            binding.editAlarmNameIcon.setImageResource(R.drawable.ic_pencil)

            hideKeyboard()
        }
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent?): Boolean {
        if (ev?.action == android.view.MotionEvent.ACTION_DOWN) {
            val v = currentFocus
            if (v is android.widget.EditText && v.id == R.id.editAlarmName) {
                val outRect = android.graphics.Rect()
                v.getGlobalVisibleRect(outRect)
                if (!outRect.contains(ev.rawX.toInt(), ev.rawY.toInt())) {
                    // Check if it's not the icons either
                    val iconRect = android.graphics.Rect()
                    binding.editAlarmNameIcon.getGlobalVisibleRect(iconRect)
                    val abortRect = android.graphics.Rect()
                    binding.abortEditAlarmNameIcon.getGlobalVisibleRect(abortRect)

                    if (!iconRect.contains(ev.rawX.toInt(), ev.rawY.toInt()) &&
                        !abortRect.contains(ev.rawX.toInt(), ev.rawY.toInt())
                    ) {
                        finishEditingAlarmName()
                        v.clearFocus()
                    }
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun showTimePicker() {
        val is24Hour = DateFormat.is24HourFormat(this)
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(if (is24Hour) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H)
            .setHour(selectedHour)
            .setMinute(selectedMinute)
            .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
            .setTitleText(getString(R.string.alarm_time))
            .build()

        picker.addOnPositiveButtonClickListener {
            selectedHour = picker.hour
            selectedMinute = picker.minute
            updateTimeDisplay()
            updateSaveFabVisibility()
        }

        picker.show(supportFragmentManager, "time_picker")
    }

    private fun showBridgeDayReminderTimePicker() {
        val is24Hour = DateFormat.is24HourFormat(this)
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(if (is24Hour) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H)
            .setHour(selectedBridgeDayReminderHour)
            .setMinute(selectedBridgeDayReminderMinute)
            .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
            .setTitleText(getString(R.string.bridge_day_reminder_time))
            .build()

        picker.addOnPositiveButtonClickListener {
            hasBridgeDayReminderBeenInitialized = true
            selectedBridgeDayReminderHour = picker.hour
            selectedBridgeDayReminderMinute = picker.minute
            updateBridgeDayReminderTimeDisplay()
            updateSaveFabVisibility()
        }

        picker.show(supportFragmentManager, "bridge_day_time_picker")
    }

    private fun updateBridgeDayReminderTimeDisplay() {
        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, selectedBridgeDayReminderHour)
            set(Calendar.MINUTE, selectedBridgeDayReminderMinute)
        }
        binding.textBridgeDayReminderTime.text =
            DateFormat.getTimeFormat(this).format(calendar.time)
    }

    private fun pickSoundFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            putExtra(
                Intent.EXTRA_MIME_TYPES, arrayOf(
                    "audio/*",
                    "audio/x-mpegurl",
                    "audio/mpegurl",
                    "application/vnd.apple.mpegurl",
                    "application/x-mpegurl",
                    "audio/scpls",
                    "application/x-scpls"
                )
            )
        }
        pickAudioLauncher.launch(intent)
    }

    private fun pickFolder() {
        pickFolderLauncher.launch(null)
    }

    private fun showSoundUrlDialog(initialUri: String, onUrlSet: (String) -> Unit) {
        val input = TextInputEditText(this).apply {
            inputType =
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            hint = getString(R.string.sound_url_hint)
            setText(initialUri.takeIf { URLUtil.isHttpUrl(it) || URLUtil.isHttpsUrl(it) })
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (16 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.set_sound_url)
            .setView(container)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val entered = input.text?.toString()?.trim().orEmpty()
                val isValidUrl = URLUtil.isHttpUrl(entered) || URLUtil.isHttpsUrl(entered)
                if (!isValidUrl) {
                    Toast.makeText(this, R.string.invalid_sound_url, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                onUrlSet(entered)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showOnlineAudioDisclaimer(onAccepted: () -> Unit) {
        if (settings.onlineAudioDisclaimerAccepted) {
            onAccepted()
            return
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.disclaimer_title)
            .setMessage(R.string.online_audio_disclaimer_message)
            .setNegativeButton(R.string.disclaimer_reject, null)
            .setPositiveButton(R.string.disclaimer_accept) { _, _ ->
                settings.onlineAudioDisclaimerAccepted = true
                onAccepted()
            }
            .show()
    }

    private fun showAudioPickerDialog() {
        val db = DialogPickAudioBinding.inflate(layoutInflater)
        currentDialogBinding = db
        dialogTempSoundUri = selectedSoundUri
        dialogTempVolume = binding.seekBarVolume.progress
        dialogTempShuffleAfterSnooze = selectedShuffleAfterSnooze
        isPreviewPlaying = false
        isPreviewLoading = false

        db.seekBarVolumeDialog.progress = dialogTempVolume
        db.cbShuffleAfterSnooze.isChecked = dialogTempShuffleAfterSnooze
        updateAudioDialogUi()

        db.btnPlayStopPreview.setOnClickListener {
            if (isPreviewPlaying) {
                pausePreview()
                isPreviewPlaying = false
            } else {
                if (previewMediaPlayer != null && currentPreviewUri == dialogTempSoundUri && !FileUtils.isPlaylistOrFolder(
                        this,
                        dialogTempSoundUri
                    )
                ) {
                    previewMediaPlayer?.start()
                    isPreviewPlaying = true
                } else {
                    previewUris = emptyList() // Force reload
                    startPreview(dialogTempSoundUri, dialogTempVolume)
                    isPreviewPlaying = true
                }
            }
            updateAudioDialogUi()
        }

        db.btnResetSoundDialog.setOnClickListener {
            dialogTempSoundUri = ""
            releasePreview()
            isPreviewPlaying = false
            isPreviewLoading = false
            updateAudioDialogUi()
        }

        db.btnPickSoundFileDialog.setOnClickListener {
            pickSoundFile()
        }

        db.btnPickFolderDialog.setOnClickListener {
            pickFolder()
        }

        db.btnSetSoundUrlDialog.setOnClickListener {
            showOnlineAudioDisclaimer {
                showSoundUrlDialog(dialogTempSoundUri) { url ->
                    dialogTempSoundUri = url
                    isPreviewPlaying = true
                    startPreview(dialogTempSoundUri, dialogTempVolume)
                    updateAudioDialogUi()
                }
            }
        }

        db.cbShuffleAfterSnooze.setOnCheckedChangeListener { _, isChecked ->
            dialogTempShuffleAfterSnooze = isChecked
        }

        db.seekBarVolumeDialog.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                dialogTempVolume = progress
                updateAudioDialogUi()
                if (isPreviewPlaying) {
                    updatePreviewVolume(progress)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.alarm_sound)
            .setView(db.root)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                selectedSoundUri = dialogTempSoundUri
                binding.seekBarVolume.progress = dialogTempVolume
                this.selectedShuffleAfterSnooze = dialogTempShuffleAfterSnooze

                updateVolumeLabel(dialogTempVolume)
                updateSelectedSoundDisplay()
                updateSaveFabVisibility()
                cleanupDialog()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ ->
                cleanupDialog()
            }
            .setOnCancelListener {
                cleanupDialog()
            }
            .show()
    }

    private var selectedShuffleAfterSnooze: Boolean = false

    private fun updateAudioDialogUi() {
        val db = currentDialogBinding ?: return
        db.textSelectedSoundDialog.text = when {
            dialogTempSoundUri.isBlank() -> getString(R.string.default_sound)
            URLUtil.isHttpUrl(dialogTempSoundUri) || URLUtil.isHttpsUrl(dialogTempSoundUri) -> dialogTempSoundUri
            else -> getDisplayNameForUri(dialogTempSoundUri.toUri())
        }
        val isAccessible = FileUtils.isUriAccessible(this, dialogTempSoundUri)
        if (isAccessible) {
            db.textSelectedSoundDialog.paintFlags = db.textSelectedSoundDialog.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            db.textSelectedSoundDialog.setTextColor(ContextCompat.getColor(this, R.color.colorSecondaryText))
        } else {
            db.textSelectedSoundDialog.paintFlags = db.textSelectedSoundDialog.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            db.textSelectedSoundDialog.setTextColor(ContextCompat.getColor(this, android.R.color.holo_red_dark))
        }
        db.progressPreviewLoading.isVisible = isPreviewLoading
        db.btnPlayStopPreview.isVisible = !isPreviewLoading
        db.btnPlayStopPreview.setImageResource(
            if (isPreviewPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
        db.btnPlayStopPreview.contentDescription = getString(
            if (isPreviewPlaying) R.string.stop_preview else R.string.play_preview
        )
        db.labelVolumeDialog.text = getString(R.string.ringtone_volume, dialogTempVolume)
        db.btnResetSoundDialog.isVisible = dialogTempSoundUri.isNotBlank()

        val isPlaylistOrFolder = FileUtils.isPlaylistOrFolder(this, dialogTempSoundUri)
        db.cbShuffleAfterSnooze.isVisible = isPlaylistOrFolder
    }

    private fun startPreview(uri: String, volume: Int) {
        if (previewMediaPlayer != null && uri == currentPreviewUri && previewUris.isNotEmpty()) {
            updatePreviewVolume(volume)
            previewMediaPlayer?.start()
            isPreviewPlaying = true
            updateAudioDialogUi()
            return
        }

        if (previewUris.isEmpty() || uri != currentPreviewUri) {
            releasePreview()
            currentPreviewUri = uri
            isPreviewLoading = true
            updateAudioDialogUi()

            try {
                val resolvedUris = if (uri.isNotBlank()) {
                    val u = uri.toUri()
                    if (uri.startsWith("content://") && uri.contains("/tree/")) {
                        DocumentFile.fromTreeUri(this, u)?.listFiles()
                            ?.filter {
                                it.exists() && it.isFile && it.type?.startsWith("audio/") == true && it.name?.startsWith(
                                    "."
                                ) == false
                            }
                            ?.sortedBy { it.name?.lowercase() }
                            ?.map { it.uri } ?: emptyList()
                    } else {
                        val mimeType = contentResolver.getType(u)
                        if (mimeType != null && (mimeType.contains("mpegurl") || mimeType.contains("scpls"))) {
                            val items = mutableListOf<Uri>()
                            contentResolver.openInputStream(u)?.use { inputStream ->
                                inputStream.bufferedReader().useLines { lines ->
                                    lines.forEach { line ->
                                        if (line.isNotBlank() && !line.startsWith("#")) {
                                            try {
                                                items.add(line.trim().toUri())
                                            } catch (e: Exception) {
                                                AppLogger.w(TAG, "Failed to parse URI from playlist line: $line", e)
                                            }
                                        }
                                    }
                                }
                            }
                            items
                        } else {
                            listOf(u)
                        }
                    }
                } else {
                    listOf(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
                }

                if (resolvedUris.isEmpty()) {
                    isPreviewLoading = false
                    isPreviewPlaying = false
                    updateAudioDialogUi()
                    return
                }

                previewUris = resolvedUris
                previewCurrentIndex = 0
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to resolve preview URIs", e)
                isPreviewLoading = false
                isPreviewPlaying = false
                currentPreviewUri = null
                updateAudioDialogUi()
                return
            }
        }

        playPreviewAtCurrentIndex(volume)
    }

    private fun playPreviewAtCurrentIndex(volume: Int) {
        if (previewUris.isEmpty() || previewCurrentIndex >= previewUris.size) {
            isPreviewPlaying = false
            updateAudioDialogUi()
            return
        }

        val targetUri = previewUris[previewCurrentIndex]

        previewMediaPlayer?.release()
        val mp = MediaPlayer()
        try {
            if (URLUtil.isHttpUrl(targetUri.toString()) || URLUtil.isHttpsUrl(targetUri.toString())) {
                mp.setDataSource(targetUri.toString())
            } else {
                mp.setDataSource(this@EditAlarmActivity, targetUri)
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to set data source for preview: $targetUri", e)
            mp.release()
            isPreviewLoading = false
            isPreviewPlaying = false
            updateAudioDialogUi()
            return
        }

        previewMediaPlayer = mp.apply {
            val vol = volume / 100f
            setVolume(vol, vol)
            isLooping = false
            setOnPreparedListener {
                start()
                isPreviewLoading = false
                isPreviewPlaying = true
                updateAudioDialogUi()
            }
            setOnCompletionListener {
                previewCurrentIndex++
                if (previewCurrentIndex < previewUris.size) {
                    playPreviewAtCurrentIndex(volume)
                } else {
                    isPreviewPlaying = false
                    // Reset to beginning so next play starts from start
                    previewCurrentIndex = 0
                    updateAudioDialogUi()
                }
            }
            setOnErrorListener { _, _, _ ->
                isPreviewLoading = false
                isPreviewPlaying = false
                updateAudioDialogUi()
                false
            }
            prepareAsync()
        }
    }

    private fun pausePreview() {
        previewMediaPlayer?.pause()
    }

    private fun releasePreview() {
        try {
            previewMediaPlayer?.release()
        } catch (e: Exception) {
            AppLogger.w(TAG, "Error releasing media player", e)
        }
        previewMediaPlayer = null
        currentPreviewUri = null
        previewUris = emptyList()
        previewCurrentIndex = 0
    }

    private fun updatePreviewVolume(volume: Int) {
        val vol = volume / 100f
        previewMediaPlayer?.setVolume(vol, vol)
    }

    private fun cleanupDialog() {
        releasePreview()
        currentDialogBinding = null
        isPreviewPlaying = false
    }

    override fun onDestroy() {
        super.onDestroy()
        releasePreview()
    }

    /** Returns a human-readable display name for the given URI.
     *  For content URIs, queries the [OpenableColumns.DISPLAY_NAME] column.
     *  Falls back to the lastPathSegment or the full URI string. */
    private fun getDisplayNameForUri(uri: Uri): String {
        try {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0) {
                        val name = cursor.getString(nameIndex)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "Failed to query display name for $uri", e)
        }
        val displayName = uri.lastPathSegment ?: uri.toString()
        return if (displayName.contains(":")) displayName.substringAfterLast(":") else displayName
    }

    private fun isGestureSetForAction(action: String): Boolean {
        if (!settings.showGestures) return false
        if (binding.switchShakeGesture.isChecked && selectedShakeAction() == action) return true
        if (binding.switchFlipGesture.isChecked && selectedFlipAction() == action) return true
        return false
    }

    private fun isChallengeEnabledForAction(action: String): Boolean {
        if (!settings.showChallenges) return false
        return when (action) {
            GESTURE_ACTION_DISMISS -> binding.switchChallengeStop.isChecked
            GESTURE_ACTION_SNOOZE -> binding.switchChallengeSnooze.isChecked
            else -> false
        }
    }

    private fun showConflictDialog(titleRes: Int, messageRes: Int) {
        MaterialAlertDialogBuilder(this)
            .setTitle(titleRes)
            .setMessage(messageRes)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun saveAlarm(closeAfterSave: Boolean = false): Boolean {
        val name = binding.editAlarmName.text.toString().trim()
        if (name.isEmpty()) {
            val error = getString(R.string.error_name_required)
            binding.editAlarmName.error = error
            Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
            if (binding.viewAlarmName.isVisible) {
                binding.editAlarmNameIcon.performClick()
            }
            binding.editAlarmName.requestFocus()
            return false
        }

        if (alarmType == Alarm.TYPE_CUSTOM_SCHEDULE) {
            val text = binding.editCustomScheduleDays.text.toString()
            val days = text.toIntOrNull()
            if (days == null || days !in 1..28) {
                val error = if (text.isEmpty()) {
                    getString(R.string.error_custom_schedule_days_required)
                } else {
                    getString(R.string.error_custom_schedule_days_invalid)
                }
                binding.layoutCustomScheduleDays.error = error
                Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
                binding.editCustomScheduleDays.requestFocus()
                return false
            }
            selectedCustomScheduleDays = days
        }

        val useMaxRingDuration = binding.switchMaxRingDuration.isChecked
        val maxRingDurationMinutes =
            binding.editMaxRingDurationMinutes.text.toString().toIntOrNull()?.takeIf { it > 0 }
        if (useMaxRingDuration && maxRingDurationMinutes == null) {
            val error = getString(R.string.invalid_max_ring_duration)
            binding.layoutMaxRingDurationMinutes.error = error
            Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
            binding.editMaxRingDurationMinutes.requestFocus()
            return false
        }

        val fadeInSoundEnabled = binding.switchFadeInSound.isChecked
        val fadeInSoundSeconds = binding.editFadeInSoundSeconds.text.toString().toIntOrNull()
        if (fadeInSoundEnabled && (fadeInSoundSeconds == null || fadeInSoundSeconds <= 0)) {
            val error = getString(R.string.error_positive_number_required)
            binding.layoutFadeInSoundSeconds.error = error
            Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
            binding.editFadeInSoundSeconds.requestFocus()
            return false
        }

        val fadeInVibrateEnabled =
            settings.showVibration && binding.switchVibrateFadeIn.isChecked && binding.switchVibrate.isChecked
        val fadeInVibrateSeconds = binding.editFadeInVibrationSeconds.text.toString().toIntOrNull()
        if (fadeInVibrateEnabled && (fadeInVibrateSeconds == null || fadeInVibrateSeconds <= 0)) {
            val error = getString(R.string.error_positive_number_required)
            binding.layoutFadeInVibrationSeconds.error = error
            Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
            binding.editFadeInVibrationSeconds.requestFocus()
            return false
        }

        val snoozeEnabled = settings.showSnoozing && binding.switchSnoozeEnabled.isChecked
        val snoozeMinutes = binding.editSnoozeMinutes.text.toString().toIntOrNull()?.takeIf { it > 0 }
        if (snoozeEnabled && snoozeMinutes == null) {
            val error = getString(R.string.invalid_snooze_time)
            binding.layoutSnoozeMinutes.error = error
            Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
            binding.editSnoozeMinutes.requestFocus()
            return false
        }

        val preAlarmEnabled = binding.switchEnablePreAlarmNotification.isChecked
        val preAlarmMinutes = binding.editPreAlarmMinutes.text.toString().toIntOrNull()?.takeIf { it > 0 }
        if (preAlarmEnabled && preAlarmMinutes == null) {
            val error = getString(R.string.error_positive_number_required)
            binding.layoutPreAlarmMinutes.error = error
            Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
            binding.editPreAlarmMinutes.requestFocus()
            return false
        }

        val bitmask = currentDaysBitmask()


        val (holidayCountry, holidayRegion) = readHolidaySelection()
        val (schoolHolidayCountry, schoolHolidayRegion) = readSchoolHolidaySelection()

        val holidayEnabled = binding.switchHoliday.isChecked
        val schoolHolidayEnabled = binding.switchSchoolHoliday.isChecked

        if (holidayEnabled && holidayCountry.isBlank()) {
            Toast.makeText(this, R.string.holiday_region_missing, Toast.LENGTH_SHORT).show()
            return false
        }
        if (schoolHolidayEnabled && schoolHolidayCountry.isBlank()) {
            Toast.makeText(this, R.string.school_holiday_region_missing, Toast.LENGTH_SHORT).show()
            return false
        }
        val useBridgeDayCheck =
            (holidayEnabled || schoolHolidayEnabled) && binding.switchBridgeDayCheck.isChecked
        val playSound = binding.switchPlaySound.isChecked
        val volume = binding.seekBarVolume.progress.coerceIn(1, 100)
        val fadeInSeconds =
            (binding.editFadeInSoundSeconds.text.toString().toIntOrNull() ?: 0).encodeFadeInSeconds(
                binding.switchFadeInSound.isChecked
            )
        val fadeInVibrationSeconds =
            (binding.editFadeInVibrationSeconds.text.toString().toIntOrNull()
                ?: 0).encodeFadeInSeconds(
                settings.showVibration && binding.switchVibrateFadeIn.isChecked && binding.switchVibrate.isChecked
            )
        val vibrate = settings.showVibration && binding.switchVibrate.isChecked
        val limitSnoozeCount = binding.switchLimitSnoozeCount.isChecked
        val maxSnoozeCount = binding.editMaxSnoozeCount.text.toString().toIntOrNull()
            ?.coerceAtLeast(1) ?: DEFAULT_MAX_SNOOZE_COUNT
        val shakeCount = binding.editShakeCount.text.toString().toIntOrNull()?.coerceAtLeast(1)
            ?: DEFAULT_SHAKE_COUNT
        val shakeAction = selectedShakeAction()
        val flipAction = selectedFlipAction()
        val challengeSnoozeNth =
            binding.editChallengeSnoozeNth.text.toString().toIntOrNull()?.coerceAtLeast(1)
                ?: DEFAULT_CHALLENGE_SNOOZE_NTH

        if (alarmType == Alarm.TYPE_RECURRING && bitmask == 0) {
            Toast.makeText(this, R.string.select_at_least_one_day, Toast.LENGTH_SHORT).show()
            return false
        }

        if (alarmType == Alarm.TYPE_CUSTOM_SCHEDULE && bitmask == 0) {
            Toast.makeText(this, R.string.select_at_least_one_day, Toast.LENGTH_SHORT).show()
            return false
        }

        lifecycleScope.launch {
            val selectedChallengesStop = mutableListOf<String>()
            if (binding.chipChallengeStopMath.isChecked) selectedChallengesStop.add("math")
            if (binding.chipChallengeStopMemory.isChecked) selectedChallengesStop.add("memory")
            if (binding.chipChallengeStopTyping.isChecked) selectedChallengesStop.add("typing")

            val selectedChallengesSnooze = mutableListOf<String>()
            if (binding.chipChallengeSnoozeMath.isChecked) selectedChallengesSnooze.add("math")
            if (binding.chipChallengeSnoozeMemory.isChecked) selectedChallengesSnooze.add("memory")
            if (binding.chipChallengeSnoozeTyping.isChecked) selectedChallengesSnooze.add("typing")

            val alarm = (existingAlarm ?: Alarm()).copy(
                type = alarmType,
                name = name,
                hour = selectedHour,
                minute = selectedMinute,
                oneTimeDate = selectedOneTimeDate,
                customScheduleDays = selectedCustomScheduleDays,
                customScheduleStartDate = selectedCustomScheduleStartDate,
                daysBitmask = bitmask,
                isEnabled = if (alarmType == Alarm.TYPE_ONETIME) !(existingAlarm ?: Alarm()).copy(
                    type = alarmType,
                    hour = selectedHour,
                    minute = selectedMinute,
                    oneTimeDate = selectedOneTimeDate
                ).isInPast() else true,
                soundUri = if (playSound) selectedSoundUri else "",
                playSound = playSound,
                sameTimeEveryDay = sameTimeEveryDay,
                daysHours = daysHours.joinToString(separator = ","),
                daysMinutes = daysMinutes.joinToString(separator = ","),
                holidayCountry = holidayCountry.encodeHiddenOptionValue(holidayEnabled),
                holidayRegion = holidayRegion,
                schoolHolidayCountry = schoolHolidayCountry.encodeHiddenOptionValue(
                    schoolHolidayEnabled
                ),
                schoolHolidayRegion = schoolHolidayRegion,
                useBridgeDayCheck = useBridgeDayCheck,
                bridgeDayReminderHour = selectedBridgeDayReminderHour,
                bridgeDayReminderMinute = selectedBridgeDayReminderMinute,
                snoozeMinutes = snoozeMinutes ?: 10,
                limitSnoozeCount = limitSnoozeCount,
                maxSnoozeCount = maxSnoozeCount,
                volume = volume,
                color = selectedAlarmColor,
                fadeInSeconds = fadeInSeconds,
                vibrate = vibrate,
                fadeInVibrationSeconds = fadeInVibrationSeconds,
                shuffleAudioAfterSnooze = selectedShuffleAfterSnooze,
                snoozeEnabled = snoozeEnabled,
                shakeAction = shakeAction,
                flipAction = flipAction,
                shakeCount = shakeCount,
                useMaxRingDuration = useMaxRingDuration,
                maxRingDurationMinutes = maxRingDurationMinutes
                    ?: existingAlarm?.maxRingDurationMinutes ?: DEFAULT_MAX_RING_DURATION_MINUTES,
                enablePreAlarmNotification = binding.switchEnablePreAlarmNotification.isChecked,
                preAlarmMinutes = preAlarmMinutes ?: DEFAULT_PRE_ALARM_MINUTES,
                stopButtonSize = binding.spinnerStopButtonSize.selectedItemPosition,
                snoozeButtonSize = binding.spinnerSnoozeButtonSize.selectedItemPosition,
                stopButtonAtTop = binding.spinnerStopButtonPosition.selectedItemPosition == 0,
                stopButtonColor = selectedStopButtonColor,
                snoozeButtonColor = selectedSnoozeButtonColor,
                challengeStop = binding.switchChallengeStop.isChecked,
                challengeSnooze = binding.switchChallengeSnooze.isChecked,
                challengeSnoozeNth = challengeSnoozeNth,
                selectedChallengesStop = selectedChallengesStop.joinToString(","),
                selectedChallengesSnooze = selectedChallengesSnooze.joinToString(","),
                webhooksOnStart = selectedWebhooksStart.joinToString(","),
                webhooksOnStop = selectedWebhooksStop.joinToString(","),
                webhooksOnSnooze = selectedWebhooksSnooze.joinToString(",")
            )

            if (!alarm.playSound && !alarm.vibrate) {
                withContext(Dispatchers.Main) {
                    MaterialAlertDialogBuilder(this@EditAlarmActivity)
                        .setTitle(R.string.silent_alarm_warning_title)
                        .setMessage(R.string.silent_alarm_warning_message)
                        .setPositiveButton(R.string.save_alarm) { _, _ ->
                            performSave(alarm, closeAfterSave)
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            } else {
                performSave(alarm, closeAfterSave)
            }
        }
        return true
    }

    private fun performSave(alarm: Alarm, closeAfterSave: Boolean, force: Boolean = false) {
        viewModel.validateAndSave(alarm, force) { result ->
            when (result) {
                is EditAlarmViewModel.SaveResult.Success -> {
                    val savedAlarm = result.alarm
                    val scheduled = result.scheduled

                    if (savedAlarm.isEnabled) {
                        if (scheduled) {
                            lifecycleScope.launch {
                                AlarmUtils.showNextEventToast(this@EditAlarmActivity, savedAlarm, scheduler)
                            }
                        } else {
                            Toast.makeText(
                                this@EditAlarmActivity,
                                R.string.exact_alarm_permission_warning_title,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }

                    if (closeAfterSave) finish()
                    else {
                        existingAlarm = savedAlarm
                        selectedSoundUri = savedAlarm.soundUri
                        isNewAlarm = false
                        invalidateOptionsMenu()
                        initialFormState = buildCurrentFormState()
                        initialSoundAccessible = FileUtils.isUriAccessible(this, selectedSoundUri)
                        updateSelectedSoundDisplay()
                        updateSaveFabVisibility()
                    }
                }

                is EditAlarmViewModel.SaveResult.Conflict -> {
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.override_conflict_title)
                        .setMessage(R.string.override_conflict_message)
                        .setPositiveButton(R.string.apply_changes) { _, _ ->
                            lifecycleScope.launch {
                                viewModel.deleteEventsForAlarm(alarm.id)
                                performSave(alarm, closeAfterSave, force = true)
                            }
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }

                is EditAlarmViewModel.SaveResult.PastAlarm -> {
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.one_time_alarm_in_past_confirm_title)
                        .setMessage(R.string.one_time_alarm_in_past_confirm_message)
                        .setPositiveButton(R.string.apply_changes) { _, _ ->
                            performSave(alarm, closeAfterSave, force = true)
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }

                is EditAlarmViewModel.SaveResult.Error -> {
                    Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun updateBridgeDayCheckAvailability() {
        val available = binding.switchHoliday.isChecked || binding.switchSchoolHoliday.isChecked
        binding.switchBridgeDayCheck.isVisible = available
        if (!available) {
            binding.switchBridgeDayCheck.isChecked = false
        }
        updateBridgeDayReminderVisibility()
    }

    private fun updateBridgeDayReminderVisibility() {
        val visible =
            binding.switchBridgeDayCheck.isVisible && binding.switchBridgeDayCheck.isChecked
        binding.labelBridgeDayReminderTime.visibility = if (visible) View.VISIBLE else View.GONE
        binding.textBridgeDayReminderTime.visibility = if (visible) View.VISIBLE else View.GONE
        if (visible) {
            updateBridgeDayReminderTimeDisplay()
        }
    }

    private fun actionToSpinnerIndex(action: String, maxIndex: Int): Int = when (action) {
        GESTURE_ACTION_SNOOZE -> if (maxIndex >= 1) 1 else 0
        else -> 0
    }

    private fun spinnerIndexToAction(index: Int): String = when (index) {
        0 -> GESTURE_ACTION_DISMISS
        1 -> GESTURE_ACTION_SNOOZE
        else -> GESTURE_ACTION_DISMISS
    }

    private fun selectedShakeAction(): String =
        if (settings.showGestures && binding.switchShakeGesture.isChecked) {
            spinnerIndexToAction(binding.spinnerShakeAction.selectedItemPosition)
        } else {
            GESTURE_ACTION_NONE
        }

    private fun selectedFlipAction(): String =
        if (settings.showGestures && binding.switchFlipGesture.isChecked) {
            spinnerIndexToAction(binding.spinnerFlipAction.selectedItemPosition)
        } else {
            GESTURE_ACTION_NONE
        }

    private fun updateGestureOptionsVisibility(
        isShakeGestureEnabled: Boolean = binding.switchShakeGesture.isChecked,
        isFlipGestureEnabled: Boolean = binding.switchFlipGesture.isChecked
    ) {
        binding.layoutShakeGestureOptions.visibility =
            if (isShakeGestureEnabled) View.VISIBLE else View.GONE
        binding.layoutFlipGestureOptions.visibility =
            if (isFlipGestureEnabled) View.VISIBLE else View.GONE
    }

    private fun currentDaysBitmask(): Int {
        var bitmask = 0
        if (alarmType == Alarm.TYPE_CUSTOM_SCHEDULE) {
            val layout = binding.layoutRecurringOptions
            var dayIdx = 0
            for (r in 1 until layout.childCount) {
                val row = layout.getChildAt(r) as? ViewGroup ?: continue
                for (i in 0 until row.childCount) {
                    val view = row.getChildAt(i)
                    if (view is Checkable) {
                        if (view.isChecked) {
                            bitmask = bitmask or (1 shl dayIdx)
                        }
                        dayIdx++
                    }
                }
            }
        } else {
            val views = dayViews
            for (i in 0..6) {
                if ((views[i] as Checkable).isChecked) bitmask = bitmask or (1 shl i)
            }
        }
        return bitmask
    }

    private fun updateFadeInVisibility() {
        val enabled = binding.switchFadeInSound.isChecked
        binding.layoutFadeInSoundSeconds.visibility = if (enabled) View.VISIBLE else View.GONE
        if (enabled && (binding.editFadeInSoundSeconds.text.isNullOrBlank() || binding.editFadeInSoundSeconds.text.toString() == "0")) {
            binding.editFadeInSoundSeconds.setText(DEFAULT_FADE_IN_SECONDS.toString())
        }
    }

    private fun updateFadeInVibrationVisibility() {
        val enabled = binding.switchVibrate.isChecked && binding.switchVibrateFadeIn.isChecked
        binding.layoutFadeInVibrationSeconds.visibility = if (enabled) View.VISIBLE else View.GONE
        if (enabled && (binding.editFadeInVibrationSeconds.text.isNullOrBlank() || binding.editFadeInVibrationSeconds.text.toString() == "0")) {
            binding.editFadeInVibrationSeconds.setText(DEFAULT_FADE_IN_SECONDS.toString())
        }
    }

    private fun updateVibrateOptionsVisibility() {
        val enabled = binding.switchVibrate.isChecked
        binding.switchVibrateFadeIn.visibility = if (enabled) View.VISIBLE else View.GONE
        updateFadeInVibrationVisibility()
    }

    private fun updateSoundSettingsVisibility() {
        binding.layoutSoundSettings.visibility =
            if (binding.switchPlaySound.isChecked) View.VISIBLE else View.GONE
    }

    private fun updateMaxRingDurationVisibility() {
        val enabled = binding.switchMaxRingDuration.isChecked
        val visibility = if (enabled) View.VISIBLE else View.GONE
        binding.layoutMaxRingDurationMinutes.visibility = visibility
        if (enabled && binding.editMaxRingDurationMinutes.text.isNullOrBlank()) {
            binding.editMaxRingDurationMinutes.setText(DEFAULT_MAX_RING_DURATION_MINUTES.toString())
        }
    }

    private fun updatePreAlarmVisibility() {
        val enabled = binding.switchEnablePreAlarmNotification.isChecked
        binding.layoutPreAlarmMinutes.visibility = if (enabled) View.VISIBLE else View.GONE
        if (enabled && binding.editPreAlarmMinutes.text.isNullOrBlank()) {
            binding.editPreAlarmMinutes.setText(DEFAULT_PRE_ALARM_MINUTES.toString())
        }
    }

    private fun updateSnoozeInputVisibility() {
        val snoozeEnabled = settings.showSnoozing && binding.switchSnoozeEnabled.isChecked
        binding.layoutSnoozeMinutes.visibility = if (snoozeEnabled) View.VISIBLE else View.GONE
        if (snoozeEnabled && binding.editSnoozeMinutes.text.isNullOrBlank()) {
            binding.editSnoozeMinutes.setText(DEFAULT_SNOOZE_MINUTES.toString())
        }

        binding.switchLimitSnoozeCount.visibility = if (snoozeEnabled) View.VISIBLE else View.GONE
        val limitSnooze = snoozeEnabled && binding.switchLimitSnoozeCount.isChecked
        binding.layoutMaxSnoozeCount.visibility = if (limitSnooze) View.VISIBLE else View.GONE
        if (limitSnooze && binding.editMaxSnoozeCount.text.isNullOrBlank()) {
            binding.editMaxSnoozeCount.setText(DEFAULT_MAX_SNOOZE_COUNT.toString())
        }
        updateButtonSettingsVisibility()
    }

    private fun updateButtonSettingsVisibility() {
        val snoozeEnabled = settings.showSnoozing && binding.switchSnoozeEnabled.isChecked
        binding.layoutSnoozeButtonSize.isVisible = snoozeEnabled
        binding.layoutButtonSettings.isVisible = settings.showButtonSettings
    }

    private fun updateChallengeVisibility() {
        val challengesEnabled = settings.showChallenges
        binding.layoutChallengesSettings.isVisible = challengesEnabled
        if (challengesEnabled) {
            val stopChallenge = binding.switchChallengeStop.isChecked
            binding.layoutChallengeStopOptions.visibility =
                if (stopChallenge) View.VISIBLE else View.GONE

            val snoozeAllowed = settings.showSnoozing && binding.switchSnoozeEnabled.isChecked
            binding.switchChallengeSnooze.isVisible = snoozeAllowed
            val snoozeChallenge = snoozeAllowed && binding.switchChallengeSnooze.isChecked
            binding.layoutChallengeSnoozeOptions.visibility =
                if (snoozeChallenge) View.VISIBLE else View.GONE
            if (snoozeChallenge && binding.editChallengeSnoozeNth.text.isNullOrBlank()) {
                binding.editChallengeSnoozeNth.setText(DEFAULT_CHALLENGE_SNOOZE_NTH.toString())
            }
        }
    }

    private var originalSpinnerBackground: Drawable? = null

    private fun updateSpinnerReadOnlyState(spinner: Spinner, isReadOnly: Boolean) {
        if (originalSpinnerBackground == null) {
            originalSpinnerBackground = spinner.background
        }
        if (isReadOnly) {
            spinner.setOnTouchListener { v, _ ->
                v.performClick()
                true
            }
            spinner.background = null
        } else {
            spinner.setOnTouchListener(null)
            spinner.background = originalSpinnerBackground
        }
    }

    private fun updateGestureSpinners() {
        val snoozeAllowed = settings.showSnoozing && binding.switchSnoozeEnabled.isChecked
        val actions = mutableListOf(getString(R.string.gesture_action_dismiss))
        if (snoozeAllowed) {
            actions.add(getString(R.string.gesture_action_snooze))
        }

        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, actions).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

        val currentShakePos = binding.spinnerShakeAction.selectedItemPosition
        val currentFlipPos = binding.spinnerFlipAction.selectedItemPosition

        // Prevent crash if new adapter is smaller and current selection is out of bounds
        if (currentShakePos >= actions.size) binding.spinnerShakeAction.setSelection(0)
        if (currentFlipPos >= actions.size) binding.spinnerFlipAction.setSelection(0)

        binding.spinnerShakeAction.adapter = adapter
        binding.spinnerFlipAction.adapter = adapter

        // Restore positions if still valid
        if (currentShakePos >= 0 && currentShakePos < actions.size) {
            binding.spinnerShakeAction.setSelection(currentShakePos)
        } else {
            binding.spinnerShakeAction.setSelection(0)
        }
        if (currentFlipPos >= 0 && currentFlipPos < actions.size) {
            binding.spinnerFlipAction.setSelection(currentFlipPos)
        } else {
            binding.spinnerFlipAction.setSelection(0)
        }

        // Make read-only if only one item by blocking touches instead of disabling,
        // which keeps the text color black.
        val isReadOnly = actions.size <= 1
        binding.spinnerShakeAction.isEnabled = true
        binding.spinnerFlipAction.isEnabled = true
        updateSpinnerReadOnlyState(binding.spinnerShakeAction, isReadOnly)
        updateSpinnerReadOnlyState(binding.spinnerFlipAction, isReadOnly)
    }

    private fun setupHolidayControls() {
        binding.switchHoliday.setOnCheckedChangeListener { _, isChecked ->
            updateBridgeDayCheckAvailability()
            updateHolidayOptionsVisibility(isChecked)
            if (!isChecked) {
                updateHolidaySpinner(showPrompt = true)
            }
            updateSaveFabVisibility()
        }

        binding.spinnerHolidayLocation.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long
                ) {
                    if (position > 0 && (parent?.adapter?.count ?: 0) > configuredLocations.size) {
                        val selected = configuredLocations[position - 1]
                        updateHolidaySpinner(showPrompt = false)
                        applySelectedLocation(
                            selected.countryCode,
                            selected.regionCode,
                            binding.spinnerHolidayLocation,
                            configuredLocations
                        )
                    }
                    updateSaveFabVisibility()
                }

                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }

        binding.switchSchoolHoliday.setOnCheckedChangeListener { _, isChecked ->
            updateBridgeDayCheckAvailability()
            updateSchoolHolidayOptionsVisibility(isChecked)
            if (!isChecked) {
                updateSchoolHolidaySpinner(showPrompt = true)
            }
            updateSaveFabVisibility()
        }

        binding.spinnerSchoolHolidayLocation.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long
                ) {
                    if (position > 0 && (parent?.adapter?.count
                            ?: 0) > schoolHolidayLocations.size
                    ) {
                        val selected = schoolHolidayLocations[position - 1]
                        updateSchoolHolidaySpinner(showPrompt = false)
                        applySelectedLocation(
                            selected.countryCode,
                            selected.regionCode,
                            binding.spinnerSchoolHolidayLocation,
                            schoolHolidayLocations
                        )
                    }
                    updateSaveFabVisibility()
                }

                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }

        lifecycleScope.launch {
            binding.progressHolidays.isVisible = true
            db.alarmDao().getAllConfiguredLocations().collect { locations ->
                configuredLocations = locations
                val schoolLocations = mutableListOf<ConfiguredLocation>()
                for (loc in locations) {
                    if (holidayRepository.hasSchoolHolidays(loc.countryCode)) {
                        schoolLocations.add(loc)
                    }
                }
                schoolHolidayLocations = schoolLocations

                updateHolidaySettingsVisibility()
                updateHolidaySpinners()

                // If we are populating for an existing alarm, we might need to set the selection
                existingAlarm?.let { alarm ->
                    if (alarm.holidayCountry.isHiddenOptionEnabled()) {
                        val hCountry = alarm.holidayCountry.decodeHiddenOptionValue()
                        if (hCountry.isNotBlank()) {
                            updateHolidaySpinner(showPrompt = false)
                            applySelectedLocation(
                                hCountry,
                                alarm.holidayRegion,
                                binding.spinnerHolidayLocation,
                                configuredLocations
                            )
                        }
                    }

                    if (alarm.schoolHolidayCountry.isHiddenOptionEnabled()) {
                        val sCountry = alarm.schoolHolidayCountry.decodeHiddenOptionValue()
                        if (sCountry.isNotBlank()) {
                            updateSchoolHolidaySpinner(showPrompt = false)
                            applySelectedLocation(
                                sCountry,
                                alarm.schoolHolidayRegion,
                                binding.spinnerSchoolHolidayLocation,
                                schoolHolidayLocations
                            )
                        }
                    }
                }

                locationsLoaded = true
                binding.progressHolidays.isVisible = false
                trySetInitialFormState()
            }
        }
    }

    private fun trySetInitialFormState() {
        if (initialFormState == null && (isNewAlarm || existingAlarm != null) && locationsLoaded && webhooksLoaded) {
            initialFormState = buildCurrentFormState()
            initialSoundAccessible = FileUtils.isUriAccessible(this, selectedSoundUri)
            updateSaveFabVisibility()
        }
    }

    private fun updateHolidaySettingsVisibility() {
        val isRecurring =
            alarmType == Alarm.TYPE_RECURRING || alarmType == Alarm.TYPE_CUSTOM_SCHEDULE
        binding.layoutHolidaySettings.isVisible = isRecurring && configuredLocations.isNotEmpty()
        binding.switchSchoolHoliday.isVisible = isRecurring && schoolHolidayLocations.isNotEmpty()
        if (!isRecurring || schoolHolidayLocations.isEmpty()) {
            binding.switchSchoolHoliday.isChecked = false
            binding.layoutSchoolHolidayOptions.isVisible = false
        }
        if (!isRecurring) {
            binding.switchHoliday.isChecked = false
            binding.layoutHolidayOptions.isVisible = false
            binding.switchBridgeDayCheck.isChecked = false
            binding.switchBridgeDayCheck.isVisible = false
            updateBridgeDayReminderVisibility()
        }
    }

    private fun updateHolidaySpinners() {
        updateHolidaySpinner(showPrompt = true)
        updateSchoolHolidaySpinner(showPrompt = true)
    }

    private fun updateHolidaySpinner(showPrompt: Boolean) {
        val size = configuredLocations.size
        val effectiveShowPrompt = showPrompt && size > 1
        val selectText = getText(R.string.select_location)
        val locationNames =
            if (effectiveShowPrompt) listOf(selectText) + configuredLocations.map { it.getLocalizedDisplayName() }
            else configuredLocations.map { it.getLocalizedDisplayName() }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, locationNames)
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        binding.spinnerHolidayLocation.adapter = adapter
        updateSpinnerReadOnlyState(binding.spinnerHolidayLocation, size == 1)
    }

    private fun updateSchoolHolidaySpinner(showPrompt: Boolean) {
        val size = schoolHolidayLocations.size
        val effectiveShowPrompt = showPrompt && size > 1
        val selectText = getText(R.string.select_location)
        val schoolLocationNames =
            if (effectiveShowPrompt) listOf(selectText) + schoolHolidayLocations.map { it.getLocalizedDisplayName() }
            else schoolHolidayLocations.map { it.getLocalizedDisplayName() }
        val schoolAdapter =
            ArrayAdapter(this, android.R.layout.simple_spinner_item, schoolLocationNames)
                .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        binding.spinnerSchoolHolidayLocation.adapter = schoolAdapter
        updateSpinnerReadOnlyState(binding.spinnerSchoolHolidayLocation, size == 1)
    }

    private fun applySelectedLocation(
        countryCode: String,
        regionCode: String,
        spinner: Spinner,
        locations: List<ConfiguredLocation>
    ) {
        val index = locations.indexOfFirst { it.matches(countryCode, regionCode) }
        val hasPrompt = spinner.adapter != null && spinner.adapter.count > locations.size
        if (index >= 0) {
            spinner.setSelection(if (hasPrompt) index + 1 else index)
        } else {
            spinner.setSelection(0)
        }
    }

    private fun updateHolidayOptionsVisibility(enabled: Boolean) {
        binding.layoutHolidayOptions.visibility = if (enabled) View.VISIBLE else View.GONE
    }

    private fun updateSchoolHolidayOptionsVisibility(enabled: Boolean) {
        binding.layoutSchoolHolidayOptions.visibility = if (enabled) View.VISIBLE else View.GONE
    }

    private fun readHolidaySelection(): Pair<String, String> {
        val pos = binding.spinnerHolidayLocation.selectedItemPosition
        val hasPrompt =
            binding.spinnerHolidayLocation.adapter != null && binding.spinnerHolidayLocation.adapter.count > configuredLocations.size
        return if (hasPrompt) {
            if (pos <= 0) Pair("", "") else {
                val location = configuredLocations.getOrNull(pos - 1)
                Pair(location?.countryCode ?: "", location?.regionCode ?: "")
            }
        } else {
            val location = configuredLocations.getOrNull(pos)
            Pair(location?.countryCode ?: "", location?.regionCode ?: "")
        }
    }

    private fun readSchoolHolidaySelection(): Pair<String, String> {
        val pos = binding.spinnerSchoolHolidayLocation.selectedItemPosition
        val hasPrompt =
            binding.spinnerSchoolHolidayLocation.adapter != null && binding.spinnerSchoolHolidayLocation.adapter.count > schoolHolidayLocations.size
        return if (hasPrompt) {
            if (pos <= 0) Pair("", "") else {
                val location = schoolHolidayLocations.getOrNull(pos - 1)
                Pair(location?.countryCode ?: "", location?.regionCode ?: "")
            }
        } else {
            val location = schoolHolidayLocations.getOrNull(pos)
            Pair(location?.countryCode ?: "", location?.regionCode ?: "")
        }
    }

    private fun setupWebhookControls() {
        binding.btnSelectWebhooksStart.setOnClickListener { showWebhookSelectionDialog(1) }
        binding.btnSelectWebhooksStop.setOnClickListener { showWebhookSelectionDialog(2) }
        binding.btnSelectWebhooksSnooze.setOnClickListener { showWebhookSelectionDialog(3) }

        lifecycleScope.launch {
            db.webhookDao().getAllWebhooks().collect { webhooks ->
                allWebhooks = webhooks
                updateWebhookSettingsVisibility()

                if (!webhooksLoaded) {
                    selectedWebhooksStart =
                        existingAlarm?.webhooksOnStart?.split(",")?.filter { it.isNotBlank() }
                            ?.toMutableSet() ?: mutableSetOf()
                    selectedWebhooksStop =
                        existingAlarm?.webhooksOnStop?.split(",")?.filter { it.isNotBlank() }
                            ?.toMutableSet() ?: mutableSetOf()
                    selectedWebhooksSnooze =
                        existingAlarm?.webhooksOnSnooze?.split(",")?.filter { it.isNotBlank() }
                            ?.toMutableSet() ?: mutableSetOf()
                    updateWebhookChips()
                }

                webhooksLoaded = true
                trySetInitialFormState()
            }
        }
    }

    private fun updateWebhookSettingsVisibility() {
        val hasWebhooks = allWebhooks.isNotEmpty()
        binding.layoutWebhookSettings.isVisible = hasWebhooks
        if (hasWebhooks) {
            updateWebhookSnoozeVisibility()
        }
    }

    private fun updateWebhookSnoozeVisibility() {
        val snoozeAllowed = settings.showSnoozing && binding.switchSnoozeEnabled.isChecked
        binding.layoutWebhookSnooze.isVisible = snoozeAllowed
    }

    private fun updateWebhookChips() {
        binding.chipGroupWebhooksStart.removeAllViews()
        selectedWebhooksStart.forEach { id ->
            val webhook = allWebhooks.find { it.id.toString() == id }
            if (webhook != null) {
                val chip = Chip(this).apply {
                    text = webhook.name
                    isCloseIconVisible = true
                    setOnCloseIconClickListener {
                        selectedWebhooksStart.remove(id)
                        updateWebhookChips()
                        updateSaveFabVisibility()
                    }
                }
                binding.chipGroupWebhooksStart.addView(chip)
            }
        }

        binding.chipGroupWebhooksStop.removeAllViews()
        selectedWebhooksStop.forEach { id ->
            val webhook = allWebhooks.find { it.id.toString() == id }
            if (webhook != null) {
                val chip = Chip(this).apply {
                    text = webhook.name
                    isCloseIconVisible = true
                    setOnCloseIconClickListener {
                        selectedWebhooksStop.remove(id)
                        updateWebhookChips()
                        updateSaveFabVisibility()
                    }
                }
                binding.chipGroupWebhooksStop.addView(chip)
            }
        }

        binding.chipGroupWebhooksSnooze.removeAllViews()
        selectedWebhooksSnooze.forEach { id ->
            val webhook = allWebhooks.find { it.id.toString() == id }
            if (webhook != null) {
                val chip = Chip(this).apply {
                    text = webhook.name
                    isCloseIconVisible = true
                    setOnCloseIconClickListener {
                        selectedWebhooksSnooze.remove(id)
                        updateWebhookChips()
                        updateSaveFabVisibility()
                    }
                }
                binding.chipGroupWebhooksSnooze.addView(chip)
            }
        }
    }

    private fun showWebhookSelectionDialog(type: Int) {
        val selectedSet = when (type) {
            1 -> selectedWebhooksStart
            2 -> selectedWebhooksStop
            else -> selectedWebhooksSnooze
        }
        val webhookNames = allWebhooks.map { it.name }.toTypedArray()
        val checkedItems =
            allWebhooks.map { selectedSet.contains(it.id.toString()) }.toBooleanArray()

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.select_webhooks)
            .setMultiChoiceItems(webhookNames, checkedItems) { _, which, isChecked ->
                checkedItems[which] = isChecked
            }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                selectedSet.clear()
                checkedItems.forEachIndexed { index, isChecked ->
                    if (isChecked) {
                        selectedSet.add(allWebhooks[index].id.toString())
                    }
                }
                updateWebhookChips()
                updateSaveFabVisibility()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun handleNavigateBack() {
        if (hasUnsavedChanges()) {
            val dialog = MaterialAlertDialogBuilder(this)
                .setTitle(R.string.unsaved_changes_title)
                .setMessage(R.string.unsaved_changes_message)
                .setPositiveButton(R.string.apply_changes, null)
                .setNegativeButton(R.string.discard_changes) { _, _ -> finish() }
                .setNeutralButton(android.R.string.cancel, null)
                .show()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    if (saveAlarm(closeAfterSave = true)) {
                        dialog.dismiss()
                    }
                }
        } else {
            finish()
        }
    }

    private fun hasUnsavedChanges(): Boolean {
        val initial = initialFormState ?: return false
        val current = buildCurrentFormState()
        if (initial != current) return true

        // Check if sound accessibility has improved (permission granted)
        if (!initialSoundAccessible && FileUtils.isUriAccessible(this, selectedSoundUri)) {
            return true
        }

        return false
    }

    private fun setupSaveFabStateTracking() {
        val allDayViews = listOf(
            binding.cbMonday, binding.cbTuesday, binding.cbWednesday,
            binding.cbThursday, binding.cbFriday, binding.cbSaturday, binding.cbSunday,
            binding.btnMonday, binding.btnTuesday, binding.btnWednesday,
            binding.btnThursday, binding.btnFriday, binding.btnSaturday, binding.btnSunday
        )
        allDayViews.forEachIndexed { index, view ->
            val dayIndex = index % 7
            view.setOnClickListener {
                val isChecked = (view as Checkable).isChecked
                // Sync the other view for the same day
                if (index < 7) {
                    (allDayViews[dayIndex + 7] as Checkable).isChecked = isChecked
                } else {
                    (allDayViews[dayIndex] as Checkable).isChecked = isChecked
                }
                updateSaveFabVisibility()
            }
            view.setOnLongClickListener {
                if (!sameTimeEveryDay) {
                    showTimePickerForDay(dayIndex)
                }
                updateSaveFabVisibility()
                true
            }
        }
        binding.viewAlarmName.addTextChangedListener { updateSaveFabVisibility() }
        binding.editSnoozeMinutes.addTextChangedListener { updateSaveFabVisibility() }
        binding.editMaxSnoozeCount.addTextChangedListener { updateSaveFabVisibility() }
        binding.editFadeInSoundSeconds.addTextChangedListener { updateSaveFabVisibility() }
        binding.editFadeInVibrationSeconds.addTextChangedListener { updateSaveFabVisibility() }
        binding.editMaxRingDurationMinutes.addTextChangedListener { updateSaveFabVisibility() }
        binding.editPreAlarmMinutes.addTextChangedListener { updateSaveFabVisibility() }
        binding.editChallengeSnoozeNth.addTextChangedListener { updateSaveFabVisibility() }
        binding.editShakeCount.addTextChangedListener { updateSaveFabVisibility() }
    }

    private fun updateSaveFabVisibility() {
        if (initialFormState == null) {
            binding.fabSave.visibility = View.GONE
            updateBottomContentPadding()
            return
        }
        val shouldShow = if (isNewAlarm) true else hasUnsavedChanges()
        binding.fabSave.visibility = if (shouldShow) View.VISIBLE else View.GONE
        updateBottomContentPadding()
    }

    private fun updateBottomContentPadding() {
        val density = resources.displayMetrics.density
        val margin16 = (16 * density).toInt()

        val bottomPaddingPx = if (binding.fabSave.isVisible) {
            val fabHeight = maxOf(binding.fabSave.height, binding.fabSave.measuredHeight)
            if (fabHeight == 0) {
                binding.fabSave.post { updateBottomContentPadding() }
                // Use a default FAB height (56dp) if not yet measured
                margin16 + (56 * density).toInt() + currentBottomInset
            } else {
                val fabLayoutParams = binding.fabSave.layoutParams as? ViewGroup.MarginLayoutParams
                val fabBottomMargin = fabLayoutParams?.bottomMargin ?: 0
                margin16 + fabHeight + fabBottomMargin
            }
        } else {
            margin16 + currentBottomInset
        }

        binding.editAlarmContent.updatePadding(
            left = margin16 + currentLeftInset,
            right = margin16 + currentRightInset,
            bottom = bottomPaddingPx
        )
    }

    private fun buildCurrentFormState(): AlarmFormState {
        val shakeAction = selectedShakeAction()
        val flipAction = selectedFlipAction()
        val snoozeMinutes = binding.editSnoozeMinutes.text.toString().toIntOrNull()
        val holidayEnabled = binding.switchHoliday.isChecked
        val schoolHolidayEnabled = binding.switchSchoolHoliday.isChecked
        val (holidayCountry, holidayRegion) = readHolidaySelection()
        val (schoolHolidayCountry, schoolHolidayRegion) = readSchoolHolidaySelection()
        val selectedChallengesStopList = mutableListOf<String>()
        if (binding.chipChallengeStopMath.isChecked) selectedChallengesStopList.add("math")
        if (binding.chipChallengeStopMemory.isChecked) selectedChallengesStopList.add("memory")
        if (binding.chipChallengeStopTyping.isChecked) selectedChallengesStopList.add("typing")

        val selectedChallengesSnoozeList = mutableListOf<String>()
        if (binding.chipChallengeSnoozeMath.isChecked) selectedChallengesSnoozeList.add("math")
        if (binding.chipChallengeSnoozeMemory.isChecked) selectedChallengesSnoozeList.add("memory")
        if (binding.chipChallengeSnoozeTyping.isChecked) selectedChallengesSnoozeList.add("typing")

        return AlarmFormState(
            name = binding.editAlarmName.text.toString().trim(),
            type = alarmType,
            hour = selectedHour,
            minute = selectedMinute,
            oneTimeDate = selectedOneTimeDate,
            customScheduleDays = if (alarmType == Alarm.TYPE_CUSTOM_SCHEDULE) {
                binding.editCustomScheduleDays.text.toString().toIntOrNull() ?: -1
            } else {
                selectedCustomScheduleDays
            },
            customScheduleStartDate = selectedCustomScheduleStartDate,
            daysBitmask = currentDaysBitmask(),
            holidayCountry = holidayCountry.encodeHiddenOptionValue(holidayEnabled),
            holidayRegion = holidayRegion,
            schoolHolidayCountry = schoolHolidayCountry.encodeHiddenOptionValue(schoolHolidayEnabled),
            schoolHolidayRegion = schoolHolidayRegion,
            useBridgeDayCheck = binding.switchBridgeDayCheck.isChecked && binding.switchBridgeDayCheck.isVisible,
            bridgeDayReminderHour = selectedBridgeDayReminderHour,
            bridgeDayReminderMinute = selectedBridgeDayReminderMinute,
            soundUri = selectedSoundUri,
            playSound = binding.switchPlaySound.isChecked,
            volume = binding.seekBarVolume.progress.coerceIn(1, 100),
            fadeInEnabled = binding.switchFadeInSound.isChecked,
            fadeInSeconds = (binding.editFadeInSoundSeconds.text.toString().toIntOrNull() ?: 0)
                .encodeFadeInSeconds(binding.switchFadeInSound.isChecked),
            fadeInVibrationEnabled = settings.showVibration && binding.switchVibrateFadeIn.isChecked,
            fadeInVibrationSeconds = (binding.editFadeInVibrationSeconds.text.toString()
                .toIntOrNull() ?: 0)
                .encodeFadeInSeconds(settings.showVibration && binding.switchVibrateFadeIn.isChecked),
            useMaxRingDuration = binding.switchMaxRingDuration.isChecked,
            maxRingDurationMinutes = binding.editMaxRingDurationMinutes.text.toString()
                .toIntOrNull()
                ?: existingAlarm?.maxRingDurationMinutes
                ?: DEFAULT_MAX_RING_DURATION_MINUTES,
            vibrate = settings.showVibration && binding.switchVibrate.isChecked,
            snoozeEnabled = settings.showSnoozing && binding.switchSnoozeEnabled.isChecked,
            limitSnoozeCount = binding.switchLimitSnoozeCount.isChecked,
            maxSnoozeCount = binding.editMaxSnoozeCount.text.toString().toIntOrNull()
                ?: DEFAULT_MAX_SNOOZE_COUNT,
            shakeCount = binding.editShakeCount.text.toString().toIntOrNull()
                ?: DEFAULT_SHAKE_COUNT,
            shakeAction = shakeAction,
            flipAction = flipAction,
            snoozeMinutes = snoozeMinutes,
            shuffleAudioAfterSnooze = selectedShuffleAfterSnooze,
            enablePreAlarmNotification = binding.switchEnablePreAlarmNotification.isChecked,
            preAlarmMinutes = binding.editPreAlarmMinutes.text.toString().toIntOrNull()
                ?: DEFAULT_PRE_ALARM_MINUTES,
            sameTimeEveryDay = sameTimeEveryDay,
            daysHours = daysHours.joinToString(separator = ","),
            daysMinutes = daysMinutes.joinToString(separator = ","),
            stopButtonSize = binding.spinnerStopButtonSize.selectedItemPosition,
            snoozeButtonSize = binding.spinnerSnoozeButtonSize.selectedItemPosition,
            stopButtonAtTop = binding.spinnerStopButtonPosition.selectedItemPosition == 0,
            stopButtonColor = selectedStopButtonColor,
            snoozeButtonColor = selectedSnoozeButtonColor,
            color = selectedAlarmColor,
            challengeStop = binding.switchChallengeStop.isChecked,
            challengeSnooze = binding.switchChallengeSnooze.isChecked,
            challengeSnoozeNth = binding.editChallengeSnoozeNth.text.toString().toIntOrNull()
                ?: DEFAULT_CHALLENGE_SNOOZE_NTH,
            selectedChallengesStop = selectedChallengesStopList.joinToString(","),
            selectedChallengesSnooze = selectedChallengesSnoozeList.joinToString(","),
            webhooksOnStart = selectedWebhooksStart.joinToString(","),
            webhooksOnStop = selectedWebhooksStop.joinToString(","),
            webhooksOnSnooze = selectedWebhooksSnooze.joinToString(",")
        )
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_edit_alarm, menu)
        val isRecurring = alarmType == Alarm.TYPE_RECURRING || alarmType == Alarm.TYPE_CUSTOM_SCHEDULE
        menu.findItem(R.id.action_add_pause)?.isVisible = !isNewAlarm && isRecurring
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                handleNavigateBack()
                true
            }

            R.id.action_add_pause -> {
                existingAlarm?.let { alarm ->
                    startActivity(
                        Intent(this, PausesActivity::class.java)
                            .putExtra(PausesActivity.EXTRA_PRESELECT_ALARM_ID, alarm.id)
                    )
                }
                true
            }

            R.id.action_delete_alarm -> {
                if (isNewAlarm) {
                    finish()
                } else {
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.delete_alarm_confirm_title)
                        .setMessage(R.string.delete_alarm_confirm_message)
                        .setPositiveButton(R.string.delete) { _, _ -> deleteAlarmAndFinish() }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
                true
            }

            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun deleteAlarmAndFinish() {
        val alarm = existingAlarm ?: return
        lifecycleScope.launch {
            AlarmScheduler(this@EditAlarmActivity).cancel(alarm)
            db.alarmDao().deleteAlarm(alarm)
            BridgeDayCheckReceiver.scheduleNextCheck(this@EditAlarmActivity)
            finish()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        handleNavigateBack()
        return true
    }

    private data class AlarmFormState(
        val name: String,
        val type: Int,
        val hour: Int,
        val minute: Int,
        val oneTimeDate: LocalDate?,
        val customScheduleDays: Int,
        val customScheduleStartDate: LocalDate,
        val daysBitmask: Int,
        val holidayCountry: String,
        val holidayRegion: String,
        val schoolHolidayCountry: String,
        val schoolHolidayRegion: String,
        val useBridgeDayCheck: Boolean,
        val bridgeDayReminderHour: Int,
        val bridgeDayReminderMinute: Int,
        val soundUri: String,
        val playSound: Boolean,
        val volume: Int,
        val fadeInEnabled: Boolean,
        val fadeInSeconds: Int,
        val fadeInVibrationEnabled: Boolean,
        val fadeInVibrationSeconds: Int,
        val useMaxRingDuration: Boolean,
        val maxRingDurationMinutes: Int,
        val vibrate: Boolean,
        val snoozeEnabled: Boolean,
        val limitSnoozeCount: Boolean,
        val maxSnoozeCount: Int,
        val shakeCount: Int,
        val shakeAction: String,
        val flipAction: String,
        val snoozeMinutes: Int?,
        val shuffleAudioAfterSnooze: Boolean,
        val enablePreAlarmNotification: Boolean,
        val preAlarmMinutes: Int,
        val sameTimeEveryDay: Boolean,
        val daysHours: String,
        val daysMinutes: String,
        val stopButtonSize: Int,
        val snoozeButtonSize: Int,
        val stopButtonAtTop: Boolean,
        val stopButtonColor: Int,
        val snoozeButtonColor: Int,
        val color: Int,
        val challengeStop: Boolean,
        val challengeSnooze: Boolean,
        val challengeSnoozeNth: Int,
        val selectedChallengesStop: String,
        val selectedChallengesSnooze: String,
        val webhooksOnStart: String,
        val webhooksOnStop: String,
        val webhooksOnSnooze: String
    )

    private fun updateTimePickerVisibility() {
        val isRecurring =
            alarmType == Alarm.TYPE_RECURRING || alarmType == Alarm.TYPE_CUSTOM_SCHEDULE
        binding.switchSameTimeEveryDay.isVisible = isRecurring
        val showGlobalTime = !isRecurring || sameTimeEveryDay
        binding.labelAlarmTime.isVisible = showGlobalTime
        binding.textAlarmTime.isVisible = showGlobalTime
    }

    private fun updateDayChips() {
        val days = resources.getStringArray(R.array.week_days_short)
        val timeFormat = DateFormat.getTimeFormat(this)
        val calendar = Calendar.getInstance()

        if (alarmType == Alarm.TYPE_CUSTOM_SCHEDULE) {
            val layout = binding.layoutRecurringOptions
            var dayIdx = 0
            for (r in 1 until layout.childCount) {
                val row = layout.getChildAt(r) as? ViewGroup ?: continue
                for (i in 0 until row.childCount) {
                    val view = row.getChildAt(i) as? TextView ?: continue
                    if (view is Checkable) {
                        if (sameTimeEveryDay) {
                            view.text = getString(R.string.day_n, dayIdx + 1)
                        } else {
                            calendar.set(Calendar.HOUR_OF_DAY, daysHours[dayIdx])
                            calendar.set(Calendar.MINUTE, daysMinutes[dayIdx])
                            val timeStr = timeFormat.format(calendar.time)
                            view.text = getString(
                                R.string.day_with_time,
                                getString(R.string.day_n, dayIdx + 1),
                                timeStr
                            )
                        }
                        dayIdx++
                    }
                }
            }
        } else {
            val views = dayViews
            for (i in 0..6) {
                val view = views[i] as TextView
                if (sameTimeEveryDay) {
                    view.text = days[i]
                } else {
                    calendar.set(Calendar.HOUR_OF_DAY, daysHours[i])
                    calendar.set(Calendar.MINUTE, daysMinutes[i])
                    val timeStr = timeFormat.format(calendar.time)
                    view.text = getString(R.string.day_with_time, days[i], timeStr)
                }
            }
        }
    }

    private fun showTimePickerForDay(dayIndex: Int) {
        val is24Hour = DateFormat.is24HourFormat(this)
        val title = if (alarmType == Alarm.TYPE_CUSTOM_SCHEDULE) {
            getString(R.string.day_n, dayIndex + 1)
        } else {
            resources.getStringArray(R.array.week_days_short)[dayIndex]
        }
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(if (is24Hour) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H)
            .setHour(daysHours[dayIndex])
            .setMinute(daysMinutes[dayIndex])
            .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
            .setTitleText(title)
            .build()

        picker.addOnPositiveButtonClickListener {
            daysHours[dayIndex] = picker.hour
            daysMinutes[dayIndex] = picker.minute
            updateDayChips()
            updateSaveFabVisibility()
        }

        picker.show(supportFragmentManager, "time_picker_day_$dayIndex")
    }

    private fun showPastelColorPicker() {
        val dialogBinding =
            app.youralarm.databinding.DialogPastelColorPickerBinding.inflate(layoutInflater)
        val adapter = PastelColorAdapter(selectedAlarmColor) { color ->
            selectedAlarmColor = color
            updateColorPreviews()
            updateSaveFabVisibility()
        }
        dialogBinding.recyclerViewColors.layoutManager = GridLayoutManager(this, 5)
        dialogBinding.recyclerViewColors.adapter = adapter

        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.alarm_color_picker_label)
            .setView(dialogBinding.root)
            .setNegativeButton(android.R.string.cancel, null)

        if (selectedAlarmColor != 0) {
            builder.setNeutralButton(R.string.remove_color) { _, _ ->
                selectedAlarmColor = 0
                updateColorPreviews()
                updateSaveFabVisibility()
            }
        }

        val dialog = builder.show()

        adapter.onColorSelectedListener = {
            dialog.dismiss()
        }
    }

    private inner class PastelColorAdapter(
        private var selectedColor: Int,
        private val onColorSelected: (Int) -> Unit
    ) : RecyclerView.Adapter<PastelColorAdapter.ViewHolder>() {

        var onColorSelectedListener: (() -> Unit)? = null

        private val items = pastelColors

        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val binding = app.youralarm.databinding.ItemPastelColorBinding.bind(view)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = layoutInflater.inflate(R.layout.item_pastel_color, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val color = items[position]
            holder.binding.viewColor.setBackgroundResource(R.drawable.color_preview_bg)
            (holder.binding.viewColor.background?.mutate() as? GradientDrawable)?.setColor(
                color
            )
            holder.binding.imgNone.visibility = View.GONE

            holder.binding.imgSelected.visibility =
                if (selectedColor == color) View.VISIBLE else View.GONE

            holder.binding.viewColor.setOnClickListener {
                selectedColor = color
                onColorSelected(color)
                onColorSelectedListener?.invoke()
            }
        }

        override fun getItemCount(): Int = items.size
    }
}
