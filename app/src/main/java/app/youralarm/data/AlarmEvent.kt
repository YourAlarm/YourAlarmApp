package app.youralarm.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

/**
 * Represents a per-event override for a single occurrence of a recurring alarm.
 */
@Entity(
    tableName = "alarm_events",
    foreignKeys = [
        ForeignKey(
            entity = Alarm::class,
            parentColumns = ["id"],
            childColumns = ["alarmId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("alarmId")]
)
data class AlarmEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val alarmId: Long,
    val date: LocalDate,
    val isDisabled: Boolean = false,
    val overrideHour: Int? = null,
    val overrideMinute: Int? = null
)
