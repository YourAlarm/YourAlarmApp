package app.youralarm

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * Enhanced in-memory and file-based logger.
 */
object AppLogger {

    enum class Level(val priority: Int) {
        DEBUG(0), INFO(1), WARN(2), ERROR(3)
    }

    data class Entry(val timestamp: Long, val level: Level, val tag: String, val message: String) {
        override fun toString(): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
            return "${fmt.format(Date(timestamp))} ${level.name.padEnd(5)} [$tag] $message"
        }
    }

    private const val MAX_ENTRIES = 500
    private val lock = Any()
    private val buffer = ArrayDeque<Entry>(MAX_ENTRIES)
    private val listeners = mutableListOf<() -> Unit>()

    private var logDir: File? = null
    private var minLevel: Level = Level.INFO
    private var retentionDays: Int = 7

    fun init(context: Context, minLevel: Level = Level.INFO, retentionDays: Int = 7) {
        synchronized(lock) {
            this.logDir = File(context.filesDir, "logs").apply { mkdirs() }
            this.minLevel = minLevel
            this.retentionDays = retentionDays
        }
        pruneOldLogs()
    }

    fun setMinLevel(level: Level) {
        synchronized(lock) { this.minLevel = level }
    }

    fun setRetentionDays(days: Int) {
        synchronized(lock) { this.retentionDays = days }
        pruneOldLogs()
    }

    fun addListener(l: () -> Unit) { synchronized(lock) { listeners.add(l) } }
    fun removeListener(l: () -> Unit) { synchronized(lock) { listeners.remove(l) } }

    fun d(tag: String, msg: String) = append(Level.DEBUG, tag, msg).also { Log.d(tag, msg) }
    fun i(tag: String, msg: String) = append(Level.INFO,  tag, msg).also { Log.i(tag, msg) }
    fun w(tag: String, msg: String, t: Throwable? = null) =
        append(Level.WARN, tag, if (t != null) "$msg: ${t.message}" else msg)
            .also { if (t != null) Log.w(tag, msg, t) else Log.w(tag, msg) }
    fun e(tag: String, msg: String, t: Throwable? = null) =
        append(Level.ERROR, tag, if (t != null) "$msg: ${t.message}" else msg)
            .also { if (t != null) Log.e(tag, msg, t) else Log.e(tag, msg) }

    fun formatTime(millis: Long): String {
        val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
        return dt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
    }

    private fun append(level: Level, tag: String, message: String) {
        synchronized(lock) {
            if (level.priority < minLevel.priority) return
        }

        val entry = Entry(System.currentTimeMillis(), level, tag, message)
        val notify: List<() -> Unit>
        synchronized(lock) {
            if (buffer.size >= MAX_ENTRIES) buffer.pollFirst()
            buffer.addLast(entry)
            notify = listeners.toList()
            saveToFile(entry)
        }
        notify.forEach { it() }
    }

    private fun saveToFile(entry: Entry) {
        val dir = logDir ?: return
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(entry.timestamp))
        val file = File(dir, "log_$dateStr.txt")
        try {
            file.appendText(entry.toString() + "\n")
        } catch (e: Exception) {
            Log.e("AppLogger", "Failed to write log to file", e)
        }
    }

    fun entries(): List<Entry> = synchronized(lock) { buffer.toList() }

    fun loadHistory(): List<String> {
        val dir = logDir ?: return emptyList()
        return dir.listFiles()
            ?.filter { it.name.startsWith("log_") && it.name.endsWith(".txt") }
            ?.sortedBy { it.name }
            ?.flatMap { file ->
                try {
                    file.readLines()
                } catch (e: Exception) {
                    listOf("Error reading ${file.name}: ${e.message}")
                }
            } ?: emptyList()
    }

    private fun pruneOldLogs() {
        val dir = logDir ?: return
        val threshold = System.currentTimeMillis() - (retentionDays.toLong() * 24 * 60 * 60 * 1000L)
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        
        dir.listFiles()?.forEach { file ->
            if (file.name.startsWith("log_") && file.name.endsWith(".txt")) {
                try {
                    val datePart = file.name.substring(4, 14)
                    val date = sdf.parse(datePart)
                    if (date != null && date.time < threshold) {
                        file.delete()
                    }
                } catch (e: Exception) {
                    Log.e("AppLogger", "Failed to parse log file name: ${file.name}", e)
                }
            }
        }
    }
}
