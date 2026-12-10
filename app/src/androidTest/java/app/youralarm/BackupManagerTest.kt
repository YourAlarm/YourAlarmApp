package app.youralarm

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.youralarm.data.BackupManager
import app.youralarm.data.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class BackupManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var backupManager: BackupManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        backupManager = BackupManager(context)
    }

    @Test
    fun importBackup_withNonZipFile_returnsInvalidZipError() = runBlocking {
        val file = tempFolder.newFile("test.txt").apply {
            writeText("This is not a zip file.")
        }
        val uri = Uri.fromFile(file)

        val result = backupManager.importBackup(uri)

        assertTrue(result is BackupManager.ImportResult.Error)
        val error = result as BackupManager.ImportResult.Error
        assertEquals(context.getString(R.string.import_error_invalid_zip), error.message)
    }

    @Test
    fun importBackup_withZipMissingMetadataAndDatabase_returnsInvalidStructureError() = runBlocking {
        val zipFile = tempFolder.newFile("random.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zipOut ->
            zipOut.putNextEntry(ZipEntry("hello.txt"))
            zipOut.write("Hello World".toByteArray())
            zipOut.closeEntry()
        }
        val uri = Uri.fromFile(zipFile)

        val result = backupManager.importBackup(uri)

        assertTrue(result is BackupManager.ImportResult.Error)
        val error = result as BackupManager.ImportResult.Error
        assertEquals(context.getString(R.string.import_error_invalid_structure), error.message)
    }

    @Test
    fun importBackup_withZipMissingDatabase_returnsInvalidStructureError() = runBlocking {
        val zipFile = tempFolder.newFile("missing_db.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zipOut ->
            zipOut.putNextEntry(ZipEntry("metadata.json"))
            zipOut.write("""{"appVersionCode":1,"dbVersion":1}""".toByteArray())
            zipOut.closeEntry()
        }
        val uri = Uri.fromFile(zipFile)

        val result = backupManager.importBackup(uri)

        assertTrue(result is BackupManager.ImportResult.Error)
        val error = result as BackupManager.ImportResult.Error
        assertEquals(context.getString(R.string.import_error_invalid_structure), error.message)
    }

    @Test
    fun importBackup_withCorruptMetadata_returnsIncompatibleDataError() = runBlocking {
        val zipFile = tempFolder.newFile("corrupt_meta.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zipOut ->
            zipOut.putNextEntry(ZipEntry("metadata.json"))
            zipOut.write("""{invalid_json}""".toByteArray())
            zipOut.closeEntry()

            zipOut.putNextEntry(ZipEntry("databases/your_alarm_db"))
            zipOut.write("dummy db content".toByteArray())
            zipOut.closeEntry()
        }
        val uri = Uri.fromFile(zipFile)

        val result = backupManager.importBackup(uri)

        assertTrue(result is BackupManager.ImportResult.Error)
        val error = result as BackupManager.ImportResult.Error
        assertEquals(context.getString(R.string.import_error_incompatible_data), error.message)
    }

    @Test
    fun exportAndImport_validBackup_succeeds() = runBlocking {
        val zipFile = tempFolder.newFile("valid_backup.zip")
        val uri = Uri.fromFile(zipFile)

        val beforeExport = AppDatabase.getInstance(context)
        val exportSuccess = backupManager.exportBackup(uri)
        assertTrue(exportSuccess)

        val afterExport = AppDatabase.getInstance(context)
        assertNotSame(beforeExport, afterExport)
        afterExport.alarmDao().getAllAlarmsList()

        val result = backupManager.importBackup(uri)
        assertTrue(result is BackupManager.ImportResult.Success)

        val afterImport = AppDatabase.getInstance(context)
        assertNotSame(afterExport, afterImport)
        afterImport.alarmDao().getAllAlarmsList()
    }
}
