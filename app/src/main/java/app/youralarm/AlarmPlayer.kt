package app.youralarm

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import java.io.File
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import java.util.Random

/**
 * Helper class to manage alarm sound playback.
 * Handles single files, playlists, and folders.
 */
class AlarmPlayer(private val context: Context) {
    private var mediaPlayer: MediaPlayer? = null
    private var soundUris: List<Uri> = emptyList()
    private var currentSoundIndex = 0
    private var volumePercent = 100
    private var fadeInSeconds = 0
    private var shuffle = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private var fadeInRunnable: Runnable? = null

    fun start(uriStr: String, volume: Int, fadeIn: Int, shuffle: Boolean, seed: Long = System.currentTimeMillis()) {
        this.volumePercent = volume
        this.fadeInSeconds = fadeIn
        this.shuffle = shuffle
        this.soundUris = resolveSoundUris(uriStr, seed)
        this.currentSoundIndex = 0
        playNext()
    }

    fun stop() {
        stopFadeIn()
        mediaPlayer?.release()
        mediaPlayer = null
    }

    private fun playNext() {
        if (soundUris.isEmpty()) {
            AppLogger.w("AlarmPlayer", "soundUris is empty, cannot play")
            return
        }
        val uri = soundUris[currentSoundIndex]
        currentSoundIndex = (currentSoundIndex + 1) % soundUris.size
        
        mediaPlayer?.release()
        try {
            val mp = MediaPlayer().apply {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                setAudioAttributes(attrs)
                setDataSource(context, uri)
                isLooping = soundUris.size <= 1
                if (soundUris.size > 1) {
                    setOnCompletionListener { playNext() }
                }
            }
            
            mediaPlayer = mp
            mp.prepare()
            
            val maxVol = volumePercent / 100f
            if (fadeInSeconds > 0) {
                val startVol = maxOf(0.01f, maxVol * 0.01f)
                mp.setVolume(startVol, startVol)
                startFadeIn(mp, maxVol, fadeInSeconds)
            } else {
                mp.setVolume(maxVol, maxVol)
            }
            mp.start()
            AppLogger.i("AlarmPlayer", "Started playback of $uri")
        } catch (e: Exception) {
            AppLogger.e("AlarmPlayer", "Failed to play $uri", e)
            if (uri != Settings.System.DEFAULT_ALARM_ALERT_URI) {
                AppLogger.i("AlarmPlayer", "Falling back to default alarm sound")
                soundUris = listOf(Settings.System.DEFAULT_ALARM_ALERT_URI)
                currentSoundIndex = 0
                playNext()
            }
        }
    }

    private fun startFadeIn(mp: MediaPlayer, maxVol: Float, durationSeconds: Int) {
        stopFadeIn()
        val startTime = System.currentTimeMillis()
        val durationMs = durationSeconds * 1000L
        val startVol = 0.01f
        
        fadeInRunnable = object : Runnable {
            override fun run() {
                val elapsed = System.currentTimeMillis() - startTime
                if (elapsed >= durationMs) {
                    mp.setVolume(maxVol, maxVol)
                    return
                }
                val progress = elapsed.toFloat() / durationMs
                val currentVol = startVol + (maxVol - startVol) * progress
                mp.setVolume(currentVol, currentVol)
                mainHandler.postDelayed(this, 100)
            }
        }
        mainHandler.post(fadeInRunnable!!)
    }

    private fun stopFadeIn() {
        fadeInRunnable?.let { mainHandler.removeCallbacks(it) }
        fadeInRunnable = null
    }

    private fun resolveSoundUris(uriStr: String, seed: Long): List<Uri> {
        val result = mutableListOf<Uri>()
        if (uriStr.isBlank()) {
            result.add(Settings.System.DEFAULT_ALARM_ALERT_URI)
            return result
        }

        val uri = uriStr.toUri()
        if (uri.scheme == "file") {
            val file = File(uri.path ?: "")
            if (file.isDirectory) {
                file.listFiles()
                    ?.filter { it.isFile && it.name.contains(".") } // Simple audio check by presence of extension
                    ?.map { Uri.fromFile(it) }
                    ?.let { result.addAll(it) }
            } else {
                result.add(uri)
            }
        } else if (uriStr.startsWith("content://") && uriStr.contains("/tree/")) {
            val df = DocumentFile.fromTreeUri(context, uri)
            df?.listFiles()
                ?.filter { it.isFile && it.type?.startsWith("audio/") == true }
                ?.map { it.uri }
                ?.let { result.addAll(it) }
        } else if (isPlaylist(uri)) {
            // Basic playlist parsing logic would go here
            result.add(uri) 
        } else {
            result.add(uri)
        }

        if (result.isEmpty()) result.add(Settings.System.DEFAULT_ALARM_ALERT_URI)
        if (shuffle) result.shuffle(Random(seed))
        return result
    }

    private fun isPlaylist(uri: Uri): Boolean {
        val mimeType = context.contentResolver.getType(uri)
        return mimeType?.contains("mpegurl") == true || mimeType?.contains("scpls") == true
    }
}
