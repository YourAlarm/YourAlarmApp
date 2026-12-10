package app.youralarm

import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.openActionBarOverflowOrOptionsMenu
import androidx.test.espresso.action.ViewActions.*
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import app.youralarm.data.AppDatabase
import app.youralarm.util.TestUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.milliseconds

private const val TEST_WEBHOOK = "Test Webhook"

@RunWith(AndroidJUnit4::class)
class WebhookTest {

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

    private fun launchApp() {
        TestUtils.launchApp(device)
    }

    @After
    fun tearDown() {
        // No-op
    }

    @Test
    fun addWebhookAndAssociateWithAlarm_isPersisted() = runBlocking {
        launchApp()
        device.waitForIdle()
device.wait(Until.hasObject(By.pkg("app.youralarm")), 5000)
        
        // 1. Add Webhook via UI
        openActionBarOverflowOrOptionsMenu(InstrumentationRegistry.getInstrumentation().targetContext)
        onView(withText(R.string.webhooks)).perform(click())
        device.waitForIdle()

        onView(withId(R.id.btnAddWebhook)).perform(click())
        onView(withText(R.string.disclaimer_accept)).perform(click())
        device.waitForIdle()

        onView(withId(R.id.editWebhookName)).perform(replaceText(TEST_WEBHOOK), closeSoftKeyboard())
        val mockUrl = "https://example.com/webhook" // App forces HTTPS, so we use https
        onView(withId(R.id.editWebhookUrl)).perform(replaceText(mockUrl), closeSoftKeyboard())

        onView(withText(android.R.string.ok)).perform(click())

        // Verify in DB
        val webhooks = db.webhookDao().getAllWebhooksList()
        assertEquals(1, webhooks.size)
        val webhook = webhooks[0]
        assertEquals(TEST_WEBHOOK, webhook.name)
        assertEquals(mockUrl, webhook.url)

        // 2. Configure Alarm to use this webhook
        onView(withContentDescription(androidx.appcompat.R.string.abc_action_bar_up_description)).perform(click())
        onView(withId(R.id.fab)).perform(click())
        onView(withId(R.id.fabRecurring)).perform(click())

        // Set Alarm Name
        onView(withId(R.id.editAlarmNameIcon)).perform(click())
        onView(withId(R.id.editAlarmName)).perform(replaceText("Webhook Alarm"), closeSoftKeyboard())

        // Open webhook selection
        onView(withId(R.id.btnSelectWebhooksStart)).perform(scrollTo(), click())
        device.wait(Until.findObject(By.text(TEST_WEBHOOK)), 5000)
        // Wait for dialog and select
        onView(withText(TEST_WEBHOOK)).perform(click())
        onView(withText(android.R.string.ok)).perform(click())

        onView(withId(R.id.fabSave)).perform(click())

        // Verify Alarm association (with retry to avoid race conditions in CI)
        var alarms = db.alarmDao().getAllAlarmsList()
        var retries = 0
        while (alarms.isEmpty() && retries < 10) {
            delay(500.milliseconds)
            alarms = db.alarmDao().getAllAlarmsList()
            retries++
        }
        check(alarms.isNotEmpty()) { "Alarm was not persisted after saving (retried $retries times)" }
        val alarm = alarms[0]
        assertEquals(webhook.id.toString(), alarm.webhooksOnStart)
    }
}
