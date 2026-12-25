package com.farmos.mobile.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.farmos.mobile.data.local.FARM_DATABASE_VERSION
import com.farmos.mobile.data.local.FarmDatabase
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

/** Result of checking one backup zip without touching live data. */
data class BackupCheck(
    val fileName: String,
    val checkedAt: Long,
    val tables: Int,
    val photos: Int,
    val documents: Int,
    val workerPhotos: Int,
    val items: Int = 0,
    val records: Int = 0,
    val madeAt: Long = 0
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
                addDirectoryTree(zip, File(context.filesDir, "FarmData/WorkerPhotos"), "worker_photos")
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

    /**
     * Checks one backup zip: it must contain a database, the schema marker must not be
     * newer than this app, and the copied database must pass integrity_check. Reads only;
     * live data is untouched. A passing check records the last verified copy.
     */
    suspend fun verifyBackup(entry: BackupEntry): Result<BackupCheck> = withContext(Dispatchers.IO) {
        runCatching {
            val check = checkBackup(entry)
            prefs("farm_prefs").edit()
                .putLong("last_verified_timestamp", check.checkedAt)
                .putString("last_verified_backup", check.fileName)
                .apply()
            check
        }.onFailure { e ->
            Timber.e(e, "verifyBackup failed")
        }
    }

    /**
     * Reads what is inside one backup zip without touching live data and without
     * recording the verified copy. The restore screen shows this before asking.
     */
    suspend fun inspectBackup(entry: BackupEntry): Result<BackupCheck> = withContext(Dispatchers.IO) {
        runCatching { checkBackup(entry) }.onFailure { e ->
            Timber.e(e, "inspectBackup failed")
        }
    }

    private fun checkBackup(entry: BackupEntry): BackupCheck {
        val source = File(entry.absolutePath)
        require(source.isFile) { "Backup file not found" }
        val tmpDir = File(context.cacheDir, "verify_tmp").apply { deleteRecursively(); mkdirs() }
        try {
            var hasDb = false
            var photos = 0
            var documents = 0
            var workerPhotos = 0
            var settingsText: String? = null
            ZipInputStream(FileInputStream(source)).use { zip ->
                var item = zip.nextEntry
                while (item != null) {
                    when {
                        item.name == "database.db" -> {
                            hasDb = true
                            FileOutputStream(File(tmpDir, "database.db")).use { out -> zip.copyTo(out) }
                        }
                        item.name == "settings.json" -> settingsText = zip.readBytes().decodeToString()
                        item.name.startsWith("photos/") && !item.isDirectory -> photos++
                        item.name.startsWith("documents/") && !item.isDirectory -> documents++
                        item.name.startsWith("worker_photos/") && !item.isDirectory -> workerPhotos++
                    }
                    zip.closeEntry()
                    item = zip.nextEntry
                }
            }
            check(hasDb) { "Backup contains no database" }
            checkSchemaCompatible(settingsText)
            val dbFile = File(tmpDir, "database.db")
            checkDatabaseIntegrity(dbFile)
            val inside = readBackupDatabase(dbFile)
            val check = BackupCheck(
                fileName = entry.fileName,
                checkedAt = System.currentTimeMillis(),
                tables = inside.tables,
                photos = photos,
                documents = documents,
                workerPhotos = workerPhotos,
                items = inside.items,
                records = inside.records,
                madeAt = source.lastModified()
            )
            return check
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    /** Timestamp of the last backup that passed a check, or null. */
    fun lastVerifiedTimestamp(): Long? =
        prefs("farm_prefs").getLong("last_verified_timestamp", -1L).takeIf { it > 0 }

    /** File name of the last backup that passed a check, or null. */
    fun lastVerifiedBackup(): String? =
        prefs("farm_prefs").getString("last_verified_backup", null)
            ?.takeIf { it.isNotBlank() && File(backupsDir(), it).isFile }

    /** Fully replaces db + photos + documents + settings from a backup zip. */
    suspend fun restore(backupFile: File): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching<Unit> {
            require(backupFile.isFile) { "Backup file not found" }
            // Extract to a temp dir FIRST: validates the zip (incl. per-entry path checks) and
            // never touches live data until every entry has been read successfully.
            val tmpDir = File(context.cacheDir, "restore_tmp").apply { deleteRecursively(); mkdirs() }
            var hasDb = false
            var hasWorkerPhotos = false
            ZipInputStream(FileInputStream(backupFile)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val target = when {
                        entry.name == "database.db" -> { hasDb = true; File(tmpDir, "database.db") }
                        entry.name.startsWith("photos/") && !entry.isDirectory ->
                            File(tmpDir, entry.name)
                        entry.name.startsWith("documents/") && !entry.isDirectory ->
                            File(tmpDir, entry.name)
                        entry.name == "worker_photos" || entry.name.startsWith("worker_photos/") -> {
                            hasWorkerPhotos = true
                            if (entry.isDirectory) null else File(tmpDir, entry.name)
                        }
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
            checkSchemaCompatible(File(tmpDir, "settings.json").takeIf { it.exists() }?.readText())
            // Validate and rewrite paths in the extracted DB BEFORE anything live is destroyed
            val extractedDb = File(tmpDir, "database.db")
            checkDatabaseIntegrity(extractedDb)
            // A valid but foreign or newer database must not replace live data (B2.9-r).
            readBackupDatabase(extractedDb)
            rewriteRestoredPaths(extractedDb)

            // Commit phase — the Room singleton dies on close(); caller restarts the process
            farmDatabase.close()
            val dbFile = context.getDatabasePath("farm.db")
            // Stage the new db as a sibling tmp file, then swap by rename (atomic-ish).
            val stagedDb = File(dbFile.parentFile, "farm.db.restore_tmp")
            File(tmpDir, "database.db").copyTo(stagedDb, overwrite = true)
            // Legacy zips may carry -wal/-shm; they are never restored (a torn pair corrupts),
            // the main file was checkpointed at backup time and is self-consistent.
            // Also drop a stale rollback journal (-journal): after the rename below no
            // process holds the new file, so a leftover journal would be replayed onto
            // the freshly restored database, rolling back its content.
            listOf(
                File(dbFile.path + "-wal"),
                File(dbFile.path + "-shm"),
                File(dbFile.path + "-journal")
            ).forEach { it.delete() }
            if (!stagedDb.renameTo(dbFile)) {
                stagedDb.copyTo(dbFile, overwrite = true)
                stagedDb.delete()
            }
            swapDir(File(tmpDir, "photos"), File(context.filesDir, "FarmData/Photos"))
            swapDir(File(tmpDir, "documents"), File(context.filesDir, "FarmData/Documents"))
            if (hasWorkerPhotos) {
                swapDir(File(tmpDir, "worker_photos"), File(context.filesDir, "FarmData/WorkerPhotos"))
            }
            File(tmpDir, "settings.json").takeIf { it.exists() }?.let { applySettings(JSONObject(it.readText())) }
            tmpDir.deleteRecursively()
        }.onFailure { e ->
            Timber.e(e, "restore failed")
        }
    }

    /** Copies a user-picked ZIP (OpenDocument) into the private Backups folder so it can be restored. */
    suspend fun importBackup(uri: Uri): Result<BackupEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            var name = "backup-imported-$stamp.zip"
            var n = 1
            while (File(backupsDir(), name).exists()) name = "backup-imported-$stamp-${n++}.zip"
            val target = File(backupsDir(), name)
            val input = context.contentResolver.openInputStream(uri) ?: error("Could not open backup file")
            input.use { src -> FileOutputStream(target).use { out -> src.copyTo(out) } }
            BackupEntry(target.name, target.absolutePath, target.length(), target.lastModified())
        }.onFailure { e ->
            Timber.e(e, "importBackup failed")
        }
    }

    /** Saves a copy of an existing backup ZIP to a user-picked document (CreateDocument). */
    suspend fun saveBackupCopy(entry: BackupEntry, uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching<Unit> {
            val source = File(entry.absolutePath)
            require(source.isFile) { "Backup file not found" }
            val output = context.contentResolver.openOutputStream(uri) ?: error("Could not open destination")
            output.use { out -> FileInputStream(source).use { it.copyTo(out) } }
        }.onFailure { e ->
            Timber.e(e, "saveBackupCopy failed")
        }
    }

    // ---- internals ----

    /**
     * Paths in an old Smart Farm backup point at the old applicationId's files directory.
     * Rewrite photo/thumbnail/document/worker-photo paths to this app's filesDir by file name.
     */
    private fun rewriteRestoredPaths(dbFile: File) {
        val base = context.filesDir
        fun rebase(old: String?, subdir: String): String? {
            if (old.isNullOrBlank()) return old
            val name = File(old).name
            if (name.isBlank()) return old
            return File(File(base, subdir), name).absolutePath
        }
        fun hasTable(db: SQLiteDatabase, table: String): Boolean =
            db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name = ?", arrayOf(table)).use { it.moveToFirst() }
        fun hasColumn(db: SQLiteDatabase, table: String, column: String): Boolean =
            db.rawQuery("PRAGMA table_info(`$table`)", null).use { c ->
                var found = false
                while (c.moveToNext()) {
                    if (c.getString(1) == column) { found = true; break }
                }
                found
            }
        SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            if (hasTable(db, "photos") && hasColumn(db, "photos", "localUri") && hasColumn(db, "photos", "thumbnailUri")) {
                val photoUpdates = mutableListOf<Triple<String, String?, String?>>()
                db.rawQuery("SELECT id, localUri, thumbnailUri FROM photos", null).use { c ->
                    while (c.moveToNext()) {
                        photoUpdates.add(Triple(c.getString(0), rebase(c.getString(1), "FarmData/Photos"), rebase(c.getString(2), "FarmData/Photos")))
                    }
                }
                photoUpdates.forEach { (id, local, thumb) ->
                    db.execSQL("UPDATE photos SET localUri = ?, thumbnailUri = ? WHERE id = ?", arrayOf(local, thumb, id))
                }
            }
            if (hasTable(db, "documents") && hasColumn(db, "documents", "storedPath")) {
                val docUpdates = mutableListOf<Pair<String, String?>>()
                db.rawQuery("SELECT id, storedPath FROM documents", null).use { c ->
                    while (c.moveToNext()) {
                        docUpdates.add(c.getString(0) to rebase(c.getString(1), "FarmData/Documents"))
                    }
                }
                docUpdates.forEach { (id, path) ->
                    db.execSQL("UPDATE documents SET storedPath = ? WHERE id = ?", arrayOf(path, id))
                }
            }
            // Restored rows must not auto-push; the first-sync dialog asks before upload.
            for (table in listOf("assets", "activities", "tasks", "photos", "treatment_holds")) {
                if (hasTable(db, table) && hasColumn(db, table, "rev")) {
                    db.execSQL("UPDATE `$table` SET rev = NULL")
                }
            }
            // G23 weighing samples share the row store; clear only their revs so a restored
            // farm offers them through the first-sync dialog like every other record.
            if (hasTable(db, "ext_rows") && hasColumn(db, "ext_rows", "rev")) {
                db.execSQL("UPDATE ext_rows SET rev = NULL WHERE entity = ?", arrayOf("weigh_sample"))
            }
            if (hasTable(db, "sync_outbox")) db.execSQL("DELETE FROM sync_outbox")
            if (hasTable(db, "sync_kv")) {
                db.execSQL("INSERT OR REPLACE INTO sync_kv(`key`, value) VALUES('first_sync_prompt', '1')")
            }
            if (hasTable(db, "workers") && hasColumn(db, "workers", "photo")) {
                val workerUpdates = mutableListOf<Pair<String, String?>>()
                db.rawQuery("SELECT id, photo FROM workers WHERE photo IS NOT NULL", null).use { c ->
                    while (c.moveToNext()) {
                        workerUpdates.add(c.getString(0) to rebase(c.getString(1), "FarmData/WorkerPhotos"))
                    }
                }
                workerUpdates.forEach { (id, path) ->
                    db.execSQL("UPDATE workers SET photo = ? WHERE id = ?", arrayOf(path, id))
                }
            }
        }
    }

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

    private fun checkSchemaCompatible(settingsText: String?) {
        if (settingsText.isNullOrBlank()) return // legacy backups predate the marker — allow
        val recorded = JSONObject(settingsText).optInt(KEY_SCHEMA_VERSION, -1)
        if (recorded > CURRENT_SCHEMA_VERSION) {
            throw IllegalStateException(
                "Backup was made by a newer app version (schema $recorded > $CURRENT_SCHEMA_VERSION)"
            )
        }
    }

    private data class DatabaseInside(val tables: Int, val items: Int, val records: Int)

    /** What is in a backup database: it must be ours, and a schema this app can open. */
    private fun readBackupDatabase(dbFile: File): DatabaseInside =
        SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val version = db.version
            check(version <= CURRENT_SCHEMA_VERSION) {
                "Backup was made by a newer app version (schema $version > $CURRENT_SCHEMA_VERSION)"
            }
            val names = mutableSetOf<String>()
            db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'", null).use { c ->
                while (c.moveToNext()) names.add(c.getString(0))
            }
            // Our own tables: a valid sqlite file from something else is not a Farmeez backup.
            check("assets" in names && "activities" in names) {
                "This file is not a Farmeez backup"
            }
            fun rows(table: String): Int =
                db.rawQuery("SELECT count(*) FROM $table", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            DatabaseInside(tables = names.size, items = rows("assets"), records = rows("activities"))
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
            backups.drop(MAX_BACKUPS).forEach {
                File(it.absolutePath).delete()
                // The mark only means something while its file is here.
                if (it.fileName == prefs("farm_prefs").getString("last_verified_backup", null)) {
                    prefs("farm_prefs").edit()
                        .remove("last_verified_timestamp")
                        .remove("last_verified_backup")
                        .apply()
                }
            }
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
        const val CURRENT_SCHEMA_VERSION = FARM_DATABASE_VERSION // single source: FarmDatabase version
    }
}
