package app.youralarm.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "webhooks")
data class Webhook(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val url: String,
    val method: String = "GET",
    val payload: String = "",
    val useBasicAuth: Boolean = false,
    val username: String = "",
    val password: String = ""
)
