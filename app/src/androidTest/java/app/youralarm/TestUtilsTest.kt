package app.youralarm

import android.Manifest
import android.app.AlarmManager
import android.content.pm.PackageManager
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import app.youralarm.util.TestUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class TestUtilsTest {
    @Test
    fun exactAlarmPermissionIsGranted() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(
            PackageManager.PERMISSION_GRANTED,
            context.checkSelfPermission(Manifest.permission.USE_EXACT_ALARM)
        )
        assertTrue(context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms())
    }

    @Test
    fun wipeAllData_keepsTemporaryDirectoryAndLaunchesMainScreen() {
        TestUtils.wipeAllData()

        val tempFile = File.createTempFile("test", ".tmp")
        try {
            assertTrue(tempFile.exists())
        } finally {
            tempFile.delete()
        }

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        TestUtils.launchApp(device)
        onView(withId(R.id.fab)).check(matches(isDisplayed()))
    }
}
