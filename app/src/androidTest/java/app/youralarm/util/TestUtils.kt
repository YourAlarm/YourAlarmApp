package app.youralarm.util

import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.os.LocaleList
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiSelector
import androidx.test.uiautomator.Until
import app.youralarm.data.AppDatabase
import app.youralarm.data.SettingsRepository
import java.io.File
import java.util.regex.Pattern

object TestUtils {
    private const val TAG = "TestUtils"

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    fun wipeAllData() {
        val context = instrumentation.targetContext
        Log.d(TAG, "Wiping all app data (cache, files, databases, prefs)")

        // 1. Close database connections
        AppDatabase.destroyInstance()

        // 2. Delete data directories
        context.cacheDir.deleteRecursively()
        context.cacheDir.mkdirs()
        context.externalCacheDir?.deleteRecursively()
        context.filesDir.deleteRecursively()

        val databaseDir = File(context.applicationInfo.dataDir, "databases")
        if (databaseDir.exists()) {
            databaseDir.deleteRecursively()
        }

        val sharedPrefsDir = File(context.applicationInfo.dataDir, "shared_prefs")
        if (sharedPrefsDir.exists()) {
            sharedPrefsDir.deleteRecursively()
        }

        forceOnboardingCompleted()
        SettingsRepository(context).disclaimerAccepted = true
    }

    fun launchApp(device: UiDevice) {
        val context = instrumentation.targetContext

        Log.d(TAG, "Closing app UI via Home button")
        device.pressHome()
        device.waitForIdle()

        val localeManager =
            context.getSystemService(LocaleManager::class.java)

        localeManager.applicationLocales =
            LocaleList.forLanguageTags("en-US")

        val packageName = context.packageName
        try {
            device.executeShellCommand("appops set $packageName SCHEDULE_EXACT_ALARM allow")
            device.executeShellCommand("pm grant $packageName android.permission.POST_NOTIFICATIONS")
            Log.d(TAG, "Granted alarm and notification permissions via adb")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to grant alarm/notification permissions via adb", e)
        }

        Log.d(TAG, "Launching app")
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)

        device.waitForIdle()
        Thread.sleep(2000) // Warm up Espresso
        handlePermissionDialogs(device)
        skipOnboardingIfVisible(device)
        device.waitForIdle()
    }

    fun handlePermissionDialogs(device: UiDevice) {
        Log.d(TAG, "Checking for permission dialogs")
        repeat(3) {
            val allowButton = device.findObject(UiSelector().textMatches("(?i)Allow|Zulassen|While using the app|Nur dieses Mal|Beim Verwenden der App zulassen|Grant permission|Berechtigung erteilen"))
            if (allowButton.exists()) {
                Log.d(TAG, "Clicking permission button: ${allowButton.text}")
                allowButton.click()
                device.waitForIdle()
            } else {
                val warningButton = device.findObject(UiSelector().textMatches("(?i)OK|Cancel|Abbrechen|Dismiss"))
                if (warningButton.exists() && warningButton.className.contains("Button")) {
                    Log.d(TAG, "Dismissing warning/permission dialog button: ${warningButton.text}")
                    warningButton.click()
                    device.waitForIdle()
                } else {
                    return
                }
            }
        }
    }

    fun skipOnboardingIfVisible(device: UiDevice) {
        Log.d(TAG, "Checking for onboarding")
        // Wait for the app to be in foreground
        device.wait(Until.hasObject(By.pkg("app.youralarm")), 5000)

        for (i in 1..5) {
            // Try to find skip button by ID or text
            val skipButton = device.findObject(By.res("app.youralarm", "btnSkip"))
                ?: device.findObject(By.text(Pattern.compile("(?i)SKIP")))

            if (skipButton != null) {
                Log.d(TAG, "Clicking skip onboarding button")
                skipButton.click()
                device.waitForIdle()
                Thread.sleep(1000)
            } else {
                Log.d(TAG, "Skip button not found, retry $i")
                Thread.sleep(500)
            }
        }
    }

    fun handleConfirmationDialogs(device: UiDevice, confirm: Boolean) {
        Log.d(TAG, "Checking for confirmation dialogs")
        var regex = "(?i)Apply|OK|Yes"
        if (!confirm) regex = "(?i)Cancel"
        val button = device.findObject(UiSelector().textMatches(regex))
        if (button.exists()) {
            Log.d(TAG, "Clicking confirmation dialog button: ${button.text}")
            button.click()
            device.waitForIdle()
        }
    }

    fun forceOnboardingCompleted() {
        Log.d(TAG, "Forcing onboarding completed")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("onboarding_completed", true).commit()

        // Also use the repository for safety
        SettingsRepository(context).onboardingCompleted = true
    }
}