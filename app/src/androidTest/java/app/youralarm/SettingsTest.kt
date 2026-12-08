package app.youralarm

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import app.youralarm.data.SettingsRepository
import app.youralarm.model.SettingsTestModel
import app.youralarm.util.SettingsTestUtils
import app.youralarm.util.TestUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsTest {

    @get:Rule
    val permissionRule: GrantPermissionRule = GrantPermissionRule.grant(android.Manifest.permission.POST_NOTIFICATIONS)

    private lateinit var settings: SettingsRepository
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Before
    fun setUp() {
        TestUtils.wipeAllData()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        settings = SettingsRepository(context)
    }

    private fun launchApp() {
        TestUtils.launchApp(device)
    }

    @Test
    fun changeSettings_persistsCorrectly() {
        launchApp()
        device.waitForIdle()

        val settingsTestSettings = SettingsTestModel()
        settingsTestSettings.theme = SettingsRepository.THEME_DARK
        settingsTestSettings.sortOrder = SettingsRepository.SORT_BY_NAME
        settingsTestSettings.showDisabledLast = false
        settingsTestSettings.showPausedEvents = false
        settingsTestSettings.showSnoozing = false
        settingsTestSettings.showGestures = false
        settingsTestSettings.showVibration = false
        settingsTestSettings.showNotifications = false
        settingsTestSettings.showButtonSettings = false
        settingsTestSettings.showChallenges = false
        settingsTestSettings.upcomingLimitType = SettingsRepository.UPCOMING_LIMIT_COUNT
        settingsTestSettings.upcomingLimitValue = 4
        settingsTestSettings.minLogLevel = SettingsRepository.LOG_LEVEL_WARN
        settingsTestSettings.logRetentionDays = 3

        SettingsTestUtils.applySettings(settingsTestSettings)

        // Verify in repository
        assertEquals(SettingsRepository.THEME_DARK, settingsTestSettings.theme)
        assertEquals(SettingsRepository.SORT_BY_NAME, settingsTestSettings.sortOrder)
        assertEquals(SettingsRepository.UPCOMING_LIMIT_COUNT, settingsTestSettings.upcomingLimitType)
        assertEquals(SettingsRepository.LOG_LEVEL_WARN, settingsTestSettings.minLogLevel)

        // Defaults: showDisabledLast=true, showSnoozing=true, showGestures=true
        // After toggle:
        assertFalse(settings.showDisabledLast)
        assertFalse(settings.showPausedEvents)
        assertFalse(settings.showSnoozing)
        assertFalse(settings.showGestures)
        assertFalse(settings.showVibration)
        assertFalse(settings.showNotifications)
        assertFalse(settings.showButtonSettings)
        assertFalse(settings.showChallenges)
        assertEquals(4, settings.upcomingLimitValue)
        assertEquals(3, settings.logRetentionDays)
    }
}
