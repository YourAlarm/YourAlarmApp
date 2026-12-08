package app.youralarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.os.UserManagerCompat
import kotlinx.coroutines.runBlocking

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return

        if (!UserManagerCompat.isUserUnlocked(context)) {
            AppLogger.w("BootReceiver", "User is locked; skipping alarm scheduling until device unlock")
            return
        }

        val pendingResult = goAsync()
        Thread {
            runBlocking {
                try {
                    val scheduled = AlarmScheduler(context).scheduleAll()
                    if (scheduled) {
                        AppLogger.i("BootReceiver", "Scheduled all alarms after boot/update")
                    } else {
                        AppLogger.w("BootReceiver", "Failed to schedule some alarms after boot/update - permission missing")
                    }
                    BridgeDayCheckReceiver.scheduleNextCheck(context)
                } catch (e: Exception) {
                    AppLogger.e("BootReceiver", "Failed to schedule alarms after boot/update", e)
                } finally {
                    pendingResult.finish()
                }
            }
        }.start()
    }
}
