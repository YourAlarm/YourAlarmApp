package app.youralarm

import android.Manifest
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiSelector
import app.youralarm.data.Alarm
import app.youralarm.data.AppDatabase
import app.youralarm.util.TestUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class PausesUiTest {

    @get:Rule
    val permissionRule: GrantPermissionRule =
        GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private lateinit var db: AppDatabase
    private val pkg get() = instrumentation.targetContext.packageName

    @Before
    fun setUp() {
        TestUtils.wipeAllData()
        db = AppDatabase.getInstance(instrumentation.targetContext)
    }

    private fun obj(id: String) = device.findObject(UiSelector().resourceId("$pkg:id/$id"))

    private fun pickRange(start: LocalDate, end: LocalDate) {
        obj("btnPickDateRange").click()
        device.waitForIdle()

        val toggle = obj("mtrl_picker_header_toggle")
        if (toggle.exists() && toggle.contentDescription.contains("text input", ignoreCase = true)) {
            toggle.click()
            device.waitForIdle()
        }

        fun fmt(d: LocalDate) = String.format("%02d/%02d/%04d", d.monthValue, d.dayOfMonth, d.year)
        obj("mtrl_picker_text_input_range_start")
            .getChild(UiSelector().className("android.widget.EditText")).setText(fmt(start))
        obj("mtrl_picker_text_input_range_end")
            .getChild(UiSelector().className("android.widget.EditText")).setText(fmt(end))
        device.waitForIdle()
        obj("confirm_button").click()
        device.waitForIdle()
    }

    private fun confirmDialog() {
        device.findObject(UiSelector().resourceId("android:id/button1")).click()
        device.waitForIdle()
    }

    private fun pauses() = runBlocking { db.pauseDao().getAllPausesWithAlarms().first() }

    private fun waitForPauses(count: Int) {
        val deadline = System.currentTimeMillis() + 5000
        while (pauses().size != count && System.currentTimeMillis() < deadline) Thread.sleep(200)
    }

    @Test
    fun addEditDeletePause_viaUi() {
        val alarmA = runBlocking {
            db.alarmDao().insertAlarm(Alarm(type = Alarm.TYPE_RECURRING, name = "Alarm A"))
        }
        val alarmB = runBlocking {
            db.alarmDao().insertAlarm(Alarm(type = Alarm.TYPE_RECURRING, name = "Alarm B"))
        }

        val year = LocalDate.now().year + 1
        val start1 = LocalDate.of(year, 3, 10)
        val end1 = LocalDate.of(year, 3, 15)
        val start2 = LocalDate.of(year, 4, 1)
        val end2 = LocalDate.of(year, 4, 5)

        val intent = instrumentation.targetContext.packageManager
            .getLaunchIntentForPackage(pkg)!!.apply {
                setClassName(pkg, PausesActivity::class.java.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
        TestUtils.launchApp(device)
        instrumentation.targetContext.startActivity(intent)
        device.waitForIdle()

        // Add
        obj("btnAddPause").click()
        device.waitForIdle()
        pickRange(start1, end1)
        device.findObject(UiSelector().text("Alarm A")).click()
        confirmDialog()
        waitForPauses(1)
        var list = pauses()
        assertEquals(1, list.size)
        assertEquals(start1, list[0].pause.startDate)
        assertEquals(end1, list[0].pause.endDate)
        assertEquals(listOf(alarmA), list[0].alarms.map { it.id })

        // Edit: change dates and swap the selected alarm
        obj("btnEditPause").click()
        device.waitForIdle()
        pickRange(start2, end2)
        device.findObject(UiSelector().text("Alarm A")).click()
        device.findObject(UiSelector().text("Alarm B")).click()
        confirmDialog()
        Thread.sleep(1000)
        list = pauses()
        assertEquals(1, list.size)
        assertEquals(start2, list[0].pause.startDate)
        assertEquals(end2, list[0].pause.endDate)
        assertEquals(listOf(alarmB), list[0].alarms.map { it.id })

        // App must still be showing the pauses screen
        assertTrue(obj("btnAddPause").exists())

        // Delete
        obj("btnDeletePause").click()
        device.waitForIdle()
        device.findObject(UiSelector().text("Delete")).click()
        device.waitForIdle()
        waitForPauses(0)
        assertEquals(0, pauses().size)
    }
}
