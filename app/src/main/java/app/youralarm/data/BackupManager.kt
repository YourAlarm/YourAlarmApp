package app.youralarm.data

import android.content.Context
import android.net.Uri
import com.google.gson.Gson
import app.youralarm.AppLogger
import app.youralarm.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Handles backup and restore operations for the application's data.
 * Exports database records and preferences to a ZIP file and imports them back.
 */
class BackupManager(private val context: Context) {
    data class Metadata(
        val appVersionCode: Long,
        val dbVersion: Int,
        val exportTime: Long = System.currentTimeMillis()
    )

    sealed class ImportResult {
        object Success : ImportResult()
        data class Error(val message: String? = null) : ImportResult()
        data class VersionMismatch(val backupVersion: Long, val currentVersion: Long) : ImportResult()
    }

    internal data class ValidationResult(
        val isValid: Boolean,
        val metadata: Metadata? = null,
        val error: ImportResult.Error? = null
    )

    companion object {
        private const val TAG = "BackupManager"
        private const val DB_NAME = "your_alarm_db"
        private const val PREFS_DIR = "shared_prefs"
        private const val METADATA_FILE = "metadata.json"
    }

    private val gson = Gson()

    private fun getAppVersion(): Long {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to get app version", e)
            0L
        }
    }

    suspend fun exportBackup(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val dbVersion = db.openHelper.readableDatabase.version
            // 1. Close database to flush to disk
            AppDatabase.destroyInstance()

            context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                ZipOutputStream(outputStream).use { zipOut ->
                    // 2. Add Metadata
                    val metadata = Metadata(getAppVersion(), dbVersion)
                    val metadataJson = gson.toJson(metadata)
                    val metadataEntry = ZipEntry(METADATA_FILE)
                    zipOut.putNextEntry(metadataEntry)
                    zipOut.write(metadataJson.toByteArray())
                    zipOut.closeEntry()

                    // 3. Backup Database files
                    val dbFile = context.getDatabasePath(DB_NAME)
                    val dbFiles = listOf(
                        dbFile,
                        File(dbFile.absolutePath + "-wal"),
                        File(dbFile.absolutePath + "-shm")
                    )

                    dbFiles.filter { it.exists() }.forEach { file ->
                        addToZip(file, "databases/${file.name}", zipOut)
                    }

                    // 4. Backup SharedPreferences
                    val prefsDir = File(context.applicationInfo.dataDir, PREFS_DIR)
                    if (prefsDir.exists() && prefsDir.isDirectory) {
                        prefsDir.listFiles()?.forEach { file ->
                            if (file.name.endsWith(".xml")) {
                                addToZip(file, "shared_prefs/${file.name}", zipOut)
                            }
                        }
                    }
                }
            }
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "Export failed", e)
            false
        }
    }

    private fun isPasswordOrEncryptionError(e: Throwable): Boolean {
        val msg = (e.message ?: "").lowercase()
        val causeMsg = (e.cause?.message ?: "").lowercase()
        val combined = "$msg $causeMsg"
        val isEncryptionMsg = combined.contains("encrypted") ||
                combined.contains("password") ||
                combined.contains("cipher") ||
                combined.contains("crypto") ||
                combined.contains("ext descriptor")
        return (e is ZipException && isEncryptionMsg) || isEncryptionMsg
    }

    internal suspend fun validateBackup(uri: Uri): ValidationResult = withContext(Dispatchers.IO) {
        var entryCount = 0
        var hasMetadata = false
        var metadata: Metadata? = null
        var isCorruptMetadata = false
        var hasDatabaseFile = false

        try {
            val inputStream = context.contentResolver.openInputStream(uri)
                ?: return@withContext ValidationResult(
                    isValid = false,
                    error = ImportResult.Error(context.getString(R.string.import_error_invalid_zip))
                )

            ZipInputStream(inputStream).use { zipIn ->
                var entry: ZipEntry? = try {
                    zipIn.getNextEntry()
                } catch (e: Exception) {
                    AppLogger.w(TAG, "Failed to get first zip entry", e)
                    if (isPasswordOrEncryptionError(e)) {
                        return@withContext ValidationResult(
                            isValid = false,
                            error = ImportResult.Error(context.getString(R.string.import_error_password_protected))
                        )
                    } else {
                        return@withContext ValidationResult(
                            isValid = false,
                            error = ImportResult.Error(context.getString(R.string.import_error_invalid_zip))
                        )
                    }
                }

                while (entry != null) {
                    entryCount++
                    val name = entry.name

                    if (name == METADATA_FILE) {
                        hasMetadata = true
                        try {
                            val json = zipIn.bufferedReader().readText()
                            val parsed = gson.fromJson(json, Metadata::class.java)
                            if (parsed != null && parsed.appVersionCode > 0 && parsed.dbVersion > 0) {
                                metadata = parsed
                            } else {
                                isCorruptMetadata = true
                            }
                        } catch (e: Exception) {
                            AppLogger.w(TAG, "Failed to parse metadata", e)
                            if (isPasswordOrEncryptionError(e)) {
                                return@withContext ValidationResult(
                                    isValid = false,
                                    error = ImportResult.Error(context.getString(R.string.import_error_password_protected))
                                )
                            }
                            isCorruptMetadata = true
                        }
                    } else if (name.startsWith("databases/") && name.substringAfter("databases/").isNotEmpty()) {
                        hasDatabaseFile = true
                    }

                    entry = try {
                        zipIn.closeEntry()
                        zipIn.getNextEntry()
                    } catch (e: Exception) {
                        AppLogger.w(TAG, "Error iterating zip entries", e)
                        if (isPasswordOrEncryptionError(e)) {
                            return@withContext ValidationResult(
                                isValid = false,
                                error = ImportResult.Error(context.getString(R.string.import_error_password_protected))
                            )
                        } else {
                            null
                        }
                    }
                }
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "Validation failed with exception", e)
            if (isPasswordOrEncryptionError(e)) {
                return@withContext ValidationResult(
                    isValid = false,
                    error = ImportResult.Error(context.getString(R.string.import_error_password_protected))
                )
            }
            return@withContext ValidationResult(
                isValid = false,
                error = ImportResult.Error(context.getString(R.string.import_error_invalid_zip))
            )
        }

        if (entryCount == 0) {
            return@withContext ValidationResult(
                isValid = false,
                error = ImportResult.Error(context.getString(R.string.import_error_invalid_zip))
            )
        }

        if (isCorruptMetadata) {
            return@withContext ValidationResult(
                isValid = false,
                error = ImportResult.Error(context.getString(R.string.import_error_incompatible_data))
            )
        }

        if (!hasMetadata || !hasDatabaseFile) {
            return@withContext ValidationResult(
                isValid = false,
                error = ImportResult.Error(context.getString(R.string.import_error_invalid_structure))
            )
        }

        ValidationResult(isValid = true, metadata = metadata)
    }

    suspend fun importBackup(uri: Uri, force: Boolean = false): ImportResult = withContext(Dispatchers.IO) {
        try {
            val validation = validateBackup(uri)
            if (!validation.isValid) {
                return@withContext validation.error ?: ImportResult.Error(context.getString(R.string.import_error_invalid_zip))
            }

            val currentVersion = getAppVersion()
            val metadata = validation.metadata
            if (metadata != null && metadata.appVersionCode > currentVersion && !force) {
                return@withContext ImportResult.VersionMismatch(metadata.appVersionCode, currentVersion)
            }

            // 1. Close database
            AppDatabase.destroyInstance()

            var extractedFileCount = 0
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                ZipInputStream(inputStream).use { zipIn ->
                    var entry: ZipEntry? = zipIn.getNextEntry()
                    while (entry != null) {
                        val fileName = entry.name

                        val baseDir: File?
                        val relativePath: String?
                        when {
                            fileName.startsWith("databases/") -> {
                                baseDir = context.getDatabasePath(DB_NAME).parentFile
                                relativePath = fileName.substringAfter("databases/")
                            }
                            fileName.startsWith("shared_prefs/") -> {
                                baseDir = File(context.applicationInfo.dataDir, PREFS_DIR)
                                relativePath = fileName.substringAfter("shared_prefs/")
                            }
                            else -> {
                                baseDir = null
                                relativePath = null
                            }
                        }

                        if (baseDir != null && !relativePath.isNullOrEmpty()) {
                            val outFile = File(baseDir, relativePath)

                            // Prevent Zip Slip / path traversal
                            val basePath = baseDir.canonicalPath + File.separator
                            val outPath = outFile.canonicalPath
                            if (!outPath.startsWith(basePath)) {
                                AppLogger.w(TAG, "Skipping suspicious zip entry: $fileName")
                            } else {
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { out ->
                                    zipIn.copyTo(out)
                                }
                                extractedFileCount++
                            }
                        }
                        zipIn.closeEntry()
                        entry = zipIn.getNextEntry()
                    }
                }
            }

            if (extractedFileCount == 0) {
                return@withContext ImportResult.Error(context.getString(R.string.import_error_invalid_structure))
            }

            ImportResult.Success
        } catch (e: Exception) {
            AppLogger.e(TAG, "Import failed", e)
            if (isPasswordOrEncryptionError(e)) {
                ImportResult.Error(context.getString(R.string.import_error_password_protected))
            } else {
                ImportResult.Error(e.message ?: context.getString(R.string.import_failed))
            }
        }
    }

    private fun addToZip(file: File, zipPath: String, zipOut: ZipOutputStream) {
        FileInputStream(file).use { fis ->
            val entry = ZipEntry(zipPath)
            zipOut.putNextEntry(entry)
            fis.copyTo(zipOut)
            zipOut.closeEntry()
        }
    }
}
