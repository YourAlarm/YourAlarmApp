package app.youralarm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.youralarm.data.Alarm
import app.youralarm.data.AlarmDao
import app.youralarm.data.HolidayRepository
import app.youralarm.data.Webhook
import app.youralarm.data.WebhookDao
import app.youralarm.data.isInPast
import app.youralarm.data.willRingOn
import app.youralarm.data.getEffectiveTimeOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * ViewModel for [EditAlarmActivity].
 * Manages the state of the alarm being edited and handles data operations.
 */
class EditAlarmViewModel(
    private val alarmDao: AlarmDao,
    private val webhookDao: WebhookDao,
    private val holidayRepository: HolidayRepository,
    private val alarmScheduler: AlarmScheduler,
    private val alarmId: Long
) : ViewModel() {

    sealed class SaveResult {
        data class Success(val alarm: Alarm, val scheduled: Boolean = true) : SaveResult()
        data class Conflict(val alarm: Alarm) : SaveResult()
        data class PastAlarm(val alarm: Alarm) : SaveResult()
        data class Error(val message: String) : SaveResult()
    }

    private val _alarmState = MutableStateFlow<Alarm?>(null)
    val alarmState: StateFlow<Alarm?> = _alarmState.asStateFlow()

    private val _allWebhooks = MutableStateFlow<List<Webhook>>(emptyList())
    val allWebhooks: StateFlow<List<Webhook>> = _allWebhooks.asStateFlow()

    init {
        loadData()
    }

    private fun loadData() {
        viewModelScope.launch {
            if (alarmId != -1L) {
                _alarmState.value = alarmDao.getAlarmById(alarmId)
            } else {
                _alarmState.value = Alarm()
            }
            _allWebhooks.value = webhookDao.getAllWebhooksList()
        }
    }

    fun validateAndSave(alarm: Alarm, force: Boolean = false, onResult: (SaveResult) -> Unit) {
        viewModelScope.launch {
            if (!force) {
                // Conflict check
                val existing = if (alarm.id != 0L) alarmDao.getAlarmById(alarm.id) else null
                if (alarm.type != Alarm.TYPE_ONETIME && existing != null) {
                    val scheduleChanged = alarm.hour != existing.hour ||
                            alarm.minute != existing.minute ||
                            alarm.daysBitmask != existing.daysBitmask ||
                            alarm.sameTimeEveryDay != existing.sameTimeEveryDay ||
                            alarm.daysHours != existing.daysHours ||
                            alarm.daysMinutes != existing.daysMinutes ||
                            alarm.customScheduleDays != existing.customScheduleDays ||
                            alarm.customScheduleStartDate != existing.customScheduleStartDate

                    if (scheduleChanged) {
                        val futureEvents = alarmDao.getFutureEventsForAlarm(alarm.id, LocalDate.now())
                        var hasConflict = false
                        for (event in futureEvents) {
                            val date = event.date
                            val willRing = alarm.willRingOn(date, holidayRepository)
                            val (expectedHour, expectedMinute) = alarm.getEffectiveTimeOn(date)

                            val isDifferent = event.isDisabled == willRing ||
                                    (event.overrideHour != null && event.overrideHour != expectedHour) ||
                                    (event.overrideMinute != null && event.overrideMinute != expectedMinute)

                            if (isDifferent) {
                                hasConflict = true
                                break
                            }
                        }
                        if (hasConflict) {
                            onResult(SaveResult.Conflict(alarm))
                            return@launch
                        }
                    }
                }

                if (alarm.isInPast()) {
                    onResult(SaveResult.PastAlarm(alarm))
                    return@launch
                }
            }

            val (savedAlarm, scheduled) = performSave(alarm)
            onResult(SaveResult.Success(savedAlarm, scheduled))
        }
    }

    suspend fun performSave(alarm: Alarm): Pair<Alarm, Boolean> {
        return withContext(Dispatchers.IO) {
            val savedAlarm = if (alarm.id == 0L) {
                val newId = alarmDao.insertAlarm(alarm)
                alarm.copy(id = newId)
            } else {
                alarmDao.updateAlarm(alarm)
                alarm
            }
            val scheduled = if (savedAlarm.isEnabled) {
                alarmScheduler.scheduleNext(savedAlarm)
            } else {
                alarmScheduler.cancel(savedAlarm)
                true
            }
            Pair(savedAlarm, scheduled)
        }
    }

    suspend fun deleteEventsForAlarm(alarmId: Long) {
        withContext(Dispatchers.IO) {
            alarmDao.deleteEventsForAlarm(alarmId)
        }
    }

    class Factory(
        private val alarmDao: AlarmDao,
        private val webhookDao: WebhookDao,
        private val holidayRepository: HolidayRepository,
        private val alarmScheduler: AlarmScheduler,
        private val alarmId: Long
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return EditAlarmViewModel(
                alarmDao,
                webhookDao,
                holidayRepository,
                alarmScheduler,
                alarmId
            ) as T
        }
    }
}
