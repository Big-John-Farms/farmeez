package app.farmeez.go.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import app.farmeez.go.data.local.FarmDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import timber.log.Timber

// docs/02 §16 — single-ZIP backup: database.db + photos/ + documents/ + settings.json.
// Room keeps its WAL journal; the snapshot TRUNCATE-checkpoints before copying so the main
// db file is self-consistent. The checkpoint result row is always consumed so the pragma
// actually executes; a truncated -wal is empty, so no -wal/-shm siblings are stored.
// Restore CLOSES the injected FarmDatabase singleton — the caller must restart the process so
// Hilt rebuilds the (now replaced) database; see BackupRestoreViewModel.restore().
data class BackupEntry(
    val fileName: String,
    val absolutePath: String,
    val sizeBytes: Long,
    val lastModified: Long
)

@Singleton
class BackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val farmDatabase: FarmDatabase
) {
    private fun backupsDir(): File = File(context.filesDir, "Backups").apply { mkdirs() }

    /** Creates `backup-<timestamp>.zip` with db + photos + documents + settings.json. */
    suspend fun createBackup(): Result<File> = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val zipFile = File(backupsDir(), "backup-$stamp.zip")
        runCatching {
            ZipOutputStream(FileOutputStream(zipFile)).use { zip ->
                snapshotDatabase(zip)
                addDirectoryTree(zip, File(context.filesDir, "FarmData/Photos"), "photos")
                addDirectoryTree(zip, File(context.filesDir, "FarmData/Documents"), "documents")
                addSettingsJson(zip)
            }
            pruneOldBackups()
            markLastBackup()
            zipFile
        }.onFailure { e ->
            Timber.e(e, "createBackup failed")
            // never leave THIS partial zip behind — previous good backups are untouched
            zipFile.delete()
        }
    }

    /** Newest-first list of existing backup zips. */
    fun listBackups(): List<BackupEntry> =
        backupsDir().listFiles { f -> f.isFile && f.name.startsWith("backup-") && f.name.endsWith(".zip") }
            ?.sortedByDescending { it.lastModified() }
            ?.map { BackupEntry(it.name, it.absolutePath, it.length(), it.lastModified()) }
            ?: emptyList()

    /** Timestamp of the last successful backup, or null when never backed up. */
    fun lastBackupTimestamp(): Long? =
        prefs("farm_prefs").getLong("last_backup_timestamp", -1L).takeIf { it > 0 }

    /** Fully replaces db + photos + documents + settings from a backup zip. */
    suspend fun restore(backupFile: File): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching<Unit> {
            require(backupFile.isFile) { "Backup file not found" }
            // Extract to a temp dir FIRST: validates the zip (incl. per-entry path checks) and
            // never touches live data until every entry has been read successfully.
            val tmpDir = File(context.cacheDir, "restore_tmp").apply { deleteRecursively(); mkdirs() }
            var hasDb = false
            ZipInputStream(FileInputStream(backupFile)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val target = when {
                        entry.name == "database.db" -> { hasDb = true; File(tmpDir, "database.db") }
                        entry.name.startsWith("photos/") && !entry.isDirectory ->
                            File(tmpDir, entry.name)
                        entry.name.startsWith("documents/") && !entry.isDirectory ->
                            File(tmpDir, entry.name)
                        entry.name == "settings.json" -> File(tmpDir, "settings.json")
                        else -> null
                    }
                    if (target != null) {
                        // zip-slip guard: resolved target must stay inside tmpDir
                        check(target.canonicalPath.startsWith(tmpDir.canonicalPath + File.separator)) {
                            "Illegal path in backup: ${entry.name}"
                        }
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { out -> zip.copyTo(out) }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
            check(hasDb) { "Backup contains no database" }
            checkSchemaCompatible(File(tmpDir, "settings.json"))
            // Validate the extracted DB BEFORE anything live is destroyed
            checkDatabaseIntegrity(File(tmpDir, "database.db"))

            // Commit phase — the Room singleton dies on close(); caller restarts the process
            farmDatabase.close()
            val dbFile = context.getDatabasePath("farm.db")
            // Stage the new db as a sibling tmp file, then swap by rename (atomic-ish).
            val stagedDb = File(dbFile.parentFile, "farm.db.restore_tmp")
            File(tmpDir, "database.db").copyTo(stagedDb, overwrite = true)
            // Legacy zips may carry -wal/-shm; they are never restored (a torn pair corrupts),
            // the main file was checkpointed at backup time and is self-consistent.
            listOf(File(dbFile.path + "-wal"), File(dbFile.path + "-shm")).forEach { it.delete() }
            if (!stagedDb.renameTo(dbFile)) {
                stagedDb.copyTo(dbFile, overwrite = true)
                stagedDb.delete()
            }
            swapDir(File(tmpDir, "photos"), File(context.filesDir, "FarmData/Photos"))
            swapDir(File(tmpDir, "documents"), File(context.filesDir, "FarmData/Documents"))
            File(tmpDir, "settings.json").takeIf { it.exists() }?.let { applySettings(JSONObject(it.readText())) }
            tmpDir.deleteRecursively()
        }.onFailure { e ->
            Timber.e(e, "restore failed")
        }
    }

    // ---- internals ----

    private fun snapshotDatabase(zip: ZipOutputStream) {
        val dbFile = context.getDatabasePath("farm.db")
        // force WAL contents into the main file so the copy is a single consistent snapshot;
        // SQLite cursors are lazy — the row must be consumed or the pragma never steps.
        farmDatabase.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { cursor ->
            cursor.moveToFirst()
        }
        zip.putNextEntry(ZipEntry("database.db"))
        FileInputStream(dbFile).use { it.copyTo(zip) }
        zip.closeEntry()
    }

    private fun checkSchemaCompatible(settingsFile: File) {
        if (!settingsFile.exists()) return // legacy backups predate the marker — allow
        val recorded = JSONObject(settingsFile.readText()).optInt(KEY_SCHEMA_VERSION, -1)
        if (recorded > CURRENT_SCHEMA_VERSION) {
            throw IllegalStateException(
                "Backup was made by a newer app version (schema $recorded > $CURRENT_SCHEMA_VERSION)"
            )
        }
    }

    private fun checkDatabaseIntegrity(dbCopy: File) {
        // Read-only open runs no journal recovery; a corrupt file fails here instead of
        // destroying live data mid-commit.
        SQLiteDatabase.openDatabase(dbCopy.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                check(cursor.moveToFirst() && "ok".equals(cursor.getString(0), ignoreCase = true)) {
                    "Restored database failed integrity_check"
                }
            }
        }
    }

    private fun addDirectoryTree(zip: ZipOutputStream, dir: File, prefix: String) {
        zip.putNextEntry(ZipEntry("$prefix/"))
        zip.closeEntry()
        dir.listFiles()?.forEach { file ->
            if (file.isFile) {
                zip.putNextEntry(ZipEntry("$prefix/${file.name}"))
                FileInputStream(file).use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private fun addSettingsJson(zip: ZipOutputStream) {
        val all = JSONObject()
        val picker = JSONObject()
        prefs("activity_picker").all.forEach { (key, value) -> picker.put(key, value) }
        all.put("activity_picker", picker)
        all.put(KEY_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION)
        zip.putNextEntry(ZipEntry("settings.json"))
        zip.write(all.toString().toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun swapDir(from: File, to: File) {
        // Rename the live tree aside first so an interrupted swap can be retried/recovered
        // instead of leaving nothing behind.
        val old = File(to.parentFile, "${to.name}.old")
        old.deleteRecursively()
        if (to.exists()) {
            if (!to.renameTo(old)) {
                to.copyRecursively(old, overwrite = true)
                to.deleteRecursively()
            }
        }
        to.mkdirs()
        try {
            from.listFiles()?.forEach { file ->
                if (file.isFile) {
                    val target = File(to, file.name)
                    if (!file.renameTo(target)) file.copyTo(target, overwrite = true)
                }
            }
        } catch (e: Exception) {
            Timber.e(e, "swapDir failed restoring %s — previous contents kept at %s", to.path, old.path)
            throw e
        }
        old.deleteRecursively()
    }

    private fun applySettings(root: JSONObject) {
        val prefs = root.optJSONObject("activity_picker") ?: return
        prefs("activity_picker").edit().let { editor ->
            editor.clear()
            val keys = prefs.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                when (val value = prefs.opt(key)) {
                    is String -> editor.putString(key, value)
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Double -> editor.putFloat(key, value.toFloat())
                    else -> Unit
                }
            }
            editor.apply()
        }
    }

    private fun pruneOldBackups() {
        val backups = listBackups()
        if (backups.size > MAX_BACKUPS) {
            backups.drop(MAX_BACKUPS).forEach { File(it.absolutePath).delete() }
        }
    }

    private fun markLastBackup() {
        prefs("farm_prefs").edit().putLong("last_backup_timestamp", System.currentTimeMillis()).apply()
    }

    private fun prefs(name: String) =
        context.getSharedPreferences(name, Context.MODE_PRIVATE)

    private companion object {
        const val MAX_BACKUPS = 5
        const val KEY_SCHEMA_VERSION = "schemaVersion"
        const val CURRENT_SCHEMA_VERSION = 4 // keep in sync with FarmDatabase.version
    }
}
