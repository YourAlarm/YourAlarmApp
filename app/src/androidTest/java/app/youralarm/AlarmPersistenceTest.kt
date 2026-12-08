package app.youralarm

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import app.youralarm.data.Alarm
import app.youralarm.data.AppDatabase
import app.youralarm.model.AlarmTestModel
import app.youralarm.util.AlarmTestUtils.createAlarm
import app.youralarm.util.TestUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import kotlin.time.Duration.Companion.milliseconds

@RunWith(AndroidJUnit4::class)
class AlarmPersistenceTest {

    @get:Rule
    val permissionRule: GrantPermissionRule = GrantPermissionRule.grant(android.Manifest.permission.POST_NOTIFICATIONS)

    private lateinit var db: AppDatabase
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Before
    fun setUp() {
        TestUtils.wipeAllData()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = AppDatabase.getInstance(context)
    }

    @Test
    fun createRecurringAlarm_persistsCorrectly() = runBlocking {
        TestUtils.launchApp(device)

        val alarmTestModel = AlarmTestModel(Alarm.TYPE_RECURRING)
        alarmTestModel.name = "Test Recurring"
        alarmTestModel.time = Pair(10, 45)
        alarmTestModel.recurringMonday = false
        alarmTestModel.recurringWednesday = false
        alarmTestModel.recurringFriday = false
        alarmTestModel.soundUri = "https://audio.example"
        alarmTestModel.snoozeEnabled = false
        alarmTestModel.vibrate = false

        createAlarm(alarmTestModel)

        // Give it a moment to finish background operations and DB writes
        device.waitForIdle()

        // Verify in DB
        var alarms = db.alarmDao().getAllAlarmsList()
        var retries = 0
        while (alarms.isEmpty() && retries < 10) {
            delay(500.milliseconds)
            alarms = db.alarmDao().getAllAlarmsList()
            retries++
        }

        assertEquals(1, alarms.size)
        val alarm = alarms[0]
        assertEquals(Alarm.TYPE_RECURRING, alarm.type)
        assertEquals(alarmTestModel.name, alarm.name)
        assertEquals(alarmTestModel.time!!.first, alarm.hour)
        assertEquals(alarmTestModel.time!!.second, alarm.minute)
        assertEquals(0b1101010, alarm.daysBitmask)
        assertEquals(alarmTestModel.soundUri, alarm.soundUri)
        assertEquals("snoozeEnabled should be persisted correctly", alarmTestModel.snoozeEnabled, alarm.snoozeEnabled)
        assertEquals("vibrate should be persisted correctly", alarmTestModel.vibrate, alarm.vibrate)
    }

    @Test
    fun createOneTimeAlarm_persistsCorrectly() = runBlocking {
        TestUtils.launchApp(device)

        val alarmTestModel = AlarmTestModel(Alarm.TYPE_ONETIME)
        alarmTestModel.name = "Test One-Time"
        alarmTestModel.time = Pair(7, 15)
        alarmTestModel.oneTimeDate = LocalDate.now().plusDays(1)

        createAlarm(alarmTestModel)

        device.waitForIdle()
        var alarms = db.alarmDao().getAllAlarmsList()
        var retries = 0
        while (alarms.isEmpty() && retries < 10) {
            delay(500.milliseconds)
            alarms = db.alarmDao().getAllAlarmsList()
            retries++
        }

        assertEquals(1, alarms.size)
        val alarm = alarms[0]
        assertEquals(Alarm.TYPE_ONETIME, alarm.type)
        assertEquals(alarmTestModel.name, alarm.name)
        assertEquals(alarmTestModel.time!!.first, alarm.hour)
        assertEquals(alarmTestModel.time!!.second, alarm.minute)
        assertEquals(alarmTestModel.oneTimeDate, alarm.oneTimeDate)
    }

    @Test
    fun createCustomScheduleAlarm_persistsCorrectly() = runBlocking {
        TestUtils.launchApp(device)

        val alarmTestModel = AlarmTestModel(Alarm.TYPE_CUSTOM_SCHEDULE)
        alarmTestModel.name = "Test Custom"
        alarmTestModel.time = Pair(11, 30)
        alarmTestModel.customScheduleStartDate = LocalDate.now()
        alarmTestModel.customScheduleDays = 10

        createAlarm(alarmTestModel)

        device.waitForIdle()
        var alarms = db.alarmDao().getAllAlarmsList()
        var retries = 0
        while (alarms.isEmpty() && retries < 10) {
            delay(500.milliseconds)
            alarms = db.alarmDao().getAllAlarmsList()
            retries++
        }

        assertEquals(1, alarms.size)
        val alarm = alarms[0]
        assertEquals(Alarm.TYPE_CUSTOM_SCHEDULE, alarm.type)
        assertEquals(alarmTestModel.name, alarm.name)
        assertEquals(alarmTestModel.time!!.first, alarm.hour)
        assertEquals(alarmTestModel.time!!.second, alarm.minute)
        assertEquals(alarmTestModel.customScheduleDays, alarm.customScheduleDays)
        assertEquals(alarmTestModel.customScheduleStartDate, alarm.customScheduleStartDate)
    }
}
