package app.youralarm.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Junction
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

data class AlarmWithPauses(
    @Embedded val alarm: Alarm,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = AlarmPauseCrossRef::class,
            parentColumn = "alarmId",
            entityColumn = "pauseId"
        )
    )
    val pauses: List<Pause>
)

@Dao
interface AlarmDao {

    // --- Alarm queries ---

    @Query("SELECT * FROM alarms ORDER BY hour, minute")
    fun getAllAlarms(): Flow<List<Alarm>>

    @Transaction
    @Query("SELECT * FROM alarms ORDER BY hour, minute")
    fun getAllAlarmsWithPauses(): Flow<List<AlarmWithPauses>>

    @Query("SELECT * FROM alarms ORDER BY hour, minute")
    suspend fun getAllAlarmsList(): List<Alarm>

    @Query("SELECT * FROM alarms WHERE id = :id")
    suspend fun getAlarmById(id: Long): Alarm?

    @Upsert
    suspend fun insertAlarm(alarm: Alarm): Long

    @Update
    suspend fun updateAlarm(alarm: Alarm)

    @Delete
    suspend fun deleteAlarm(alarm: Alarm)

    // --- AlarmEvent queries ---

    @Query("SELECT * FROM alarm_events WHERE alarmId = :alarmId AND date = :date LIMIT 1")
    suspend fun getEventOverride(alarmId: Long, date: LocalDate): AlarmEvent?

    @Query("SELECT * FROM alarm_events WHERE alarmId = :alarmId")
    suspend fun getEventsForAlarm(alarmId: Long): List<AlarmEvent>

    @Query("SELECT * FROM alarm_events WHERE alarmId = :alarmId AND date >= :currentDate")
    suspend fun getFutureEventsForAlarm(alarmId: Long, currentDate: LocalDate): List<AlarmEvent>

    @Query("SELECT * FROM alarm_events")
    fun getAllEventsFlow(): Flow<List<AlarmEvent>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateEvent(event: AlarmEvent): Long

    @Delete
    suspend fun deleteEvent(event: AlarmEvent)

    @Query("DELETE FROM alarm_events WHERE alarmId = :alarmId")
    suspend fun deleteEventsForAlarm(alarmId: Long)

    @Query("DELETE FROM alarm_events WHERE alarmId = :alarmId AND date < :beforeDate")
    suspend fun deletePastEvents(alarmId: Long, beforeDate: LocalDate)

    // --- Global updates ---

    @Query("UPDATE alarms SET snoozeEnabled = 0, shakeAction = CASE WHEN shakeAction = 'snooze' THEN 'dismiss' ELSE shakeAction END, flipAction = CASE WHEN flipAction = 'snooze' THEN 'dismiss' ELSE flipAction END")
    suspend fun disableSnoozeForAll()

    @Query("UPDATE alarms SET shakeAction = 'none', flipAction = 'none'")
    suspend fun disableGesturesForAll()

    @Query("UPDATE alarms SET vibrate = 0")
    suspend fun disableVibrationForAll()

    @Query("UPDATE alarms SET enablePreAlarmNotification = 0")
    suspend fun disableNotificationsForAll()

    @Query("SELECT COUNT(*) FROM alarms WHERE snoozeEnabled = 1")
    suspend fun countAlarmsWithSnooze(): Int

    @Query("SELECT COUNT(*) FROM alarms WHERE shakeAction != 'none' OR flipAction != 'none'")
    suspend fun countAlarmsWithGestures(): Int

    @Query("SELECT COUNT(*) FROM alarms WHERE vibrate = 1")
    suspend fun countAlarmsWithVibration(): Int

    @Query("SELECT COUNT(*) FROM alarms WHERE enablePreAlarmNotification = 1")
    suspend fun countAlarmsWithNotifications(): Int

    @Query("UPDATE alarms SET stopButtonSize = 0, snoozeButtonSize = 0")
    suspend fun resetButtonSizesForAll()

    @Query("SELECT COUNT(*) FROM alarms WHERE stopButtonSize != 0 OR snoozeButtonSize != 0")
    suspend fun countAlarmsWithCustomButtonSizes(): Int

    @Query("UPDATE alarms SET challengeStop = 0, challengeSnooze = 0")
    suspend fun disableChallengesForAll()

    @Query("SELECT COUNT(*) FROM alarms WHERE challengeStop = 1 OR challengeSnooze = 1")
    suspend fun countAlarmsWithChallenges(): Int

    // --- ConfiguredLocation queries ---

    @Query("SELECT * FROM configured_locations ORDER BY countryName, regionName")
    fun getAllConfiguredLocations(): Flow<List<ConfiguredLocation>>

    @Query("SELECT * FROM configured_locations ORDER BY countryName, regionName")
    suspend fun getAllConfiguredLocationsList(): List<ConfiguredLocation>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLocation(location: ConfiguredLocation): Long

    @Delete
    suspend fun deleteLocation(location: ConfiguredLocation)

    @Query("SELECT COUNT(*) FROM configured_locations WHERE countryCode = :countryCode AND regionCode = :regionCode")
    suspend fun locationExists(countryCode: String, regionCode: String): Boolean

    @Query(
        """
        SELECT COUNT(*) FROM alarms 
        WHERE ((holidayCountry = :countryCode OR holidayCountry = '!' || :countryCode)
          AND holidayRegion = :regionCode)
           OR ((schoolHolidayCountry = :countryCode OR schoolHolidayCountry = '!' || :countryCode)
          AND schoolHolidayRegion = :regionCode)
    """
    )
    suspend fun countAlarmsUsingLocation(countryCode: String, regionCode: String): Int

    @Query(
        """
        UPDATE alarms 
        SET holidayCountry = CASE 
            WHEN holidayCountry = :countryCode AND holidayRegion = :regionCode THEN '!' || :countryCode 
            ELSE holidayCountry 
        END,
        schoolHolidayCountry = CASE 
            WHEN schoolHolidayCountry = :countryCode AND schoolHolidayRegion = :regionCode THEN '!' || :countryCode 
            ELSE schoolHolidayCountry 
        END
    """
    )
    suspend fun deactivateHolidaySkipping(countryCode: String, regionCode: String)

    @Query(
        """
        UPDATE alarms 
        SET holidayCountry = CASE 
            WHEN holidayCountry != '' AND holidayCountry NOT LIKE '!%' THEN '!' || holidayCountry 
            ELSE holidayCountry 
        END,
        schoolHolidayCountry = CASE 
            WHEN schoolHolidayCountry != '' AND schoolHolidayCountry NOT LIKE '!%' THEN '!' || schoolHolidayCountry 
            ELSE schoolHolidayCountry 
        END
    """
    )
    suspend fun disableAllHolidaySkipping()

    @Query(
        """
        UPDATE alarms 
        SET schoolHolidayCountry = CASE 
            WHEN schoolHolidayCountry != '' AND schoolHolidayCountry NOT LIKE '!%' THEN '!' || schoolHolidayCountry 
            ELSE schoolHolidayCountry 
        END
    """
    )
    suspend fun disableSchoolHolidaySkippingForAll()
}
