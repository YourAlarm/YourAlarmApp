package app.youralarm

import android.content.Context
import android.graphics.Color
import androidx.core.graphics.toColorInt

object WidgetPrefs {
    private const val PREFS_NAME = "app.your-alarm.WidgetPrefs"
    private const val PREF_PREFIX_KEY = "appwidget_"

    private const val KEY_BG_COLOR = "bg_color"
    private const val KEY_BG_OPACITY = "bg_opacity"
    private const val KEY_TEXT_COLOR = "text_color"
    private const val KEY_TEXT_SIZE = "text_size"
    private const val KEY_TEXT_OPACITY = "text_opacity"
    private const val KEY_USE_VISIBILITY_THRESHOLD = "use_visibility_threshold"
    private const val KEY_VISIBILITY_HOURS = "visibility_hours"
    private const val KEY_ALARM_ID =
        "alarm_id" // -1 for "next alarm", -2 for "next recurring", -3 for "next onetime"
    private const val KEY_SHOW_ALARM_NAME = "show_alarm_name"

    const val ALARM_ID_NEXT_ANY = -1L
    const val ALARM_ID_NEXT_RECURRING = -2L
    const val ALARM_ID_NEXT_ONETIME = -3L

    fun saveWidgetPrefs(
        context: Context,
        appWidgetId: Int,
        bgColor: Int,
        bgOpacity: Int,
        textColor: Int,
        textSize: Int,
        textOpacity: Int,
        useVisibilityThreshold: Boolean,
        visibilityHours: Int,
        alarmId: Long,
        showAlarmName: Boolean
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().apply {
            putInt(PREF_PREFIX_KEY + appWidgetId + KEY_BG_COLOR, bgColor)
            putInt(PREF_PREFIX_KEY + appWidgetId + KEY_BG_OPACITY, bgOpacity)
            putInt(PREF_PREFIX_KEY + appWidgetId + KEY_TEXT_COLOR, textColor)
            putInt(PREF_PREFIX_KEY + appWidgetId + KEY_TEXT_SIZE, textSize)
            putInt(PREF_PREFIX_KEY + appWidgetId + KEY_TEXT_OPACITY, textOpacity)
            putBoolean(
                PREF_PREFIX_KEY + appWidgetId + KEY_USE_VISIBILITY_THRESHOLD,
                useVisibilityThreshold
            )
            putInt(PREF_PREFIX_KEY + appWidgetId + KEY_VISIBILITY_HOURS, visibilityHours)
            putLong(PREF_PREFIX_KEY + appWidgetId + KEY_ALARM_ID, alarmId)
            putBoolean(PREF_PREFIX_KEY + appWidgetId + KEY_SHOW_ALARM_NAME, showAlarmName)
            apply()
        }
    }

    fun getBgColor(context: Context, appWidgetId: Int): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(PREF_PREFIX_KEY + appWidgetId + KEY_BG_COLOR, "#1A1A2E".toColorInt())

    fun getBgOpacity(context: Context, appWidgetId: Int): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(PREF_PREFIX_KEY + appWidgetId + KEY_BG_OPACITY, 170) // ~66%

    fun getTextColor(context: Context, appWidgetId: Int): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(PREF_PREFIX_KEY + appWidgetId + KEY_TEXT_COLOR, Color.WHITE)

    fun getTextSize(context: Context, appWidgetId: Int): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(PREF_PREFIX_KEY + appWidgetId + KEY_TEXT_SIZE, 16)

    fun getTextOpacity(context: Context, appWidgetId: Int): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(PREF_PREFIX_KEY + appWidgetId + KEY_TEXT_OPACITY, 255)

    fun getUseVisibilityThreshold(context: Context, appWidgetId: Int): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_PREFIX_KEY + appWidgetId + KEY_USE_VISIBILITY_THRESHOLD, true)

    fun getVisibilityHours(context: Context, appWidgetId: Int): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(PREF_PREFIX_KEY + appWidgetId + KEY_VISIBILITY_HOURS, 24)

    fun getAlarmId(context: Context, appWidgetId: Int): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(PREF_PREFIX_KEY + appWidgetId + KEY_ALARM_ID, -1L)

    fun getShowAlarmName(context: Context, appWidgetId: Int): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_PREFIX_KEY + appWidgetId + KEY_SHOW_ALARM_NAME, false)

    fun hasWidgetPrefs(context: Context, appWidgetId: Int): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .contains(PREF_PREFIX_KEY + appWidgetId + KEY_ALARM_ID)

    fun deleteWidgetPrefs(context: Context, appWidgetId: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().apply {
            remove(PREF_PREFIX_KEY + appWidgetId + KEY_BG_COLOR)
            remove(PREF_PREFIX_KEY + appWidgetId + KEY_BG_OPACITY)
            remove(PREF_PREFIX_KEY + appWidgetId + KEY_TEXT_COLOR)
            remove(PREF_PREFIX_KEY + appWidgetId + KEY_TEXT_SIZE)
            remove(PREF_PREFIX_KEY + appWidgetId + KEY_TEXT_OPACITY)
            remove(PREF_PREFIX_KEY + appWidgetId + KEY_USE_VISIBILITY_THRESHOLD)
            remove(PREF_PREFIX_KEY + appWidgetId + KEY_VISIBILITY_HOURS)
            remove(PREF_PREFIX_KEY + appWidgetId + KEY_ALARM_ID)
            remove(PREF_PREFIX_KEY + appWidgetId + KEY_SHOW_ALARM_NAME)
            apply()
        }
    }
}
