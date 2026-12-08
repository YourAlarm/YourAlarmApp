package app.youralarm.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Room database for the application.
 * Manages [Alarm], [AlarmEvent], [ConfiguredLocation], [Webhook], and [Pause] entities.
 * Includes a trigger for automatic cleanup of pauses when their alarm references are deleted.
 */
@Database(
    entities = [Alarm::class, AlarmEvent::class, ConfiguredLocation::class, Webhook::class, Pause::class, AlarmPauseCrossRef::class],
    version = 1,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun alarmDao(): AlarmDao
    abstract fun webhookDao(): WebhookDao
    abstract fun pauseDao(): PauseDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private fun getTriggerSql(): String = """
            CREATE TRIGGER IF NOT EXISTS cleanup_pauses_after_alarm_delete
            AFTER DELETE ON alarm_pause_cross_ref
            BEGIN
                DELETE FROM pauses
                WHERE id NOT IN (SELECT DISTINCT pauseId FROM alarm_pause_cross_ref);
            END;
        """.trimIndent()


        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "your_alarm_db",
                )
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            db.execSQL(getTriggerSql())
                        }

                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            db.execSQL(getTriggerSql())
                        }
                    })
                    .build()
                INSTANCE = instance
                instance
            }
        }

        fun destroyInstance() {
            INSTANCE?.close()
            INSTANCE = null
        }
    }
}
