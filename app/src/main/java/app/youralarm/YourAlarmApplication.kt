package app.youralarm

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import app.youralarm.data.SettingsRepository

class YourAlarmApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val settings = SettingsRepository(this)
        applyTheme(settings.theme)

        val minLevel = when (settings.minLogLevel) {
            SettingsRepository.LOG_LEVEL_DEBUG -> AppLogger.Level.DEBUG
            SettingsRepository.LOG_LEVEL_INFO -> AppLogger.Level.INFO
            SettingsRepository.LOG_LEVEL_WARN -> AppLogger.Level.WARN
            SettingsRepository.LOG_LEVEL_ERROR -> AppLogger.Level.ERROR
            else -> AppLogger.Level.INFO
        }
        AppLogger.init(this, minLevel, settings.logRetentionDays)
        SystemNotificationManager.createNotificationChannels(this)
    }

    companion object {
        fun applyTheme(theme: Int) {
            when (theme) {
                SettingsRepository.THEME_LIGHT -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
                SettingsRepository.THEME_DARK -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                else -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
            }
        }
    }
}
