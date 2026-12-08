package app.youralarm.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface PauseDao {
    @Transaction
    @Query("SELECT * FROM pauses ORDER BY startDate ASC")
    fun getAllPausesWithAlarms(): Flow<List<PauseWithAlarms>>

    @Insert
    suspend fun insertPause(pause: Pause): Long

    @Update
    suspend fun updatePause(pause: Pause)

    @Delete
    suspend fun deletePause(pause: Pause)

    @Upsert
    suspend fun insertAlarmPauseCrossRef(crossRef: AlarmPauseCrossRef)

    @Query("DELETE FROM alarm_pause_cross_ref WHERE pauseId = :pauseId")
    suspend fun deleteCrossRefsForPause(pauseId: Long)

    @Query("DELETE FROM alarm_pause_cross_ref WHERE pauseId = :pauseId AND alarmId NOT IN (:keepAlarmIds)")
    suspend fun deleteCrossRefsForPauseExcept(pauseId: Long, keepAlarmIds: List<Long>)

    @Transaction
    @Query("SELECT * FROM pauses WHERE id IN (SELECT pauseId FROM alarm_pause_cross_ref WHERE alarmId = :alarmId)")
    suspend fun getPausesForAlarm(alarmId: Long): List<Pause>

    @Query("SELECT * FROM alarm_pause_cross_ref")
    fun getAllAlarmPauseCrossRefsFlow(): Flow<List<AlarmPauseCrossRef>>

    @Query("DELETE FROM pauses")
    suspend fun deleteAllPauses()
}

data class PauseWithAlarms(
    @Embedded val pause: Pause,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = AlarmPauseCrossRef::class,
            parentColumn = "pauseId",
            entityColumn = "alarmId"
        )
    )
    val alarms: List<Alarm>
)
