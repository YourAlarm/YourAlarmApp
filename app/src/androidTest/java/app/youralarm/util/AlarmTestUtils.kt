package app.youralarm.util

import android.view.View
import android.widget.SeekBar
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isChecked
import androidx.test.espresso.matcher.ViewMatchers.isNotChecked
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withHint
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiSelector
import app.youralarm.R
import app.youralarm.data.Alarm
import app.youralarm.data.SettingsRepository
import app.youralarm.model.AlarmTestModel
import org.hamcrest.Matcher

object AlarmTestUtils {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    private fun clickFab() {
        try {
            onView(withId(R.id.fab)).perform(click())
        } catch (e: Exception) {
            val fab = device.findObject(UiSelector().resourceId("app.youralarm:id/fab"))
            if (fab.exists()) fab.click() else throw e
        }
        device.waitForIdle()
    }

    private fun clickFabRecurring() {
        try {
            onView(withId(R.id.fabRecurring)).perform(click())
        } catch (e: Exception) {
            val fab = device.findObject(UiSelector().resourceId("app.youralarm:id/fabRecurring"))
            if (fab.exists()) fab.click() else throw e
        }
        device.waitForIdle()
    }

    private fun clickFabOneTime() {
        try {
            onView(withId(R.id.fabOneTime)).perform(click())
        } catch (e: Exception) {
            val fab = device.findObject(UiSelector().resourceId("app.youralarm:id/fabOneTime"))
            if (fab.exists()) fab.click() else throw e
        }
        device.waitForIdle()
    }

    private fun clickFabCustomSchedule() {
        try {
            onView(withId(R.id.fabCustomSchedule)).perform(click())
        } catch (e: Exception) {
            val fab = device.findObject(UiSelector().resourceId("app.youralarm:id/fabCustomSchedule"))
            if (fab.exists()) fab.click() else throw e
        }
        device.waitForIdle()
    }

    private fun setMaterialTime(hour: Int, minute: Int) {
        device.waitForIdle()
        // Switch to text input mode if necessary
        val modeButton = device.findObject(UiSelector().resourceId("app.youralarm:id/material_timepicker_mode_button"))
        if (modeButton.exists()) {
            val desc = modeButton.contentDescription
            if (desc.contains("text input", ignoreCase = true)) {
                modeButton.click()
                device.waitForIdle()
            }
        }

        // Set hour
        val hourInput = device.findObject(UiSelector().resourceId("app.youralarm:id/material_hour_text_input"))
        val hourEditText = hourInput.getChild(UiSelector().className("android.widget.EditText"))
        if (hourEditText.exists()) {
            hourEditText.setText(hour.toString())
        } else {
            hourInput.click()
            device.waitForIdle()
            device.findObject(UiSelector().focused(true)).setText(hour.toString())
        }
        device.waitForIdle()

        // Set minute
        val minuteInput = device.findObject(UiSelector().resourceId("app.youralarm:id/material_minute_text_input"))
        val minuteEditText = minuteInput.getChild(UiSelector().className("android.widget.EditText"))
        if (minuteEditText.exists()) {
            minuteEditText.setText(minute.toString())
        } else {
            minuteInput.click()
            device.waitForIdle()
            device.findObject(UiSelector().focused(true)).setText(minute.toString())
        }
        device.waitForIdle()

        // Click OK
        val okButton = device.findObject(UiSelector().resourceId("app.youralarm:id/material_timepicker_ok_button"))
        if (okButton.exists()) {
            okButton.click()
        } else {
            val okText = device.findObject(UiSelector().text("OK"))
            if (okText.exists()) okText.click()
        }
        device.waitForIdle()
    }

