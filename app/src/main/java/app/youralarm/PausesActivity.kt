package app.youralarm

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.util.Pair
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import app.youralarm.data.*
import app.youralarm.databinding.ActivityPausesBinding
import app.youralarm.databinding.DialogAddPauseBinding
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.text.SimpleDateFormat
import java.util.*

class PausesActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PRESELECT_ALARM_ID = "preselect_alarm_id"
    }

    private lateinit var binding: ActivityPausesBinding
    private val db by lazy { AppDatabase.getInstance(this) }
    private val scheduler by lazy { AlarmScheduler(this) }
    private lateinit var pausesAdapter: PausesAdapter
    private var allRecurringAlarms: List<Alarm> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityPausesBinding.inflate(layoutInflater)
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
            insets
        }

        setupPausesList()
        binding.btnAddPause.setOnClickListener { showAddPauseDialog() }

        lifecycleScope.launch {
            allRecurringAlarms = db.alarmDao().getAllAlarmsList().filter { 
                it.type == Alarm.TYPE_RECURRING || it.type == Alarm.TYPE_CUSTOM_SCHEDULE 
            }
            
            val preselectId = intent.getLongExtra(EXTRA_PRESELECT_ALARM_ID, -1L)
            if (preselectId != -1L) {
                showAddPauseDialog(preselectId)
            }
        }
    }

    private fun setupPausesList() {
        pausesAdapter = PausesAdapter(
            onEdit = { showAddPauseDialog(it) },
            onDelete = { confirmDeletePause(it) }
        )
        binding.recyclerPauses.layoutManager = LinearLayoutManager(this)
        binding.recyclerPauses.adapter = pausesAdapter

        lifecycleScope.launch {
            db.pauseDao().getAllPausesWithAlarms().collect { pauses ->
                pausesAdapter.submitList(pauses)
                binding.textNoPauses.isVisible = pauses.isEmpty()
                updateBottomContentPadding()
            }
        }
    }

    private fun updateBottomContentPadding() {
        val defaultBottomPaddingPx = (16 * resources.displayMetrics.density).toInt()
        val fabHeight = maxOf(binding.btnAddPause.height, binding.btnAddPause.measuredHeight)

        val bottomPaddingPx = if (fabHeight == 0) {
            binding.btnAddPause.post { updateBottomContentPadding() }
            defaultBottomPaddingPx
        } else {
            val fabLayoutParams =
                binding.btnAddPause.layoutParams as? ViewGroup.MarginLayoutParams
            val fabBottomMargin = fabLayoutParams?.bottomMargin ?: 0
            defaultBottomPaddingPx + fabHeight + fabBottomMargin
        }

        binding.pausesScrollView.getChildAt(0).updatePadding(bottom = bottomPaddingPx)
    }

    private fun showAddPauseDialog(preselectOrEdit: Any? = null) {
        val dialogBinding = DialogAddPauseBinding.inflate(layoutInflater)
        val editPauseWithAlarms = preselectOrEdit as? PauseWithAlarms
        val preselectAlarmId = preselectOrEdit as? Long ?: -1L
        val isEdit = editPauseWithAlarms != null

        var selectedRange: Pair<Long, Long>? = if (isEdit) {
            val start = editPauseWithAlarms.pause.startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            val end = editPauseWithAlarms.pause.endDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            Pair(start, end)
        } else null

        val preselectedAlarmIds = if (isEdit) {
            editPauseWithAlarms.alarms.map { it.id }.toSet()
        } else if (preselectAlarmId != -1L) {
            setOf(preselectAlarmId)
        } else {
            emptySet()
        }

        val alarmSelectionAdapter = AlarmSelectionAdapter(allRecurringAlarms, preselectedAlarmIds)
        dialogBinding.recyclerAlarmsSelection.layoutManager = LinearLayoutManager(this)
        dialogBinding.recyclerAlarmsSelection.adapter = alarmSelectionAdapter

        val df = SimpleDateFormat.getDateInstance(SimpleDateFormat.SHORT)
        df.timeZone = TimeZone.getTimeZone("UTC")

        if (isEdit) {
            val range = selectedRange!!
            dialogBinding.textSelectedDates.text = getString(
                R.string.paused_from_to,
                df.format(Date(range.first)),
                df.format(Date(range.second))
            )
        }

        dialogBinding.btnPickDateRange.setOnClickListener {
            val builder = MaterialDatePicker.Builder.dateRangePicker()
            builder.setTheme(R.style.Theme_YourAlarm_DatePicker)
            builder.setTitleText(R.string.pause_dialog_title)
            if (isEdit) {
                builder.setSelection(selectedRange)
            }
            val picker = builder.build()
            picker.addOnPositiveButtonClickListener { selection ->
                selectedRange = selection
                dialogBinding.textSelectedDates.text = getString(
                    R.string.paused_from_to,
                    df.format(Date(selection.first)),
                    df.format(Date(selection.second))
                )
            }
            picker.show(supportFragmentManager, "PAUSE_PICKER")
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(if (isEdit) R.string.edit_alarm else R.string.add_pause)
            .setView(dialogBinding.root)
            .setCancelable(false)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val range = selectedRange
                val selectedAlarms = alarmSelectionAdapter.getSelectedAlarms()

                if (range == null) {
                    Toast.makeText(this, R.string.please_select_date_range, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (selectedAlarms.isEmpty()) {
                    Toast.makeText(this, R.string.please_select_alarms, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }

                lifecycleScope.launch {
                    val startLocalDate = Instant.ofEpochMilli(range.first).atZone(ZoneId.of("UTC")).toLocalDate()
                    val endLocalDate = Instant.ofEpochMilli(range.second).atZone(ZoneId.of("UTC")).toLocalDate()

                    val pauseId = if (isEdit) {
                        val updatedPause = editPauseWithAlarms.pause.copy(
                            startDate = startLocalDate,
                            endDate = endLocalDate
                        )
                        db.pauseDao().updatePause(updatedPause)
                        updatedPause.id
                    } else {
                        db.pauseDao().insertPause(Pause(startDate = startLocalDate, endDate = endLocalDate))
                    }

                    selectedAlarms.forEach { alarm ->
                        db.pauseDao().insertAlarmPauseCrossRef(AlarmPauseCrossRef(alarm.id, pauseId))
                    }
                    if (isEdit) {
                        // Remove only deselected refs; deleting all would trigger cleanup of the pause itself
                        db.pauseDao().deleteCrossRefsForPauseExcept(pauseId, selectedAlarms.map { it.id })
                    }

                    // Reschedule affected alarms
                    val alarmsToReschedule = if (isEdit) {
                        (selectedAlarms + editPauseWithAlarms.alarms).distinctBy { it.id }
                    } else {
                        selectedAlarms
                    }
                    var anyFailed = false
                    alarmsToReschedule.forEach {
                        if (!scheduler.scheduleNext(it) && it.isEnabled) {
                            anyFailed = true
                        }
                    }
                    if (anyFailed) {
                        Toast.makeText(
                            this@PausesActivity,
                            R.string.exact_alarm_permission_warning_title,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    BridgeDayCheckReceiver.scheduleNextCheck(this@PausesActivity)
                }
                dialog.dismiss()
            }
        }

        dialog.show()
    }

    private fun confirmDeletePause(pauseWithAlarms: PauseWithAlarms) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_pause_confirm_title)
            .setMessage(R.string.delete_pause_confirm_message)
            .setPositiveButton(R.string.delete) { _, _ ->
                lifecycleScope.launch {
                    db.pauseDao().deletePause(pauseWithAlarms.pause)
                    // Reschedule affected alarms
                    var anyFailed = false
                    pauseWithAlarms.alarms.forEach {
                        if (!scheduler.scheduleNext(it) && it.isEnabled) {
                            anyFailed = true
                        }
                    }
                    if (anyFailed) {
                        Toast.makeText(
                            this@PausesActivity,
                            R.string.exact_alarm_permission_warning_title,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    BridgeDayCheckReceiver.scheduleNextCheck(this@PausesActivity)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private class AlarmSelectionAdapter(
        private val alarms: List<Alarm>,
        preselectedIds: Set<Long>
    ) : RecyclerView.Adapter<AlarmSelectionAdapter.ViewHolder>() {

        private val selectedIds = preselectedIds.toMutableSet()

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_alarm_selection, parent, false) as CheckBox
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val alarm = alarms[position]
            holder.checkBox.text = alarm.name.ifBlank { holder.itemView.context.getString(R.string.default_alarm_name) }
            holder.checkBox.setOnCheckedChangeListener(null)
            holder.checkBox.isChecked = selectedIds.contains(alarm.id)
            holder.checkBox.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) selectedIds.add(alarm.id) else selectedIds.remove(alarm.id)
            }
        }

        override fun getItemCount(): Int = alarms.size

        fun getSelectedAlarms(): List<Alarm> = alarms.filter { selectedIds.contains(it.id) }

        class ViewHolder(val checkBox: CheckBox) : RecyclerView.ViewHolder(checkBox)
    }
}
