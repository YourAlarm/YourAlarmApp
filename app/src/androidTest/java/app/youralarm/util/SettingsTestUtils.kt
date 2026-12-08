package app.youralarm.util

import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.openActionBarOverflowOrOptionsMenu
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiSelector
import app.youralarm.R
import app.youralarm.data.SettingsRepository
import app.youralarm.model.SettingsTestModel

object SettingsTestUtils {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    fun applySettings(model: SettingsTestModel) {
        openSettings()

        // Theme
        if (model.theme != null) {
            val themeId = when (model.theme) {
                SettingsRepository.THEME_LIGHT -> R.id.btnThemeLight
                SettingsRepository.THEME_DARK -> R.id.btnThemeDark
                else -> R.id.btnThemeSystem
            }
            onView(withId(themeId)).perform(scrollTo(), click())
        }

        // Sort Order
        if (model.sortOrder != null) {
            val sortId = when (model.sortOrder) {
                SettingsRepository.SORT_BY_NAME -> R.id.btnSortByName
                else -> R.id.btnSortByNextEvent
            }
            onView(withId(sortId)).perform(scrollTo(), click())
        }

        // Switches
        if (model.showDisabledLast != null) setToggle(R.id.switchShowDisabledLast, model.showDisabledLast!!)
        if (model.showPausedEvents != null) setToggle(R.id.switchShowPausedEvents, model.showPausedEvents!!)

        // Upcoming events limit
        if (model.upcomingLimitType != null) {
            val limitId = if (model.upcomingLimitType == SettingsRepository.UPCOMING_LIMIT_COUNT) R.id.btnLimitCount else R.id.btnLimitMonths
            onView(withId(limitId)).perform(scrollTo(), click())
        }
        if (model.upcomingLimitValue != null) {
            onView(withId(R.id.editUpcomingLimitValue)).perform(scrollTo(), replaceText(model.upcomingLimitValue!!.toString()), closeSoftKeyboard())
        }

        if (model.showSnoozing != null) {
            setToggleWithDialog(R.id.switchShowSnoozing, model.showSnoozing!!)
            TestUtils.handleConfirmationDialogs(device, true)
        }
        if (model.showGestures != null) {
            setToggleWithDialog(R.id.switchShowGestures, model.showGestures!!)
            TestUtils.handleConfirmationDialogs(device, true)
        }
        if (model.showVibration != null) {
            setToggleWithDialog(R.id.switchShowVibration, model.showVibration!!)
            TestUtils.handleConfirmationDialogs(device, true)
        }
        if (model.showNotifications != null) {
            setToggleWithDialog(R.id.switchShowNotifications, model.showNotifications!!)
            TestUtils.handleConfirmationDialogs(device, true)
        }
        if (model.showButtonSettings != null) {
            setToggleWithDialog(R.id.switchShowButtonSettings, model.showButtonSettings!!)
            TestUtils.handleConfirmationDialogs(device, true)
        }
        if (model.showChallenges != null) {
            setToggleWithDialog(R.id.switchShowChallenges, model.showChallenges!!)
            TestUtils.handleConfirmationDialogs(device, true)
        }

        // Logging
        if (model.minLogLevel != null) {
            val logId = when (model.minLogLevel) {
                SettingsRepository.LOG_LEVEL_DEBUG -> R.id.btnLogLevelDebug
                SettingsRepository.LOG_LEVEL_WARN -> R.id.btnLogLevelWarn
                SettingsRepository.LOG_LEVEL_ERROR -> R.id.btnLogLevelError
                else -> R.id.btnLogLevelInfo
            }
            onView(withId(logId)).perform(scrollTo(), click())
        }
        if (model.logRetentionDays != null) {
            onView(withId(R.id.editLogRetention)).perform(scrollTo(), replaceText(model.logRetentionDays!!.toString()), closeSoftKeyboard())
        }

        saveAndReturn()
    }

    private fun openSettings() {
        openActionBarOverflowOrOptionsMenu(InstrumentationRegistry.getInstrumentation().targetContext)
        onView(withText(R.string.settings)).perform(click())
        device.waitForIdle()
    }

    private fun setToggle(id: Int, value: Boolean) {
        onView(withId(id)).perform(scrollTo())
        val entryName = context.resources.getResourceEntryName(id)
        val view = device.findObject(UiSelector().resourceId("app.youralarm:id/$entryName"))
        if (view.exists() && view.isChecked != value) {
            onView(withId(id)).perform(click())
        }
    }

    private fun setToggleWithDialog(id: Int, value: Boolean) {
        onView(withId(id)).perform(scrollTo())
        val entryName = context.resources.getResourceEntryName(id)
        val view = device.findObject(UiSelector().resourceId("app.youralarm:id/$entryName"))
        if (view.exists() && view.isChecked != value) {
            onView(withId(id)).perform(click())
            device.waitForIdle()
            // If turning off, a confirmation dialog might appear
            if (!value) {
                val okButton = device.findObject(UiSelector().text(context.getString(R.string.apply_changes)))
                if (okButton.exists()) {
                    okButton.click()
                    device.waitForIdle()
                }
            }
        }
    }

    private fun saveAndReturn() {
        // Save if FAB is visible
        val fab = device.findObject(UiSelector().resourceId("app.youralarm:id/fabSave"))
        if (fab.exists()) {
            fab.click()
            device.waitForIdle()
        }

        // Navigate back
        onView(withContentDescription("Navigate up")).perform(click())
        device.waitForIdle()
    }
}
