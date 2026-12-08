package app.youralarm

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import android.widget.ArrayAdapter
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.toColorInt
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.addTextChangedListener
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import app.youralarm.data.Alarm
import app.youralarm.data.AppDatabase
import app.youralarm.databinding.ActivityWidgetConfigureBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

class WidgetConfigureActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var binding: ActivityWidgetConfigureBinding
    private var alarms: List<Alarm> = emptyList()

    private var selectedBgColor = "#1A1A2E".toColorInt()
    private var selectedTextColor = Color.WHITE

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setResult(RESULT_CANCELED)

        binding = ActivityWidgetConfigureBinding.inflate(layoutInflater)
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

        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = getString(R.string.configure_widget)

        val intent = intent
        val extras = intent.extras
        if (extras != null) {
            appWidgetId = extras.getInt(
                AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
            )
        }

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        setupUi()
        loadExistingSettings()

        binding.btnAddWidget.setOnClickListener {
            onAddWidget()
        }
    }

    private fun setupUi() {
        // Color Previews
        updateColorPreviews()
        binding.previewBgColor.setOnClickListener { showColorPicker(true) }
        binding.previewTextColor.setOnClickListener { showColorPicker(false) }

        // SeekBars
        setupSeekBar(binding.seekBgOpacity, binding.labelBgOpacityValue, 66, isPercentage = true)
        setupSeekBar(binding.seekTextSize, binding.labelTextSizeValue, 11, offset = 5) // 11 + 5 = 16
        setupSeekBar(binding.seekTextOpacity, binding.labelTextOpacityValue, 100, isPercentage = true)

        // Visibility Threshold Toggle
        binding.checkUseVisibilityThreshold.setOnCheckedChangeListener { _, isChecked ->
            binding.editVisibilityHours.isEnabled = isChecked
            binding.labelVisibilityThreshold.isEnabled = isChecked
        }
    }

    private fun setupSeekBar(seekBar: SeekBar, valueLabel: TextView, initialProgress: Int, offset: Int = 0, isPercentage: Boolean = false) {
        seekBar.progress = initialProgress
        valueLabel.text = if (isPercentage) getString(R.string.percentage_format, initialProgress) else getString(R.string.number_format, initialProgress + offset)
        
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                valueLabel.text = if (isPercentage) getString(R.string.percentage_format, progress) else getString(R.string.number_format, progress + offset)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    private fun updateColorPreviews() {
        binding.previewBgColor.background.mutate().setTint(selectedBgColor)
        binding.previewTextColor.background.mutate().setTint(selectedTextColor)
    }

    private fun showColorPicker(isBackground: Boolean) {
        var currentColor = if (isBackground) selectedBgColor else selectedTextColor

        val dialogBinding = app.youralarm.databinding.DialogColorPickerBinding.inflate(layoutInflater)
        dialogBinding.textTitle.visibility = View.GONE
        dialogBinding.colorWheel.setColor(currentColor)
        dialogBinding.colorPreview.background.mutate().setTint(currentColor)
        dialogBinding.editHexColor.setText(String.format("#%06X", (0xFFFFFF and currentColor)))

        dialogBinding.colorWheel.onColorChanged = { color ->
            currentColor = color
            dialogBinding.colorPreview.background.mutate().setTint(color)
            dialogBinding.editHexColor.setText(String.format("#%06X", (0xFFFFFF and color)))
        }

        dialogBinding.editHexColor.addTextChangedListener {
            val text = it?.toString() ?: ""
            try {
                val color = text.toColorInt()
                currentColor = color
                dialogBinding.colorWheel.setColor(color)
                dialogBinding.colorPreview.background.mutate().setTint(color)
                dialogBinding.textError.visibility = View.GONE
            } catch (e: Exception) {
                AppLogger.d(TAG, "Invalid hex color entered for widget: $text (${e.message})")
                dialogBinding.textError.visibility = View.VISIBLE
            }
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(if (isBackground) R.string.background_color else R.string.text_color)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.ok) { _, _ ->
                if (isBackground) selectedBgColor = currentColor else selectedTextColor = currentColor
                updateColorPreviews()
            }
            .setNegativeButton(R.string.cancel, null)
            .setNeutralButton(R.string.reset_to_default) { _, _ ->
                if (isBackground) {
                    selectedBgColor = "#1A1A2E".toColorInt()
                } else {
                    selectedTextColor = Color.WHITE
                }
                updateColorPreviews()
            }
            .show()
    }



    private fun loadExistingSettings() {
        if (!WidgetPrefs.hasWidgetPrefs(this, appWidgetId)) {
            loadAlarms()
            return
        }

        selectedBgColor = WidgetPrefs.getBgColor(this, appWidgetId)
        selectedTextColor = WidgetPrefs.getTextColor(this, appWidgetId)
        updateColorPreviews()

        val bgOpacity = WidgetPrefs.getBgOpacity(this, appWidgetId)
        binding.seekBgOpacity.progress = (bgOpacity * 100) / 255
        binding.labelBgOpacityValue.text = getString(R.string.percentage_format, binding.seekBgOpacity.progress)

        val textSize = WidgetPrefs.getTextSize(this, appWidgetId)
        binding.seekTextSize.progress = textSize - 5
        binding.labelTextSizeValue.text = getString(R.string.number_format, textSize)

        val textOpacity = WidgetPrefs.getTextOpacity(this, appWidgetId)
        binding.seekTextOpacity.progress = (textOpacity * 100) / 255
        binding.labelTextOpacityValue.text = getString(R.string.percentage_format, binding.seekTextOpacity.progress)

        val useVisibilityThreshold = WidgetPrefs.getUseVisibilityThreshold(this, appWidgetId)
        binding.checkUseVisibilityThreshold.isChecked = useVisibilityThreshold
        binding.editVisibilityHours.isEnabled = useVisibilityThreshold
        binding.labelVisibilityThreshold.isEnabled = useVisibilityThreshold

        val visibilityHours = WidgetPrefs.getVisibilityHours(this, appWidgetId)
        binding.editVisibilityHours.setText(getString(R.string.number_format, visibilityHours))

        val showAlarmName = WidgetPrefs.getShowAlarmName(this, appWidgetId)
        binding.checkShowAlarmName.isChecked = showAlarmName

        binding.btnAddWidget.text = getString(R.string.save_widget_settings)

        loadAlarms(WidgetPrefs.getAlarmId(this, appWidgetId))
    }

    private fun loadAlarms(selectedAlarmId: Long = WidgetPrefs.ALARM_ID_NEXT_ANY) {
        lifecycleScope.launch {
            alarms = withContext(Dispatchers.IO) {
                AppDatabase.getInstance(this@WidgetConfigureActivity).alarmDao().getAllAlarmsList()
            }
            
            val timeFormat = DateFormat.getTimeFormat(this@WidgetConfigureActivity)
            val calendar = Calendar.getInstance()
            
            val alarmOptions = mutableListOf(
                getString(R.string.next_alarm_option),
                getString(R.string.next_repeating_alarm_option),
                getString(R.string.next_onetime_alarm_option)
            )
            alarmOptions.addAll(alarms.map {
                calendar.set(Calendar.HOUR_OF_DAY, it.hour)
                calendar.set(Calendar.MINUTE, it.minute)
                val timeString = timeFormat.format(calendar.time)
                val alarmName = it.name.ifBlank { getString(R.string.bridge_day_default_alarm_name) }
                "$alarmName ($timeString)"
            })

            val adapter = ArrayAdapter(this@WidgetConfigureActivity, android.R.layout.simple_spinner_item, alarmOptions)
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            binding.spinnerAlarm.adapter = adapter

            // Set selected alarm
            val selection = when (selectedAlarmId) {
                WidgetPrefs.ALARM_ID_NEXT_ANY -> 0
                WidgetPrefs.ALARM_ID_NEXT_RECURRING -> 1
                WidgetPrefs.ALARM_ID_NEXT_ONETIME -> 2
                else -> {
                    val index = alarms.indexOfFirst { it.id == selectedAlarmId }
                    if (index != -1) index + 3 else 0
                }
            }
            binding.spinnerAlarm.setSelection(selection)
        }
    }

    private fun onAddWidget() {
        val useVisibilityThreshold = binding.checkUseVisibilityThreshold.isChecked
        val visibilityHoursStr = binding.editVisibilityHours.text.toString().ifBlank { "24" }
        val visibilityHours = visibilityHoursStr.toIntOrNull() ?: 24
        
        // Transparency is stored as 0-255 internally, but displayed as 0-100%
        val bgOpacityPercent = binding.seekBgOpacity.progress
        val bgOpacity = (bgOpacityPercent * 255) / 100
        
        val textSize = binding.seekTextSize.progress + 5
        
        val textOpacityPercent = binding.seekTextOpacity.progress
        val textOpacity = (textOpacityPercent * 255) / 100

        val selectedAlarmIndex = binding.spinnerAlarm.selectedItemPosition
        val alarmId = when (selectedAlarmIndex) {
            0 -> WidgetPrefs.ALARM_ID_NEXT_ANY
            1 -> WidgetPrefs.ALARM_ID_NEXT_RECURRING
            2 -> WidgetPrefs.ALARM_ID_NEXT_ONETIME
            else -> alarms[selectedAlarmIndex - 3].id
        }
        
        val showAlarmName = binding.checkShowAlarmName.isChecked

        WidgetPrefs.saveWidgetPrefs(
            this, appWidgetId, selectedBgColor, bgOpacity, selectedTextColor, textSize, textOpacity, useVisibilityThreshold, visibilityHours, alarmId, showAlarmName
        )

        val appWidgetManager = AppWidgetManager.getInstance(this)
        val provider = appWidgetManager.getAppWidgetInfo(appWidgetId)?.provider
        when (provider?.className) {
            CountdownWidget::class.java.name -> CountdownWidget.updateAll(this)
            AlarmTimeWidget::class.java.name -> AlarmTimeWidget.updateAll(this)
            else -> {
                // Fallback: If provider is null or unexpected, refresh both types to ensure the new widget is updated.
                CountdownWidget.updateAll(this)
                AlarmTimeWidget.updateAll(this)
            }
        }

        val resultValue = Intent()
        resultValue.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        setResult(RESULT_OK, resultValue)
        finish()
    }

    companion object {
        private const val TAG = "WidgetConfigureActivity"
    }
}
