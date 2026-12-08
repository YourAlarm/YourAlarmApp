package app.youralarm

import android.graphics.Color
import android.graphics.Paint
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import app.youralarm.data.getHourForDay
import app.youralarm.data.getMinuteForDay
import app.youralarm.databinding.ItemUpcomingEventBinding
import java.time.format.DateTimeFormatter
import java.util.Locale

class UpcomingEventAdapter(
    private val onDisableToggle: (UpcomingEvent) -> Unit,
    private val onTimeOverride: (UpcomingEvent) -> Unit
) : ListAdapter<UpcomingEvent, UpcomingEventAdapter.EventViewHolder>(DIFF_CALLBACK) {

    companion object {
        private const val DISABLED_TEXT_ALPHA = 0.45f

        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<UpcomingEvent>() {
            override fun areItemsTheSame(a: UpcomingEvent, b: UpcomingEvent): Boolean {
                return a.alarm.id == b.alarm.id && a.date == b.date
            }

            override fun areContentsTheSame(a: UpcomingEvent, b: UpcomingEvent): Boolean = a == b
        }
    }

    inner class EventViewHolder(private val binding: ItemUpcomingEventBinding) :
        RecyclerView.ViewHolder(binding.root) {

        private val defaultDateColors = binding.textEventDate.textColors
        private val defaultTimeColors = binding.textEventTime.textColors
        private val defaultNameColors = binding.textAlarmName.textColors
        private val defaultTimeOriginalColors = binding.textEventTimeOriginal.textColors

        fun bind(event: UpcomingEvent) {
            binding.textEventDate.text = event.date.format(createLocalizedDateFormatter())

            val calendar = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, event.displayHour)
                set(java.util.Calendar.MINUTE, event.displayMinute)
            }
            val timeFormat = DateFormat.getTimeFormat(itemView.context)
            binding.textEventTime.text = timeFormat.format(calendar.time)

            if (event.hasOverride) {
                binding.textEventTimeOriginal.visibility = View.VISIBLE
                val originalCalendar = java.util.Calendar.getInstance().apply {
                    val defaultHour = event.alarm.getHourForDay(event.date.dayOfWeek.value - 1)
                    val defaultMinute = event.alarm.getMinuteForDay(event.date.dayOfWeek.value - 1)
                    set(java.util.Calendar.HOUR_OF_DAY, defaultHour)
                    set(java.util.Calendar.MINUTE, defaultMinute)
                }
                binding.textEventTimeOriginal.text = timeFormat.format(originalCalendar.time)
                binding.textEventTimeOriginal.paintFlags =
                    binding.textEventTimeOriginal.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            } else {
                binding.textEventTimeOriginal.visibility = View.GONE
            }

            binding.textAlarmName.text = event.alarm.name.ifBlank {
                val alarmCalendar = java.util.Calendar.getInstance().apply {
                    val defaultHour = event.alarm.getHourForDay(event.date.dayOfWeek.value - 1)
                    val defaultMinute = event.alarm.getMinuteForDay(event.date.dayOfWeek.value - 1)
                    set(java.util.Calendar.HOUR_OF_DAY, defaultHour)
                    set(java.util.Calendar.MINUTE, defaultMinute)
                }
                timeFormat.format(alarmCalendar.time)
            }
            val indicatorParts = mutableListOf<String>()
            val holidayText = event.holidayName
            val pausedText =
                if (event.isPaused) itemView.context.getString(R.string.paused_event) else null

            if (event.isDisabled) {
                if (holidayText != null && pausedText != null) {
                    indicatorParts.add("${itemView.context.getString(R.string.disabled_event)} ($holidayText • $pausedText)")
                } else if (holidayText != null) {
                    indicatorParts.add("${itemView.context.getString(R.string.disabled_event)} ($holidayText)")
                } else if (pausedText != null) {
                    indicatorParts.add(pausedText)
                } else {
                    indicatorParts.add(itemView.context.getString(R.string.disabled_event))
                }
            } else {
                if (holidayText != null) indicatorParts.add(holidayText)
                if (pausedText != null) indicatorParts.add(pausedText)
            }

            if (event.hasOverride) {
                indicatorParts.add(itemView.context.getString(R.string.overridden))
            }

            if (indicatorParts.isNotEmpty()) {
                binding.textOverrideIndicator.text = indicatorParts.joinToString(" • ")
                binding.textOverrideIndicator.visibility = View.VISIBLE
            } else {
                binding.textOverrideIndicator.visibility = View.GONE
            }

            if (event.alarm.color != 0) {
                binding.root.setCardBackgroundColor(event.alarm.color)
                val primaryColor = Color.BLACK
                val secondaryColor = 0x8A000000.toInt()
                val accentColor = 0xFF6200EE.toInt() // Basic contrast for accent

                binding.textEventDate.setTextColor(primaryColor)
                binding.textEventTime.setTextColor(primaryColor)
                binding.textAlarmName.setTextColor(secondaryColor)
                binding.textEventTimeOriginal.setTextColor(secondaryColor)

                val indicatorColor = if (event.isDisabled) secondaryColor else accentColor
                binding.textOverrideIndicator.setTextColor(indicatorColor)
            } else {
                binding.root.setCardBackgroundColor(
                    ContextCompat.getColor(
                        itemView.context,
                        R.color.colorSurface
                    )
                )
                binding.textEventDate.setTextColor(defaultDateColors)
                binding.textEventTime.setTextColor(defaultTimeColors)
                binding.textAlarmName.setTextColor(defaultNameColors)
                binding.textEventTimeOriginal.setTextColor(defaultTimeOriginalColors)

                val indicatorColor = if (event.isDisabled) {
                    ContextCompat.getColor(itemView.context, android.R.color.darker_gray)
                } else {
                    ContextCompat.getColor(itemView.context, R.color.colorAccent)
                }
                binding.textOverrideIndicator.setTextColor(indicatorColor)
            }

            val alpha = if (event.isDisabled) DISABLED_TEXT_ALPHA else 1.0f
            binding.textEventDate.alpha = alpha
            binding.textEventTime.alpha = alpha
            binding.textAlarmName.alpha = alpha
            setStrikeThrough(binding.textEventTime, event.isDisabled)
            setStrikeThrough(binding.textAlarmName, event.isDisabled)

            binding.btnDisableToggle.text = if (event.isDisabled)
                itemView.context.getString(R.string.enable)
            else
                itemView.context.getString(R.string.disable)

            binding.btnDisableToggle.setOnClickListener { onDisableToggle(event) }
            binding.btnChangeTime.setOnClickListener { onTimeOverride(event) }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EventViewHolder {
        val binding = ItemUpcomingEventBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return EventViewHolder(binding)
    }

    override fun onBindViewHolder(holder: EventViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    private fun setStrikeThrough(textView: TextView, enabled: Boolean) {
        textView.paintFlags = if (enabled) {
            textView.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        } else {
            textView.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
        }
    }

    private fun createLocalizedDateFormatter(): DateTimeFormatter {
        val locale = Locale.getDefault()
        val localizedPattern = DateFormat.getBestDateTimePattern(locale, "EEEEMMMd")
        return DateTimeFormatter.ofPattern(localizedPattern, locale)
    }
}
