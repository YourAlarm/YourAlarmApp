package app.youralarm.model

data class SettingsTestModel(
    var theme: Int? = null,
    var sortOrder: Int? = null,
    var showDisabledLast: Boolean? = null,
    var showPausedEvents: Boolean? = null,
    var upcomingLimitType: Int? = null,
    var upcomingLimitValue: Int? = null,
    var showSnoozing: Boolean? = null,
    var showGestures: Boolean? = null,
    var showVibration: Boolean? = null,
    var showNotifications: Boolean? = null,
    var showButtonSettings: Boolean? = null,
    var showChallenges: Boolean? = null,
    var minLogLevel: Int? = null,
    var logRetentionDays: Int? = null
)
