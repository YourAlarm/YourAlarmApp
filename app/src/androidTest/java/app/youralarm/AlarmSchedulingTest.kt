package app.youralarm

import androidx.test.espresso.Espresso.onData
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.openActionBarOverflowOrOptionsMenu
import androidx.test.espresso.action.ViewActions.*
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiSelector
import androidx.test.uiautomator.Until
import androidx.test.espresso.matcher.RootMatchers.isPlatformPopup
import app.youralarm.data.Alarm
import app.youralarm.data.AppDatabase
import app.youralarm.data.HolidayRepository
import app.youralarm.data.willRingOn
import app.youralarm.util.TestUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.hamcrest.Matchers.*
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import kotlin.time.Duration.Companion.milliseconds

@RunWith(AndroidJUnit4::class)
class AlarmSchedulingTest {

    @get:Rule
    val permissionRule: GrantPermissionRule = GrantPermissionRule.grant(android.Manifest.permission.POST_NOTIFICATIONS)

    private lateinit var db: AppDatabase
    private lateinit var holidayRepository: HolidayRepository
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Before
    fun setUp() {
        TestUtils.wipeAllData()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = AppDatabase.getInstance(context)
        holidayRepository = HolidayRepository(context)
    }

    @Test
    fun alarmPaused_doesNotRing() = runBlocking {
        // 1. Create a recurring alarm for today
        val today = LocalDate.now()
        val alarmId = db.alarmDao().insertAlarm(Alarm(
            name = "Test Pause",
            type = Alarm.TYPE_RECURRING,
            daysBitmask = 1 shl (today.dayOfWeek.value - 1)
        ))

        TestUtils.launchApp(device)
        // Verify it rings normally
        val alarm = db.alarmDao().getAlarmById(alarmId)!!
        assertTrue("Alarm should ring today", alarm.willRingOn(today, holidayRepository, false))

        // 2. Add a pause for today via UI
        device.waitForIdle()
        openActionBarOverflowOrOptionsMenu(InstrumentationRegistry.getInstrumentation().targetContext)
        onView(withText(R.string.pauses)).perform(click())
        device.waitForIdle()
        onView(withId(R.id.btnAddPause)).perform(click())
        device.waitForIdle()

        // Select the alarm we just created
        onView(withText("Test Pause")).perform(click())
        device.waitForIdle()

        onView(withId(R.id.btnPickDateRange)).perform(click())

        // Wait for MaterialDateRangePicker
        device.waitForIdle()

        // Select today's date in the picker to form a range
        val dayText = today.dayOfMonth.toString()
        val dayView = device.findObject(UiSelector().text(dayText))
        if (dayView.exists()) {
            dayView.click()
            device.waitForIdle()
            // Click again to select the end of the range (same day)
            dayView.click()
            device.waitForIdle()
        }

        val saveButton = device.findObject(UiSelector().text("Save"))
        if (saveButton.exists()) {
            saveButton.click()
        } else {
            // Fallback for some versions or if it's a regular DatePicker
            val okButton = device.findObject(UiSelector().text("OK"))
            if (okButton.exists()) okButton.click()
        }
        device.waitForIdle()

        // Click OK in the "Add Pause" dialog to save
        val dialogOkButton = device.findObject(UiSelector().text("OK"))
        if (dialogOkButton.exists()) {
            dialogOkButton.click()
        } else {
            // Try via Espresso as fallback
            onView(withText(android.R.string.ok)).perform(click())
        }
        device.waitForIdle()

        // 3. Verify it does not ring today
        val pauses = db.pauseDao().getPausesForAlarm(alarmId)
        assertTrue("Pause should be associated", pauses.isNotEmpty())

        val isPaused = pauses.any { pause ->
            val start = pause.startDate
            val end = pause.endDate
            !today.isBefore(start) && !today.isAfter(end)
        }
        assertTrue("Alarm should be paused today", isPaused)
        assertFalse("Alarm should not ring today due to pause", alarm.willRingOn(today, holidayRepository, isPaused))
    }

