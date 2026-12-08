package app.youralarm

import android.content.Intent
import android.graphics.Color
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import app.youralarm.data.Alarm
import app.youralarm.data.AlarmWithPauses
import app.youralarm.data.getHourForDay
import app.youralarm.data.getMinuteForDay
import app.youralarm.data.isInPast
import app.youralarm.data.mergeRanges
import app.youralarm.databinding.ItemAlarmBinding
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Calendar

class AlarmAdapter(
    private val onToggle: (Alarm, Boolean) -> Unit,
    private val onEdit: (Alarm) -> Unit,
    private val onDelete: (Alarm) -> Unit
) : ListAdapter<AlarmAdapter.AlarmItem, AlarmAdapter.ViewHolder>(DIFF_CALLBACK) {

    data class AlarmItem(
        val alarmWithPauses: AlarmWithPauses,
        val isSoundAccessible: Boolean
    )

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<AlarmItem>() {
            override fun areItemsTheSame(oldItem: AlarmItem, newItem: AlarmItem) =
                oldItem.alarmWithPauses.alarm.id == newItem.alarmWithPauses.alarm.id

            override fun areContentsTheSame(oldItem: AlarmItem, newItem: AlarmItem) =
                oldItem == newItem
        }
    }

    public override fun getItem(position: Int): AlarmItem = super.getItem(position)

    inner class ViewHolder(private val binding: ItemAlarmBinding) :
        RecyclerView.ViewHolder(binding.root) {

        private val defaultTimeColors = binding.textAlarmTime.textColors
        private val defaultNameColors = binding.textAlarmName.textColors
        private val defaultDaysColors = binding.textAlarmDays.textColors
        private val defaultPauseColors = binding.textPauseInfo.textColors

        fun bind(item: AlarmItem) {
            val alarm = item.alarmWithPauses.alarm
            val timeFormat = DateFormat.getTimeFormat(itemView.context)

            val timeText = if (alarm.type == Alarm.TYPE_RECURRING && !alarm.sameTimeEveryDay) {
                val enabledDays = (0..6).filter { (alarm.daysBitmask and (1 shl it)) != 0 }
                val times = enabledDays.map { dayIndex ->
                    val h = alarm.getHourForDay(dayIndex)
                    val m = alarm.getMinuteForDay(dayIndex)
                    h * 60 + m
                }.distinct().sorted()

                if (times.size > 1) {
                    val firstTime = Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY, times.first() / 60)
                        set(Calendar.MINUTE, times.first() % 60)
                    }
                    val lastTime = Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY, times.last() / 60)
                        set(Calendar.MINUTE, times.last() % 60)
                    }
                    "${timeFormat.format(firstTime.time)} - ${timeFormat.format(lastTime.time)}"
                } else if (times.size == 1) {
                    val cal = Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY, times.first() / 60)
                        set(Calendar.MINUTE, times.first() % 60)
                    }
                    timeFormat.format(cal.time)
                } else {
                    val cal = Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY, alarm.hour)
                        set(Calendar.MINUTE, alarm.minute)
                    }
                    timeFormat.format(cal.time)
                }
            } else {
                val calendar = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, alarm.hour)
                    set(Calendar.MINUTE, alarm.minute)
                }
                timeFormat.format(calendar.time)
            }

            binding.textAlarmName.text = alarm.name.ifBlank { timeText }
            binding.textAlarmTime.text = timeText

            val summaryText = when (alarm.type) {
                Alarm.TYPE_ONETIME -> {
                    alarm.oneTimeDate?.let { date ->
                        val cal = Calendar.getInstance().apply {
                            set(date.year, date.monthValue - 1, date.dayOfMonth)
                        }
                        DateFormat.getDateFormat(itemView.context).format(cal.time)
                    } ?: ""
                }

                Alarm.TYPE_CUSTOM_SCHEDULE -> {
                    val activeDays = (0 until alarm.customScheduleDays)
                        .filter { alarm.daysBitmask and (1 shl it) != 0 }
                        .map { it + 1 }

                    if (activeDays.isEmpty()) {
                        itemView.context.getString(R.string.no_days)
                    } else if (activeDays.size == alarm.customScheduleDays) {
                        itemView.context.getString(
                            R.string.every_day_custom_format,
                            alarm.customScheduleDays
                        )
                    } else {
                        val context = itemView.context
                        val ranges = mutableListOf<String>()
                        if (activeDays.isNotEmpty()) {
                            var start = activeDays[0]
                            var end = activeDays[0]
                            for (i in 1 until activeDays.size) {
                                if (activeDays[i] == end + 1) {
                                    end = activeDays[i]
                                } else {
                                    ranges.add(if (start == end) {
                                        context.getString(R.string.day_n, start)
                                    } else {
                                        context.getString(R.string.day_range, start, end)
                                    })
                                    start = activeDays[i]
                                    end = activeDays[i]
                                }
                            }
                            ranges.add(if (start == end) {
                                context.getString(R.string.day_n, start)
                            } else {
                                context.getString(R.string.day_range, start, end)
                            })
                        }

                        val daysStr = ranges.joinToString(", ")
                        itemView.context.getString(
                            R.string.custom_schedule_summary,
                            alarm.customScheduleDays,
                            daysStr
                        )
                    }
                }

                else -> { // TYPE_RECURRING
                    buildString {
                        val firstDayOfWeek = Calendar.getInstance().firstDayOfWeek
                        val firstDayIndex = (firstDayOfWeek + 5) % 7
                        val dayLabels =
                            itemView.context.resources.getStringArray(R.array.week_days_short)
                        for (i in 0..6) {
                            val index = (firstDayIndex + i) % 7
                            if (alarm.daysBitmask and (1 shl index) != 0) {
                                if (isNotEmpty()) append(" ")
                                append(dayLabels[index])
                            }
                        }
                    }.ifBlank { itemView.context.getString(R.string.no_days) }
                }
            }
            binding.textAlarmDays.text = summaryText

            binding.imgInaccessibleAudio.isVisible = !item.isSoundAccessible

            // Pause info is now handled by looking up pauses for the alarm.
            val pauses = item.alarmWithPauses.pauses
            val merged = pauses.mergeRanges()
            val today = LocalDate.now()
            val nextWeek = today.plusDays(7)
            val dtf = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)

            val activeRange = merged.find { !today.isBefore(it.first) && !today.isAfter(it.second) }
            val upcomingRange = merged.find { it.first.isAfter(today) && !it.first.isAfter(nextWeek) }

            if (activeRange != null) {
                binding.textPauseInfo.visibility = View.VISIBLE
                binding.textPauseInfo.text = itemView.context.getString(
                    R.string.paused_until,
                    activeRange.second.format(dtf)
                )
            } else if (upcomingRange != null) {
                binding.textPauseInfo.visibility = View.VISIBLE
                binding.textPauseInfo.text = itemView.context.getString(
                    R.string.paused_from_to,
                    upcomingRange.first.format(dtf),
                    upcomingRange.second.format(dtf)
                )
            } else {
                binding.textPauseInfo.visibility = View.GONE
            }

            binding.switchEnabled.setOnCheckedChangeListener(null)
            val isActuallyEnabled = alarm.isEnabled && !alarm.isInPast()
            binding.switchEnabled.isChecked = isActuallyEnabled
            binding.switchEnabled.contentDescription = if (isActuallyEnabled) {
                itemView.context.getString(R.string.alarm_enabled)
            } else {
                itemView.context.getString(R.string.alarm_disabled)
            }

            // Set combined accessibility description for the item
            val combinedDescription = buildString {
                append(timeText)
                if (alarm.name.isNotBlank()) {
                    append(", ")
                    append(alarm.name)
                }
                append(", ")
                append(summaryText)
                if (binding.textPauseInfo.isVisible) {
                    append(", ")
                    append(binding.textPauseInfo.text)
                }
            }
            binding.layoutAlarmItem.contentDescription = combinedDescription

            if (alarm.color != 0) {
                binding.root.setCardBackgroundColor(alarm.color)
                val primaryColor = Color.BLACK
                val secondaryColor = 0x8A000000.toInt()

                binding.textAlarmTime.setTextColor(primaryColor)
                binding.textAlarmName.setTextColor(primaryColor)
                binding.textAlarmDays.setTextColor(secondaryColor)
                binding.textPauseInfo.setTextColor(secondaryColor)
            } else {
                binding.root.setCardBackgroundColor(
                    ContextCompat.getColor(
                        itemView.context,
                        R.color.colorSurface
                    )
                )
                binding.textAlarmTime.setTextColor(defaultTimeColors)
                binding.textAlarmName.setTextColor(defaultNameColors)
                binding.textAlarmDays.setTextColor(defaultDaysColors)
                binding.textPauseInfo.setTextColor(defaultPauseColors)
            }

            binding.switchEnabled.setOnCheckedChangeListener { _, checked ->
                if (checked && alarm.isInPast()) {
                    binding.switchEnabled.isChecked = false
                    Toast.makeText(
                        itemView.context,
                        R.string.one_time_alarm_in_past_cannot_enable,
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    onToggle(alarm, checked)
                }
            }
            binding.layoutAlarmItem.setOnClickListener { onEdit(alarm) }
            binding.layoutAlarmItem.setOnLongClickListener { view ->
                val popup = PopupMenu(view.context, view)
                popup.menuInflater.inflate(R.menu.menu_alarm_context, popup.menu)

                popup.menu.findItem(R.id.action_add_pause_context).isVisible =
                    alarm.type == Alarm.TYPE_RECURRING || alarm.type == Alarm.TYPE_CUSTOM_SCHEDULE

                popup.setOnMenuItemClickListener { item ->
                    when (item.itemId) {
                        R.id.action_add_pause_context -> {
                            view.context.startActivity(
                                Intent(view.context, PausesActivity::class.java)
                                    .putExtra(PausesActivity.EXTRA_PRESELECT_ALARM_ID, alarm.id)
                            )
                            true
                        }

                        R.id.action_delete_alarm_context -> {
                            MaterialAlertDialogBuilder(view.context)
                                .setTitle(R.string.delete_alarm_confirm_title)
                                .setMessage(R.string.delete_alarm_confirm_message)
                                .setPositiveButton(R.string.delete) { _, _ -> onDelete(alarm) }
                                .setNegativeButton(android.R.string.cancel, null)
                                .show()
                            true
                        }

                        else -> false
                    }
                }
                popup.show()
                true
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemAlarmBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }
}