    private fun setMaterialDate(year: Int, month: Int, day: Int) {
        device.waitForIdle()
        // Switch to text input mode if necessary
        val modeButton = device.findObject(UiSelector().resourceId("app.youralarm:id/mtrl_picker_header_toggle"))
        if (modeButton.exists()) {
            val desc = modeButton.contentDescription
            if (desc.contains("text input", ignoreCase = true)) {
                modeButton.click()
                device.waitForIdle()
            }
        }

        // Set date
        val dateInput = device.findObject(UiSelector().resourceId("app.youralarm:id/mtrl_picker_text_input_date"))
        val dateEditText = dateInput.getChild(UiSelector().className("android.widget.EditText"))
        val dateString = String.format("%02d/%02d/%04d", month, day, year)
        if (dateEditText.exists()) {
            dateEditText.setText(dateString)
        } else {
            val directEditText = device.findObject(UiSelector().resourceId("app.youralarm:id/mtrl_picker_edit_text_date"))
            if (directEditText.exists()) {
                directEditText.setText(dateString)
            } else {
                // If we clicked the toggle, the field should be focused
                val focused = device.findObject(UiSelector().focused(true))
                if (focused.exists()) {
                    focused.setText(dateString)
                }
            }
        }
        device.waitForIdle()

        // Click OK
        val okButton = device.findObject(UiSelector().resourceId("app.youralarm:id/confirm_button"))
        if (okButton.exists()) {
            okButton.click()
        } else {
            val okText = device.findObject(UiSelector().text("OK"))
            if (okText.exists()) okText.click()
        }
        device.waitForIdle()
    }

    private fun setToggle(id: Int, value: Boolean) {
        onView(withId(id)).perform(scrollTo())
        val matcher = if (value) isChecked() else isNotChecked()
        try {
            onView(withId(id)).check(matches(matcher))
        } catch (_: Throwable) {
            onView(withId(id)).perform(click())
        }
    }

    private fun setSpinnerSelection(id: Int, position: Int) {
        onView(withId(id)).perform(scrollTo(), click())
        device.waitForIdle()
        val listView = device.findObject(UiSelector().className("android.widget.ListView"))
        if (listView.exists()) {
            listView.getChild(UiSelector().index(position)).click()
        }
        device.waitForIdle()
    }

