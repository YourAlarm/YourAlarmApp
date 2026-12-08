package app.youralarm

import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import app.youralarm.data.Alarm
import app.youralarm.data.AlarmEvent
import app.youralarm.data.AppDatabase
import app.youralarm.data.HolidayRepository
import app.youralarm.data.Pause
import app.youralarm.data.SettingsRepository
import app.youralarm.data.decodeHiddenOptionValue
import app.youralarm.data.enabledDaysOfWeek
import app.youralarm.data.getHourForDay
import app.youralarm.data.getMinuteForDay
import app.youralarm.data.isHiddenOptionEnabled
import app.youralarm.databinding.FragmentUpcomingEventsBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Calendar

/**
 * Fragment that displays a list of upcoming alarm occurrences.
 * Allows users to disable specific occurrences or override their time.
 * Calculates events based on recurring rules, holiday skipping, and pauses.
 */
class UpcomingEventsFragment : Fragment() {

    private var _binding: FragmentUpcomingEventsBinding? = null
    private val binding get() = _binding!!

    private lateinit var adapter: UpcomingEventAdapter
    private val db by lazy { AppDatabase.getInstance(requireContext()) }
    private val scheduler by lazy { AlarmScheduler(requireContext()) }
    private val holidayRepo by lazy { HolidayRepository(requireContext()) }
    private val settings by lazy { SettingsRepository(requireContext()) }

    companion object {
        private const val TAG = "UpcomingEventsFragment"
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentUpcomingEventsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = UpcomingEventAdapter(
            onDisableToggle = { event -> toggleDisable(event) },
            onTimeOverride = { event -> showTimeOverridePicker(event) }
        )

        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerView.adapter = adapter

        observeEvents()
        handleAutoOpenTimePicker()
    }

    private fun handleAutoOpenTimePicker() {
        val intent = activity?.intent ?: return
        val alarmId = intent.getLongExtra(PreAlarmReceiver.EXTRA_AUTO_OPEN_TIME_PICKER_ALARM_ID, -1L)
        val dateStr = intent.getStringExtra(PreAlarmReceiver.EXTRA_AUTO_OPEN_TIME_PICKER_DATE)
        if (alarmId != -1L && dateStr != null) {
            val date = try {
                LocalDate.parse(dateStr)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Could not parse date: $dateStr", e)
                null
            } ?: return
            lifecycleScope.launch {
                val alarm = db.alarmDao().getAlarmById(alarmId)
                if (alarm != null) {
                    val eventOverride = db.alarmDao().getEventOverride(alarmId, date)
                    val hasTimeOverride = eventOverride?.let { hasTimeOverride(alarm, it, date) } == true
                    val defaultHour = alarm.getHourForDay(date.dayOfWeek.value - 1)
                    val defaultMinute = alarm.getMinuteForDay(date.dayOfWeek.value - 1)
                    val hour = eventOverride?.overrideHour?.takeIf { hasTimeOverride } ?: defaultHour
                    val minute = eventOverride?.overrideMinute?.takeIf { hasTimeOverride } ?: defaultMinute
                    val event = UpcomingEvent(
                        alarm = alarm,
                        date = date,
                        displayHour = hour,
                        displayMinute = minute,
                        isDisabled = eventOverride?.isDisabled == true,
                        isPaused = false,
                        hasOverride = hasTimeOverride,
                        eventId = eventOverride?.id ?: 0L
                    )
                    showTimeOverridePicker(event)
                }
            }
            // Clear extras to avoid re-opening on orientation change or subsequent fragment creations
            intent.removeExtra(PreAlarmReceiver.EXTRA_AUTO_OPEN_TIME_PICKER_ALARM_ID)
            intent.removeExtra(PreAlarmReceiver.EXTRA_AUTO_OPEN_TIME_PICKER_DATE)
        }
    }

