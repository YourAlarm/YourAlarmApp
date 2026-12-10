package app.youralarm.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.onStart

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    val updates: Flow<Unit> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            trySend(Unit)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.onStart { emit(Unit) }

    companion object {
        const val THEME_SYSTEM = 0
        const val THEME_LIGHT = 1
        const val THEME_DARK = 2

        const val SORT_BY_NEXT_EVENT = 0
        const val SORT_BY_NAME = 1

        const val UPCOMING_LIMIT_MONTHS = 0
        const val UPCOMING_LIMIT_COUNT = 1

        const val LOG_LEVEL_DEBUG = 0
        const val LOG_LEVEL_INFO = 1
        const val LOG_LEVEL_WARN = 2
        const val LOG_LEVEL_ERROR = 3
    }

    var theme: Int
        get() = prefs.getInt("theme", THEME_SYSTEM)
        set(value) = prefs.edit { putInt("theme", value) }

    var sortOrder: Int
        get() = prefs.getInt("sort_order", SORT_BY_NEXT_EVENT)
        set(value) = prefs.edit { putInt("sort_order", value) }

    var showDisabledLast: Boolean
        get() = prefs.getBoolean("show_disabled_last", true)
        set(value) = prefs.edit { putBoolean("show_disabled_last", value) }

    var showSnoozing: Boolean
        get() = prefs.getBoolean("show_snoozing", true)
        set(value) = prefs.edit { putBoolean("show_snoozing", value) }

    var showGestures: Boolean
        get() = prefs.getBoolean("show_gestures", true)
        set(value) = prefs.edit { putBoolean("show_gestures", value) }

    var showVibration: Boolean
        get() = prefs.getBoolean("show_vibration", true)
        set(value) = prefs.edit { putBoolean("show_vibration", value) }

    var showNotifications: Boolean
        get() = prefs.getBoolean("show_notifications", true)
        set(value) = prefs.edit { putBoolean("show_notifications", value) }

    var showButtonSettings: Boolean
        get() = prefs.getBoolean("show_button_settings", true)
        set(value) = prefs.edit { putBoolean("show_button_settings", value) }

    var showChallenges: Boolean
        get() = prefs.getBoolean("show_challenges", true)
        set(value) = prefs.edit { putBoolean("show_challenges", value) }

    var showPausedEvents: Boolean
        get() = prefs.getBoolean("show_paused_events", true)
        set(value) = prefs.edit { putBoolean("show_paused_events", value) }

    var upcomingLimitType: Int
        get() = prefs.getInt("upcoming_limit_type", UPCOMING_LIMIT_MONTHS)
        set(value) = prefs.edit { putInt("upcoming_limit_type", value) }

    var upcomingLimitValue: Int
        get() = prefs.getInt("upcoming_limit_value", 3)
        set(value) = prefs.edit { putInt("upcoming_limit_value", value) }

    var minLogLevel: Int
        get() = prefs.getInt("min_log_level", LOG_LEVEL_INFO)
        set(value) = prefs.edit { putInt("min_log_level", value) }

    var logRetentionDays: Int
        get() = prefs.getInt("log_retention_days", 7)
        set(value) = prefs.edit { putInt("log_retention_days", value) }

    var onboardingCompleted: Boolean
        get() = prefs.getBoolean("onboarding_completed", false)
        set(value) = prefs.edit { putBoolean("onboarding_completed", value) }

    var disclaimerAccepted: Boolean
        get() = prefs.getBoolean("disclaimer_accepted", false)
        set(value) = prefs.edit { putBoolean("disclaimer_accepted", value) }

    var regionalHolidayDataDisclaimerAccepted: Boolean
        get() = prefs.getBoolean("regional_holiday_data_disclaimer_accepted", false)
        set(value) = prefs.edit { putBoolean("regional_holiday_data_disclaimer_accepted", value) }

    var webhookDisclaimerAccepted: Boolean
        get() = prefs.getBoolean("webhook_disclaimer_accepted", false)
        set(value) = prefs.edit { putBoolean("webhook_disclaimer_accepted", value) }

    var onlineAudioDisclaimerAccepted: Boolean
        get() = prefs.getBoolean("online_audio_disclaimer_accepted", false)
        set(value) = prefs.edit { putBoolean("online_audio_disclaimer_accepted", value) }
}