    @Test
    fun alarmWithHolidaySkip_skipsCorrectDays() = runBlocking {
        TestUtils.launchApp(device)

        // 1. Add Region "Nordrhein-Westfalen" (Germany)
        openActionBarOverflowOrOptionsMenu(InstrumentationRegistry.getInstrumentation().targetContext)
        device.waitForIdle()
        onView(withText(R.string.regions)).perform(click())
        device.waitForIdle()
        onView(withId(R.id.btnAddLocation)).perform(click())
        onView(withText(R.string.disclaimer_accept)).perform(click())
        device.waitForIdle()

        // Select Germany

        // Wait for country spinner to load
        device.wait(Until.findObject(By.text("Germany")), 5000)
        onView(withId(R.id.spinnerCountry)).perform(click())
        onData(allOf(instanceOf(String::class.java), `is`("Germany")))
            .inRoot(isPlatformPopup())
            .perform(click())

        // Wait for region spinner to load
        device.wait(Until.findObject(By.text("Bayern")), 5000)

        // Select Bayern
        onView(withId(R.id.spinnerRegion)).perform(click())
        onData(allOf(instanceOf(String::class.java), `is`("Bayern")))
            .inRoot(isPlatformPopup())
            .perform(click())

        device.waitForIdle()
        onView(withText(R.string.add_location)).perform(click())
        assertTrue(
            "Location dialog should close after the location is saved",
            device.wait(Until.gone(By.res("app.youralarm", "spinnerCountry")), 60_000)
        )
        onView(withContentDescription("Navigate up")).perform(click())

        // 2. Create alarm with holiday skipping
        onView(withId(R.id.fab)).perform(click())
        onView(withId(R.id.fabRecurring)).perform(click())
        onView(withId(R.id.editAlarmNameIcon)).perform(click())
        onView(withId(R.id.editAlarmName)).perform(replaceText("Holiday Test"), closeSoftKeyboard())

        onView(withId(R.id.switchHoliday)).perform(scrollTo(), click())
        onView(withId(R.id.switchSchoolHoliday)).perform(scrollTo(), click())

        onView(withId(R.id.fabSave)).perform(click())

        // 3. Verify logic for May 1st and Jan 2nd
        val today = LocalDate.now()

        // May 1st (Public Holiday in DE)
        var may1st = LocalDate.of(today.year, 5, 1)
        if (today.isAfter(may1st)) {
            may1st = may1st.withYear(today.year + 1)
        }

        var may2nd = LocalDate.of(today.year, 5, 2)
        if (today.isAfter(may2nd)) {
            may2nd = may2nd.withYear(today.year + 1)
        }

        // Jan 2nd (School Holiday in DE-NW)
        var jan2nd = LocalDate.of(today.year, 1, 2)
        if (today.isAfter(jan2nd)) {
            jan2nd = jan2nd.withYear(today.year + 1)
        }

        var jan3rd = LocalDate.of(today.year, 1, 3)
        if (today.isAfter(jan3rd)) {
            jan3rd = jan3rd.withYear(today.year + 1)
        }

        var alarms = db.alarmDao().getAllAlarmsList()
        var retries = 0
        while (alarms.isEmpty() && retries < 10) {
            delay(500.milliseconds)
            alarms = db.alarmDao().getAllAlarmsList()
            retries++
        }

        val alarm = alarms.first { it.name == "Holiday Test" }

        assertFalse("Should skip May 1st", alarm.willRingOn(may1st, holidayRepository))
        assertTrue("Should ring May 2nd", alarm.willRingOn(may2nd, holidayRepository))
        assertFalse("Should skip Jan 2nd", alarm.willRingOn(jan2nd, holidayRepository))
        assertFalse("Should ring Jan 3rd", alarm.willRingOn(jan3rd, holidayRepository))
    }
}
