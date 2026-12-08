package app.youralarm.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface WebhookDao {
    @Query("SELECT * FROM webhooks ORDER BY name")
    fun getAllWebhooks(): Flow<List<Webhook>>

    @Query("SELECT * FROM webhooks ORDER BY name")
    suspend fun getAllWebhooksList(): List<Webhook>

    @Query("SELECT * FROM webhooks WHERE id = :id")
    suspend fun getWebhookById(id: Long): Webhook?

    @Upsert
    suspend fun insertWebhook(webhook: Webhook): Long

    @Update
    suspend fun updateWebhook(webhook: Webhook)

    @Delete
    suspend fun deleteWebhook(webhook: Webhook)

    @Query("SELECT COUNT(*) FROM webhooks")
    suspend fun countWebhooks(): Int
}
