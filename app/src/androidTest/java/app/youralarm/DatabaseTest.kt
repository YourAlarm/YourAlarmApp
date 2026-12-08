package app.youralarm

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.youralarm.data.Alarm
import app.youralarm.data.AlarmDao
import app.youralarm.data.AlarmEvent
import app.youralarm.data.AlarmPauseCrossRef
import app.youralarm.data.AppDatabase
import app.youralarm.data.Pause
import app.youralarm.data.PauseDao
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class DatabaseTest {

    private lateinit var database: AppDatabase
    private lateinit var alarmDao: AlarmDao
    private lateinit var pauseDao: PauseDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        )
            .allowMainThreadQueries()
            .addCallback(object : RoomDatabase.Callback() {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    super.onCreate(db)
                    db.execSQL("PRAGMA foreign_keys = ON;")
                    db.execSQL(
                        """
                        CREATE TRIGGER IF NOT EXISTS cleanup_pauses_after_alarm_delete
                        AFTER DELETE ON alarm_pause_cross_ref
                        BEGIN
                            DELETE FROM pauses
                            WHERE id NOT IN (SELECT DISTINCT pauseId FROM alarm_pause_cross_ref);
                        END;
                    """.trimIndent()
                    )
                }

                override fun onOpen(db: SupportSQLiteDatabase) {
                    super.onOpen(db)
                    db.execSQL("PRAGMA foreign_keys = ON;")
                    db.execSQL(
                        """
                        CREATE TRIGGER IF NOT EXISTS cleanup_pauses_after_alarm_delete
                        AFTER DELETE ON alarm_pause_cross_ref
                        BEGIN
                            DELETE FROM pauses
                            WHERE id NOT IN (SELECT DISTINCT pauseId FROM alarm_pause_cross_ref);
                        END;
                    """.trimIndent()
                    )
                }
            })
            .build()
        alarmDao = database.alarmDao()
        pauseDao = database.pauseDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun alarmDao_insertAndReadAlarm() = runBlocking {
        val alarmId = alarmDao.insertAlarm(Alarm(name = "Wake up", hour = 7, minute = 30))

        val loaded = alarmDao.getAlarmById(alarmId)

        Assert.assertNotNull(loaded)
        Assert.assertEquals("Wake up", loaded?.name)
        Assert.assertEquals(7, loaded?.hour)
        Assert.assertEquals(30, loaded?.minute)
    }

    @Test
    fun alarmDao_deleteAlarm_cascadesAlarmEvents() = runBlocking {
        val alarmId = alarmDao.insertAlarm(Alarm(name = "Work", hour = 8, minute = 0))
        alarmDao.insertOrUpdateEvent(
            AlarmEvent(alarmId = alarmId, date = LocalDate.of(2026, 5, 25), isDisabled = true)
        )

        alarmDao.deleteAlarm(Alarm(id = alarmId))

        Assert.assertTrue(alarmDao.getEventsForAlarm(alarmId).isEmpty())
    }

    @Test
    fun alarmDao_deletePastEvents_deletesOnlyPast() = runBlocking {
        val alarmId = alarmDao.insertAlarm(Alarm(name = "Cleanup Test"))
        alarmDao.insertOrUpdateEvent(AlarmEvent(alarmId = alarmId, date = LocalDate.of(2024, 1, 1)))
        alarmDao.insertOrUpdateEvent(
            AlarmEvent(
                alarmId = alarmId,
                date = LocalDate.of(2024, 5, 19)
            )
        )
        alarmDao.insertOrUpdateEvent(
            AlarmEvent(
                alarmId = alarmId,
                date = LocalDate.of(2024, 5, 20)
            )
        )
        alarmDao.insertOrUpdateEvent(
            AlarmEvent(
                alarmId = alarmId,
                date = LocalDate.of(2024, 5, 21)
            )
        )

        alarmDao.deletePastEvents(alarmId, LocalDate.of(2024, 5, 20))

        val events = alarmDao.getEventsForAlarm(alarmId)
        Assert.assertEquals(2, events.size)
        Assert.assertTrue(events.any { it.date == LocalDate.of(2024, 5, 20) })
        Assert.assertTrue(events.any { it.date == LocalDate.of(2024, 5, 21) })
        Assert.assertTrue(events.none { it.date == LocalDate.of(2024, 5, 19) })
        Assert.assertTrue(events.none { it.date == LocalDate.of(2024, 1, 1) })
    }

    @Test
    fun alarmDao_upsertAlarm_preservesPauses() = runBlocking {
        // 1. Create alarm
        val alarm = Alarm(name = "Test Alarm", hour = 8, minute = 0)
        val alarmId = alarmDao.insertAlarm(alarm)

        // 2. Create pause and associate with alarm
        val pauseId = pauseDao.insertPause(
            Pause(
                startDate = LocalDate.now(),
                endDate = LocalDate.now().plusDays(1)
            )
        )
        pauseDao.insertAlarmPauseCrossRef(AlarmPauseCrossRef(alarmId = alarmId, pauseId = pauseId))

        // Verify initial state
        val initialPauses = pauseDao.getPausesForAlarm(alarmId)
        Assert.assertEquals(1, initialPauses.size)

        // 3. Update alarm using insertAlarm (which is now @Upsert)
        val updatedAlarm = alarm.copy(id = alarmId, name = "Updated Name")
        alarmDao.insertAlarm(updatedAlarm)

        // 4. Verify pause still exists
        val currentPauses = pauseDao.getPausesForAlarm(alarmId)
        Assert.assertEquals("Pause should be preserved after alarm update", 1, currentPauses.size)
        Assert.assertEquals(pauseId, currentPauses[0].id)
    }

    @Test
    fun alarmDao_deleteAlarm_cascadesPauses() = runBlocking {
        val alarmId = alarmDao.insertAlarm(Alarm(name = "Work", hour = 8, minute = 0))
        val pauseId = pauseDao.insertPause(
            Pause(
                startDate = LocalDate.now(),
                endDate = LocalDate.now().plusDays(1)
            )
        )
        pauseDao.insertAlarmPauseCrossRef(AlarmPauseCrossRef(alarmId = alarmId, pauseId = pauseId))

        alarmDao.deleteAlarm(Alarm(id = alarmId))

        Assert.assertTrue(pauseDao.getPausesForAlarm(alarmId).isEmpty())
    }

    @Test
    fun alarmDao_deleteAlarm_cleansUpOrphanedPauses() = runBlocking {
        // 1. Create two alarms and one pause associated with both
        val alarmId1 = alarmDao.insertAlarm(Alarm(name = "Alarm 1"))
        val alarmId2 = alarmDao.insertAlarm(Alarm(name = "Alarm 2"))
        val pauseId = pauseDao.insertPause(
            Pause(
                startDate = LocalDate.now(),
                endDate = LocalDate.now().plusDays(1)
            )
        )

        pauseDao.insertAlarmPauseCrossRef(AlarmPauseCrossRef(alarmId = alarmId1, pauseId = pauseId))
        pauseDao.insertAlarmPauseCrossRef(AlarmPauseCrossRef(alarmId = alarmId2, pauseId = pauseId))

        // 2. Delete the first alarm
        alarmDao.deleteAlarm(Alarm(id = alarmId1))

        // 3. Verify pause still exists (referenced by alarm 2)
        val allPausesAfterFirstDelete =
            pauseDao.getAllPausesWithAlarms().first().map { it.pause.id }
        Assert.assertTrue(
            "Pause should still exist as it is still referenced by Alarm 2",
            allPausesAfterFirstDelete.contains(pauseId)
        )

        // 4. Delete the second alarm
        alarmDao.deleteAlarm(Alarm(id = alarmId2))

        // 5. Verify pause is now deleted (orphaned)
        val allPausesAfterSecondDelete =
            pauseDao.getAllPausesWithAlarms().first().map { it.pause.id }
        Assert.assertTrue(
            "Pause should be deleted as it is no longer referenced by any alarm",
            !allPausesAfterSecondDelete.contains(pauseId)
        )
    }
}