package app.youralarm

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.runBlocking

/**
 * Handles post-restore logic. 
 * 
 * We rely on Android's "Auto Backup" (Full-Data Backup) to handle the actual file 
 * transfer of the Room database and SharedPreferences, as configured in 
 * data_extraction_rules.xml.
 */
class AlarmBackupAgent : BackupAgent() {

    // These are for Key-Value backup, which we aren't using for primary data, 
    // but they must be implemented when extending BackupAgent.
    override fun onBackup(
        oldState: ParcelFileDescriptor?,
        data: BackupDataOutput?,
        newState: ParcelFileDescriptor?
    ) {
        // No-op: handled by Auto Backup
    }

    override fun onRestore(
        data: BackupDataInput?,
        appVersionCode: Int,
        newState: ParcelFileDescriptor?
    ) {
        // No-op: handled by Auto Backup
    }

    override fun onRestoreFinished() {
        super.onRestoreFinished()
        // This is called AFTER the Auto Backup system has finished 
        // restoring the Room DB files and SharedPreferences.
        runBlocking {
            val scheduled = AlarmScheduler(this@AlarmBackupAgent).scheduleAll()
            if (scheduled) {
                AppLogger.i("AlarmBackupAgent", "Scheduled all alarms after restore")
            } else {
                AppLogger.w("AlarmBackupAgent", "Failed to schedule some alarms after restore - permission missing")
            }
            BridgeDayCheckReceiver.scheduleNextCheck(this@AlarmBackupAgent)
            SystemNotificationManager.checkAndNotifyInaccessibleAlarms(this@AlarmBackupAgent)
        }
    }
}
