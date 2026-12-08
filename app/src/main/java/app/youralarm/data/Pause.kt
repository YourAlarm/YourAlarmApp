package app.youralarm.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

@Entity(tableName = "pauses")
data class Pause(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startDate: LocalDate,
    val endDate: LocalDate
)

@Entity(
    tableName = "alarm_pause_cross_ref",
    primaryKeys = ["alarmId", "pauseId"],
    foreignKeys = [
        ForeignKey(
            entity = Alarm::class,
            parentColumns = ["id"],
            childColumns = ["alarmId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Pause::class,
            parentColumns = ["id"],
            childColumns = ["pauseId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("pauseId")]
)
data class AlarmPauseCrossRef(
    val alarmId: Long,
    val pauseId: Long
)