    private fun observeEvents() {
        lifecycleScope.launch {
            binding.progressBar.isVisible = true
            combine(
                db.alarmDao().getAllAlarms(),
                db.alarmDao().getAllEventsFlow(),
                db.pauseDao().getAllPausesWithAlarms(), // Re-run when any pause or association changes
                settings.updates
            ) { alarms, events, pausesWithAlarms, _ ->
                val type = settings.upcomingLimitType
                val value = settings.upcomingLimitValue
                val pausesByAlarm = mutableMapOf<Long, MutableList<Pause>>()
                pausesWithAlarms.forEach { pwa ->
                    pwa.alarms.forEach { alarm ->
                        pausesByAlarm.getOrPut(alarm.id) { mutableListOf() }.add(pwa.pause)
                    }
                }
                val upcomingEvents = buildUpcomingEvents(alarms.filter { it.isEnabled }, events, pausesByAlarm, type, value)
                type to (value to upcomingEvents)
            }
            .flowOn(Dispatchers.Default)
            .collect { (type, data) ->
                val (limitValue, items) = data
                adapter.submitList(items)
                binding.progressBar.isVisible = false

                binding.textStatus.text = when (type) {
                    SettingsRepository.UPCOMING_LIMIT_COUNT -> {
                        if (items.isEmpty()) {
                            getString(R.string.no_upcoming_events)
                        } else {
                            resources.getQuantityString(R.plurals.showing_next_n_events, items.size, items.size)
                        }
                    }
                    else -> { // UPCOMING_LIMIT_MONTHS
                        if (items.isEmpty()) {
                            if (limitValue == 1) {
                                getString(R.string.no_events_one_month)
                            } else {
                                resources.getQuantityString(R.plurals.no_events_n_months, limitValue, limitValue)
                            }
                        } else {
                            if (limitValue == 1) {
                                resources.getQuantityString(R.plurals.showing_n_events_next_month, items.size, items.size)
                            } else {
                                resources.getQuantityString(R.plurals.showing_n_events_next_m_months, items.size, items.size, limitValue)
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun buildUpcomingEvents(
        alarms: List<Alarm>,
        allOverrides: List<AlarmEvent>,
        pausesByAlarm: Map<Long, List<Pause>>,
        limitType: Int,
        limitValue: Int
    ): List<UpcomingEvent> {
        val result = mutableListOf<UpcomingEvent>()
        val today = LocalDate.now()
        val nowTime = LocalTime.now()

        val maxEndDateExclusive = if (limitType == SettingsRepository.UPCOMING_LIMIT_MONTHS) {
            today.plusMonths(limitValue.toLong())
        } else {
            today.plusYears(2)
        }

        val overridesMap = allOverrides.associateBy { it.alarmId to it.date }

        var currentDate = today
        while (currentDate.isBefore(maxEndDateExclusive)) {
            val dayEvents = mutableListOf<UpcomingEvent>()

            // Per-day holiday cache to avoid redundant lookups if multiple alarms share settings
            val holidayCache = mutableMapOf<String, String?>()
            val schoolHolidayCache = mutableMapOf<String, String?>()

            for (alarm in alarms) {
                val isFiring = if (alarm.type == Alarm.TYPE_ONETIME) {
                    alarm.oneTimeDate == currentDate
                } else {
                    val enabledDays = alarm.enabledDaysOfWeek()
                    val calDow = toCalendarDow(currentDate.dayOfWeek)
                    calDow in enabledDays
                }

                if (isFiring) {
                    val pauses = pausesByAlarm[alarm.id] ?: emptyList()
                    val event = getUpcomingEventForDate(
                        alarm, currentDate, today, nowTime, overridesMap, pauses, holidayCache, schoolHolidayCache
                    )
                    if (event != null) {
                        dayEvents.add(event)
                    }
                }
            }

            if (dayEvents.isNotEmpty()) {
                dayEvents.sortWith(compareBy({ it.displayHour }, { it.displayMinute }))
                result.addAll(dayEvents)
            }

            // In count-limit mode, we can stop as soon as we have enough events
            if (limitType == SettingsRepository.UPCOMING_LIMIT_COUNT && result.size >= limitValue) {
                return result.take(limitValue)
            }

            currentDate = currentDate.plusDays(1)
        }

        return result
    }

    private suspend fun getUpcomingEventForDate(
        alarm: Alarm,
        date: LocalDate,
        today: LocalDate,
        nowTime: LocalTime,
        overridesMap: Map<Pair<Long, LocalDate>, AlarmEvent>,
        pauses: List<Pause>,
        holidayCache: MutableMap<String, String?>,
        schoolHolidayCache: MutableMap<String, String?>
    ): UpcomingEvent? {
        val holidayName = if (alarm.holidayCountry.isHiddenOptionEnabled()) {
            val country = alarm.holidayCountry.decodeHiddenOptionValue()
            val region = alarm.holidayRegion
            val key = "$country|$region"
            holidayCache.getOrPut(key) {
                holidayRepo.getHolidayName(date, country, region)
            }
        } else null

        val schoolHolidayName = if (alarm.schoolHolidayCountry.isHiddenOptionEnabled()) {
            val country = alarm.schoolHolidayCountry.decodeHiddenOptionValue()
            val region = alarm.schoolHolidayRegion
            val key = "$country|$region"
            schoolHolidayCache.getOrPut(key) {
                holidayRepo.getSchoolHolidayName(date, country, region)
            }
        } else null
        
        val holidayNameToShow = holidayName ?: schoolHolidayName
        val isSkippedByHoliday = holidayNameToShow != null

        // Pause check
        val isPaused = pauses.any { pause ->
            val startLocalDate = pause.startDate
            val endLocalDate = pause.endDate
            !date.isBefore(startLocalDate) && !date.isAfter(endLocalDate)
        }

        if (isPaused && !settings.showPausedEvents) {
            return null
        }

        val eventOverride = overridesMap[alarm.id to date]
        val isDisabled = eventOverride?.isDisabled ?: (isSkippedByHoliday || isPaused)
        val hasTimeOverride = eventOverride?.let { hasTimeOverride(alarm, it, date) } == true
        val defaultHour = alarm.getHourForDay(date.dayOfWeek.value - 1)
        val defaultMinute = alarm.getMinuteForDay(date.dayOfWeek.value - 1)
        val hour = eventOverride?.overrideHour?.takeIf { hasTimeOverride } ?: defaultHour
        val minute = eventOverride?.overrideMinute?.takeIf { hasTimeOverride } ?: defaultMinute

        if (date == today && (hour < nowTime.hour || (hour == nowTime.hour && minute <= nowTime.minute))) {
            return null
        }

        return UpcomingEvent(
            alarm = alarm,
            date = date,
            displayHour = hour,
            displayMinute = minute,
            isDisabled = isDisabled,
            isPaused = isPaused,
            hasOverride = hasTimeOverride,
            eventId = eventOverride?.id ?: 0L,
            holidayName = if (isSkippedByHoliday) holidayNameToShow else null
        )
    }

    private fun toCalendarDow(dow: DayOfWeek): Int = when (dow) {
        DayOfWeek.MONDAY -> Calendar.MONDAY
        DayOfWeek.TUESDAY -> Calendar.TUESDAY
        DayOfWeek.WEDNESDAY -> Calendar.WEDNESDAY
        DayOfWeek.THURSDAY -> Calendar.THURSDAY
        DayOfWeek.FRIDAY -> Calendar.FRIDAY
        DayOfWeek.SATURDAY -> Calendar.SATURDAY
        DayOfWeek.SUNDAY -> Calendar.SUNDAY
    }

    private fun toggleDisable(event: UpcomingEvent) {
        lifecycleScope.launch {
            if (event.alarm.type == Alarm.TYPE_ONETIME) {
                val nextDisabled = !event.isDisabled
                db.alarmDao().updateAlarm(event.alarm.copy(isEnabled = !nextDisabled))
                if (nextDisabled) {
                    AlarmUtils.showStatusToast(requireContext(), event.alarm, false)
                }
            } else {
                val date = event.date
                val existing = db.alarmDao().getEventOverride(event.alarm.id, date)
                val nextDisabled = !event.isDisabled
                upsertOrDeleteEventOverride(
                    alarm = event.alarm,
                    date = date,
                    existing = existing,
                    isDisabled = nextDisabled,
                    overrideHour = existing?.overrideHour,
                    overrideMinute = existing?.overrideMinute
                )
            }
            val alarm = db.alarmDao().getAlarmById(event.alarm.id)
            if (alarm != null) {
                val scheduled = scheduler.scheduleNext(alarm)
                if (!scheduled && alarm.isEnabled) {
                    Toast.makeText(requireContext(), R.string.exact_alarm_permission_warning_title, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showTimeOverridePicker(event: UpcomingEvent) {
        val is24Hour = DateFormat.is24HourFormat(requireContext())
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(if (is24Hour) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H)
            .setHour(event.displayHour)
            .setMinute(event.displayMinute)
            .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
            .setTitleText(getString(R.string.change_time))
            .build()

        picker.addOnPositiveButtonClickListener {
            val hour = picker.hour
            val minute = picker.minute

            val newDateTime = LocalDateTime.of(event.date, LocalTime.of(hour, minute))
            if (newDateTime.isBefore(LocalDateTime.now())) {
                Toast.makeText(requireContext(), R.string.time_cannot_be_in_past, Toast.LENGTH_SHORT).show()
                // Re-open the picker with the invalid values preserved so the user can fix them
                showTimeOverridePicker(event.copy(displayHour = hour, displayMinute = minute))
            } else {
                lifecycleScope.launch {
                    applyTimeOverride(event, hour, minute)
                }
            }
        }
        picker.show(parentFragmentManager, "time_picker")
    }

    private suspend fun applyTimeOverride(event: UpcomingEvent, hour: Int, minute: Int) {
        if (event.alarm.type == Alarm.TYPE_ONETIME) {
            db.alarmDao().updateAlarm(event.alarm.copy(hour = hour, minute = minute))
        } else {
            val date = event.date
            val existing = db.alarmDao().getEventOverride(event.alarm.id, date)
            upsertOrDeleteEventOverride(
                alarm = event.alarm,
                date = date,
                existing = existing,
                isDisabled = false,
                overrideHour = hour,
                overrideMinute = minute
            )
        }
        val alarm = db.alarmDao().getAlarmById(event.alarm.id)
        if (alarm != null) {
            val scheduled = scheduler.scheduleNext(alarm)
            if (scheduled) {
                val date = if (event.alarm.type == Alarm.TYPE_ONETIME) {
                    alarm.oneTimeDate ?: event.date
                } else {
                    event.date
                }
                AlarmUtils.showEventToast(requireContext(), alarm, date, hour, minute)
            } else {
                Toast.makeText(requireContext(), R.string.exact_alarm_permission_warning_title, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun hasTimeOverride(alarm: Alarm, eventOverride: AlarmEvent, date: LocalDate): Boolean {
        val hour = eventOverride.overrideHour
        val minute = eventOverride.overrideMinute
        val defaultHour = alarm.getHourForDay(date.dayOfWeek.value - 1)
        val defaultMinute = alarm.getMinuteForDay(date.dayOfWeek.value - 1)
        return hour != null && minute != null && (hour != defaultHour || minute != defaultMinute)
    }

    private suspend fun upsertOrDeleteEventOverride(
        alarm: Alarm,
        date: LocalDate,
        existing: AlarmEvent?,
        isDisabled: Boolean,
        overrideHour: Int?,
        overrideMinute: Int?
    ) {
        val defaultHour = alarm.getHourForDay(date.dayOfWeek.value - 1)
        val defaultMinute = alarm.getMinuteForDay(date.dayOfWeek.value - 1)
        val hasTimeOverride = overrideHour != null &&
            overrideMinute != null &&
            (overrideHour != defaultHour || overrideMinute != defaultMinute)

        val isPublicHoliday = alarm.holidayCountry.isHiddenOptionEnabled() &&
            holidayRepo.isHoliday(
                date,
                alarm.holidayCountry.decodeHiddenOptionValue(),
                alarm.holidayRegion
            )
        val isSchoolHoliday = alarm.schoolHolidayCountry.isHiddenOptionEnabled() &&
            holidayRepo.isSchoolHoliday(
                date,
                alarm.schoolHolidayCountry.decodeHiddenOptionValue(),
                alarm.schoolHolidayRegion
            )
        val isHoliday = isPublicHoliday || isSchoolHoliday

        val pauses = db.pauseDao().getPausesForAlarm(alarm.id)
        val isPaused = pauses.any { pause ->
            val startLocalDate = pause.startDate
            val endLocalDate = pause.endDate
            !date.isBefore(startLocalDate) && !date.isAfter(endLocalDate)
        }

        if (!isDisabled && !hasTimeOverride && !isHoliday && !isPaused) {
            if (existing != null) {
                db.alarmDao().deleteEvent(existing)
            }
            return
        }

        val normalizedHour = if (hasTimeOverride) overrideHour else null
        val normalizedMinute = if (hasTimeOverride) overrideMinute else null

        val base = existing ?: AlarmEvent(
            alarmId = alarm.id,
            date = date
        )
        db.alarmDao().insertOrUpdateEvent(
            base.copy(
                isDisabled = isDisabled,
                overrideHour = normalizedHour,
                overrideMinute = normalizedMinute
            )
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
