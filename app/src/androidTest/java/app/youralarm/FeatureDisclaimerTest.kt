package app.youralarm

import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.youralarm.data.SettingsRepository
import org.hamcrest.Matchers.allOf
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeatureDisclaimerTest {
    private lateinit var settings: SettingsRepository
    private var originalRegionAcceptance = false
    private var originalWebhookAcceptance = false

    @Before
    fun setUp() {
        settings = SettingsRepository(InstrumentationRegistry.getInstrumentation().targetContext)
        originalRegionAcceptance = settings.regionalHolidayDataDisclaimerAccepted
        originalWebhookAcceptance = settings.webhookDisclaimerAccepted
        settings.regionalHolidayDataDisclaimerAccepted = false
        settings.webhookDisclaimerAccepted = false
    }

    @After
    fun tearDown() {
        settings.regionalHolidayDataDisclaimerAccepted = originalRegionAcceptance
        settings.webhookDisclaimerAccepted = originalWebhookAcceptance
    }

    @Test
    fun webhookDisclaimerPrecedesFormAndPersistsAcceptance() {
        ActivityScenario.launch(WebhooksActivity::class.java).use {
            onView(withId(R.id.btnAddWebhook)).perform(click())
            onView(withText(R.string.webhook_disclaimer_message)).check(matches(isDisplayed()))
            onView(withId(R.id.editWebhookName)).check(doesNotExist())
            onView(withText(R.string.disclaimer_reject)).perform(click())
            assertFalse(settings.webhookDisclaimerAccepted)
            onView(withId(R.id.editWebhookName)).check(doesNotExist())

            onView(withId(R.id.btnAddWebhook)).perform(click())
            onView(withText(R.string.disclaimer_accept)).perform(click())
            assertTrue(settings.webhookDisclaimerAccepted)
            onView(withId(R.id.editWebhookName)).check(matches(isDisplayed()))
            onView(withText(android.R.string.cancel)).perform(click())
            onView(withId(R.id.btnAddWebhook)).perform(click())
            onView(withId(R.id.editWebhookName)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun regionDisclaimerPrecedesPickerAndRefresh() {
        ActivityScenario.launch(RegionsActivity::class.java).use {
            onView(withId(R.id.btnAddLocation)).perform(click())
            onView(withText(R.string.regional_holiday_data_disclaimer_message))
                .check(matches(isDisplayed()))
            onView(withId(R.id.spinnerCountry)).check(doesNotExist())
            onView(withText(R.string.disclaimer_reject)).perform(click())
            assertFalse(settings.regionalHolidayDataDisclaimerAccepted)

            onView(withId(R.id.btnRefreshData)).perform(click())
            onView(withText(R.string.regional_holiday_data_disclaimer_message))
                .check(matches(isDisplayed()))
            onView(withText(R.string.disclaimer_reject)).perform(click())
            assertFalse(settings.regionalHolidayDataDisclaimerAccepted)
            onView(withId(R.id.spinnerCountry)).check(doesNotExist())

            onView(withId(R.id.btnAddLocation)).perform(click())
            onView(withText(R.string.disclaimer_accept)).perform(click())
            assertTrue(settings.regionalHolidayDataDisclaimerAccepted)
        }
    }

    @Test
    fun onboardingRegionDisclaimerPrecedesPicker() {
        ActivityScenario.launch(OnboardingActivity::class.java).use {
            onView(withId(R.id.btnNext)).perform(click())
            onView(allOf(withId(R.id.btnAddRegion), isDisplayed())).perform(click())
            onView(withText(R.string.regional_holiday_data_disclaimer_message))
                .check(matches(isDisplayed()))
            onView(withId(R.id.spinnerCountry)).check(doesNotExist())
            onView(withText(R.string.disclaimer_reject)).perform(click())
            assertFalse(settings.regionalHolidayDataDisclaimerAccepted)
        }
    }
}
