package app.youralarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.youralarm.data.AppDatabase
import app.youralarm.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object SystemNotificationManager {
    private const val ADMIN_CHANNEL_ID = "system_alerts"
    private const val INACCESSIBLE_AUDIO_NOTIFICATION_ID = 1001

    fun createAdminChannel(context: Context) {
        val channel = NotificationChannel(
            ADMIN_CHANNEL_ID,
            context.getString(R.string.admin_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.admin_channel_description)
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)
    }

    fun createNotificationChannels(context: Context) {
        createAdminChannel(context)
    }

    suspend fun checkAndNotifyInaccessibleAlarms(context: Context) {
        val db = AppDatabase.getInstance(context)
        val hasInaccessible = withContext(Dispatchers.IO) {
            db.alarmDao().getAllAlarmsList().any { alarm ->
                alarm.playSound && alarm.soundUri.isNotBlank() && !FileUtils.isUriAccessible(
                    context,
                    alarm.soundUri
                )
            }
        }

        if (hasInaccessible) {
            showInaccessibleAudioNotification(context)
        }
    }

    private fun showInaccessibleAudioNotification(context: Context) {
        createAdminChannel(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, ADMIN_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_music_note_off)
            .setContentTitle(context.getString(R.string.inaccessible_audio_warning_title))
            .setContentText(context.getString(R.string.inaccessible_audio_warning_message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        try {
            NotificationManagerCompat.from(context).notify(
                INACCESSIBLE_AUDIO_NOTIFICATION_ID,
                builder.build()
            )
        } catch (e: SecurityException) {
            AppLogger.e("SystemNotificationManager", "Failed to show notification: permission missing", e)
        }
    }
}