    private fun setSeekBarProgress(id: Int, progress: Int) {
        onView(withId(id)).perform(scrollTo(), object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(SeekBar::class.java)
            override fun getDescription(): String = "Set SeekBar progress to $progress"
            override fun perform(uiController: UiController, view: View) {
                (view as SeekBar).progress = progress
            }
        })
    }

    fun createAlarm(model: AlarmTestModel) {
        clickFab()

        when (model.type) {
            Alarm.TYPE_RECURRING -> {
                clickFabRecurring()
            }
            Alarm.TYPE_ONETIME -> {
                clickFabOneTime()
            }
            Alarm.TYPE_CUSTOM_SCHEDULE -> {
                clickFabCustomSchedule()
            }
            else -> {
                throw IllegalArgumentException("No valid alarm type provided.")
            }
        }

        // Set Name
        if (model.name != null) {
            onView(withId(R.id.editAlarmNameIcon)).perform(click())
            onView(withId(R.id.editAlarmName)).perform(replaceText(model.name!!), closeSoftKeyboard())
        }

        // Set Time
        if (model.time != null) {
            onView(withId(R.id.textAlarmTime)).perform(click())
            setMaterialTime(model.time!!.first, model.time!!.second)
        }

        // Set same time every day
        if (model.sameTimeEveryDay != null) {
            setToggle(R.id.switchSameTimeEveryDay, model.sameTimeEveryDay!!)
        }

        // Set days
        if (model.recurringMonday != null) setToggle(R.id.cbMonday, model.recurringMonday!!)
        if (model.recurringTuesday != null) setToggle(R.id.cbTuesday, model.recurringTuesday!!)
        if (model.recurringWednesday != null) setToggle(R.id.cbWednesday, model.recurringWednesday!!)
        if (model.recurringThursday != null) setToggle(R.id.cbThursday, model.recurringThursday!!)
        if (model.recurringFriday != null) setToggle(R.id.cbFriday, model.recurringFriday!!)
        if (model.recurringSaturday != null) setToggle(R.id.cbSaturday, model.recurringSaturday!!)
        if (model.recurringSunday != null) setToggle(R.id.cbSunday, model.recurringSunday!!)

        // Set one-time date
        if (model.oneTimeDate != null) {
            onView(withId(R.id.textAlarmDate)).perform(click())
            setMaterialDate(model.oneTimeDate!!.year, model.oneTimeDate!!.monthValue, model.oneTimeDate!!.dayOfMonth)
        }

        // Set custom-schedule start date
        if (model.customScheduleStartDate != null) {
            onView(withId(R.id.textCustomScheduleStartDate)).perform(scrollTo(), click())
            setMaterialDate(model.customScheduleStartDate!!.year, model.customScheduleStartDate!!.monthValue, model.customScheduleStartDate!!.dayOfMonth)
        }

        // Set custom-schedule days
        if (model.customScheduleDays != null) {
            onView(withId(R.id.editCustomScheduleDays)).perform(scrollTo(), replaceText(model.customScheduleDays!!.toString()), closeSoftKeyboard())
        }

        // Max ring duration
        if (model.useMaxRingDuration != null) {
            setToggle(R.id.switchMaxRingDuration, model.useMaxRingDuration!!)
        }
        if (model.maxRingDurationMinutes != null) {
            onView(withId(R.id.editMaxRingDurationMinutes)).perform(scrollTo(), replaceText(model.maxRingDurationMinutes!!.toString()), closeSoftKeyboard())
        }

        // Audio picker
        if (model.soundUri != null) {
            onView(withId(R.id.btnPickAudio)).perform(scrollTo(), click())
            onView(withId(R.id.btnSetSoundUrlDialog)).perform(click())
            if (!SettingsRepository(
                    InstrumentationRegistry.getInstrumentation().targetContext
                ).onlineAudioDisclaimerAccepted
            ) {
                onView(withText(R.string.disclaimer_accept)).perform(click())
            }
            onView(withHint(R.string.sound_url_hint)).perform(replaceText(model.soundUri!!), closeSoftKeyboard())
            onView(withText(android.R.string.ok)).perform(click())
            
            if (model.shuffleAudioAfterSnooze != null) {
                val matcher = if (model.shuffleAudioAfterSnooze!!) isChecked() else isNotChecked()
                try {
                    onView(withId(R.id.cbShuffleAfterSnooze)).inRoot(isDialog()).check(matches(matcher))
                } catch (_: Exception) {
                    onView(withId(R.id.cbShuffleAfterSnooze)).inRoot(isDialog()).perform(click())
                }
            }

            onView(withText(android.R.string.ok)).perform(click())
        }

        // Play sound
        if (model.playSound != null) {
            setToggle(R.id.switchPlaySound, model.playSound!!)
        }

        // Volume
        if (model.volume != null) {
            setSeekBarProgress(R.id.seekBarVolume, model.volume!!)
        }

        // Fade in
        if (model.fadeInSeconds != null) {
            setToggle(R.id.switchFadeInSound, model.fadeInSeconds!! > 0)
            if (model.fadeInSeconds!! > 0) {
                onView(withId(R.id.editFadeInSoundSeconds)).perform(scrollTo(), replaceText(model.fadeInSeconds!!.toString()), closeSoftKeyboard())
            }
        }

        // Vibrate
        if (model.vibrate != null) {
            setToggle(R.id.switchVibrate, model.vibrate!!)
        }
        if (model.fadeInVibrationSeconds != null) {
            setToggle(R.id.switchVibrateFadeIn, model.fadeInVibrationSeconds!! > 0)
            if (model.fadeInVibrationSeconds!! > 0) {
                onView(withId(R.id.editFadeInVibrationSeconds)).perform(scrollTo(), replaceText(model.fadeInVibrationSeconds!!.toString()), closeSoftKeyboard())
            }
        }

        // Snooze
        if (model.snoozeEnabled != null) {
            setToggle(R.id.switchSnoozeEnabled, model.snoozeEnabled!!)
        }
        if (model.snoozeMinutes != null) {
            onView(withId(R.id.editSnoozeMinutes)).perform(scrollTo(), replaceText(model.snoozeMinutes!!.toString()), closeSoftKeyboard())
        }
        if (model.limitSnoozeCount != null) {
            setToggle(R.id.switchLimitSnoozeCount, model.limitSnoozeCount!!)
        }
        if (model.maxSnoozeCount != null) {
            onView(withId(R.id.editMaxSnoozeCount)).perform(scrollTo(), replaceText(model.maxSnoozeCount!!.toString()), closeSoftKeyboard())
        }

        // Gestures
        if (model.shakeAction != null) {
            setToggle(R.id.switchShakeGesture, true)
            val pos = if (model.shakeAction!!.contains("snooze", ignoreCase = true)) 1 else 0
            setSpinnerSelection(R.id.spinnerShakeAction, pos)
        }
        if (model.shakeCount != null) {
            onView(withId(R.id.editShakeCount)).perform(scrollTo(), replaceText(model.shakeCount!!.toString()), closeSoftKeyboard())
        }
        if (model.flipAction != null) {
            setToggle(R.id.switchFlipGesture, true)
            val pos = if (model.flipAction!!.contains("snooze", ignoreCase = true)) 1 else 0
            setSpinnerSelection(R.id.spinnerFlipAction, pos)
        }

        // Pre-alarm
        if (model.enablePreAlarmNotification != null) {
            setToggle(R.id.switchEnablePreAlarmNotification, model.enablePreAlarmNotification!!)
        }
        if (model.preAlarmMinutes != null) {
            onView(withId(R.id.editPreAlarmMinutes)).perform(scrollTo(), replaceText(model.preAlarmMinutes!!.toString()), closeSoftKeyboard())
        }

        // Buttons
        if (model.stopButtonSize != null) {
            setSpinnerSelection(R.id.spinnerStopButtonSize, model.stopButtonSize!!)
        }
        if (model.snoozeButtonSize != null) {
            setSpinnerSelection(R.id.spinnerSnoozeButtonSize, model.snoozeButtonSize!!)
        }
        if (model.stopButtonAtTop != null) {
            setSpinnerSelection(R.id.spinnerStopButtonPosition, if (model.stopButtonAtTop!!) 0 else 1)
        }

        // Challenges
        if (model.challengeStop != null) {
            setToggle(R.id.switchChallengeStop, model.challengeStop!!)
            if (model.challengeStop!! && model.selectedChallengesStop != null) {
                val selected = model.selectedChallengesStop!!.split(",").map { it.trim() }
                setToggle(R.id.chipChallengeStopMath, selected.contains("math"))
                setToggle(R.id.chipChallengeStopMemory, selected.contains("memory"))
                setToggle(R.id.chipChallengeStopTyping, selected.contains("typing"))
            }
        }
        if (model.challengeSnooze != null) {
            setToggle(R.id.switchChallengeSnooze, model.challengeSnooze!!)
            if (model.challengeSnooze!! && model.selectedChallengesSnooze != null) {
                val selected = model.selectedChallengesSnooze!!.split(",").map { it.trim() }
                setToggle(R.id.chipChallengeSnoozeMath, selected.contains("math"))
                setToggle(R.id.chipChallengeSnoozeMemory, selected.contains("memory"))
                setToggle(R.id.chipChallengeSnoozeTyping, selected.contains("typing"))
            }
            if (model.challengeSnoozeNth != null) {
                onView(withId(R.id.editChallengeSnoozeNth)).perform(scrollTo(), replaceText(model.challengeSnoozeNth!!.toString()), closeSoftKeyboard())
            }
        }

        // Bridge Day
        if (model.useBridgeDayCheck != null) {
            setToggle(R.id.switchBridgeDayCheck, model.useBridgeDayCheck!!)
            if (model.useBridgeDayCheck!! && model.bridgeDayReminderHour != null && model.bridgeDayReminderMinute != null) {
                onView(withId(R.id.textBridgeDayReminderTime)).perform(scrollTo(), click())
                setMaterialTime(model.bridgeDayReminderHour!!, model.bridgeDayReminderMinute!!)
            }
        }

        // Save alarm
        onView(withId(R.id.fabSave)).perform(click())
        device.waitForIdle()

        // Return to main view
        onView(withContentDescription("Navigate up")).perform(click())
        device.waitForIdle()
    }
}
