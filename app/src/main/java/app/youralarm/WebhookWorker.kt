package app.youralarm

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.youralarm.data.AppDatabase
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class WebhookWorker(appContext: Context, workerParams: WorkerParameters) :
    CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "WebhookWorker"
        private const val KEY_WEBHOOK_ID = "webhook_id"

        fun triggerWebhooks(context: Context, webhookIds: String) {
            if (webhookIds.isBlank()) return
            val workManager = WorkManager.getInstance(context)
            webhookIds.split(",").forEach { idStr ->
                idStr.toLongOrNull()?.let { id ->
                    val request = OneTimeWorkRequestBuilder<WebhookWorker>()
                        .setInputData(workDataOf(KEY_WEBHOOK_ID to id))
                        .setInitialDelay(0, TimeUnit.MILLISECONDS)
                        .build()
                    workManager.enqueue(request)
                }
            }
        }
    }

    override suspend fun doWork(): Result {
        val webhookId = inputData.getLong(KEY_WEBHOOK_ID, -1L)
        if (webhookId == -1L) return Result.failure()

        val db = AppDatabase.getInstance(applicationContext)
        val webhook = db.webhookDao().getWebhookById(webhookId) ?: return Result.failure()

        AppLogger.i(TAG, "Triggering webhook: ${webhook.name} (${webhook.url})")

        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()

        val requestBuilder = Request.Builder().url(webhook.url)

        if (webhook.useBasicAuth) {
            requestBuilder.header("Authorization", Credentials.basic(webhook.username, webhook.password))
        }

        when (webhook.method.uppercase()) {
            "POST" -> {
                val mediaType = "application/json; charset=utf-8".toMediaType()
                val body = webhook.payload.toRequestBody(mediaType)
                requestBuilder.post(body)
            }
            "PUT" -> {
                val mediaType = "application/json; charset=utf-8".toMediaType()
                val body = webhook.payload.toRequestBody(mediaType)
                requestBuilder.put(body)
            }
            "GET" -> {
                requestBuilder.get()
            }
        }

        return try {
            client.newCall(requestBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    AppLogger.i(TAG, "Webhook successful: ${webhook.name}")
                    Result.success()
                } else {
                    AppLogger.w(TAG, "Webhook failed with code ${response.code}: ${webhook.name}")
                    Result.retry()
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error triggering webhook: ${webhook.name}", e)
            Result.retry()
        }
    }
}
