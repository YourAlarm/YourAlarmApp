package app.youralarm.util

import android.content.Context
import android.webkit.URLUtil
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import app.youralarm.AppLogger
import java.io.File

object FileUtils {
    private const val TAG = "FileUtils"

    fun isUriAccessible(context: Context, uriString: String): Boolean {
        if (uriString.isBlank()) return true
        if (URLUtil.isHttpUrl(uriString) || URLUtil.isHttpsUrl(uriString)) return true

        val uri = try {
            uriString.toUri()
        } catch (e: Exception) {
            AppLogger.w(TAG, "Invalid URI: $uriString", e)
            return false
        }

        // System ringtones/alarms are always accessible
        if (uriString.startsWith("content://settings/system/")) return true


        // File URIs (including folders) should be checked via filesystem APIs.
        if (uri.scheme == "file") {
            val path = uri.path ?: return false
            val f = File(path)
            return f.exists() && f.canRead()
        }
        // Tree URIs (picked folders) cannot be opened as a stream; probe by listing children.
        if (uriString.startsWith("content://") && uriString.contains("/tree/")) {
            return try {
                val df = DocumentFile.fromTreeUri(context, uri)
                df?.let { it.exists() && it.canRead() } ?: false
            } catch (e: Exception) {
                AppLogger.w(TAG, "URI not accessible: $uriString", e)
                false
            }
        }

        return try {
            context.contentResolver.openInputStream(uri)?.use {
                // Successfully opened
            }
            true
        } catch (e: Exception) {
            AppLogger.w(TAG, "URI not accessible: $uriString", e)
            false
        }
    }

    fun isPlaylistOrFolder(context: Context, uriString: String): Boolean {
        if (uriString.isBlank()) return false
        if (uriString.startsWith("content://") && uriString.contains("/tree/")) return true
        val uri = try {
            uriString.toUri()
        } catch (e: Exception) {
            AppLogger.w(TAG, "Invalid URI: $uriString", e)
            return false
        }
        if (uri.scheme == "file") {
            val path = uri.path ?: return false
            return File(path).isDirectory
        }
        val mimeType = context.contentResolver.getType(uri) ?: return false
        return mimeType == "audio/x-mpegurl" || mimeType == "audio/mpegurl" ||
                mimeType == "application/vnd.apple.mpegurl" || mimeType == "application/x-mpegurl" ||
                mimeType == "audio/scpls" || mimeType == "application/x-scpls"
    }
}
