package com.farmos.mobile.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.farmos.mobile.data.local.FARM_DATABASE_VERSION
import com.farmos.mobile.data.local.FarmDatabase
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Before
import org.junit.Test
import org.junit.Assume
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupV4RestoreTest {
    @Before
    fun requireSupportedHost() {
        // D8: MigrationTestHelper needs a host SQLite path; the release gate runs on Linux.
        Assume.assumeFalse(
            "Room migration fixture requires a POSIX host path",
            System.getProperty("os.name").orEmpty().startsWith("Windows")
        )
    }

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        FarmDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun restoreV4ZipRewritesOldAppPathsAndRestoresWorkerPhotos() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val oldBase = "/data/user/0/com.example.old/files/FarmData"
        // Build a v4 database with rows pointing at the old Smart Farm app's files dir.
        val oldDb = "smart-farm-v4"
        helper.createDatabase(oldDb, 4).use { db ->
            db.execSQL("INSERT INTO assets (id, type, name, status, isArchived, isSynced, createdAt, updatedAt) VALUES ('a1', 'PLANT', 'Mango', 'HEALTHY', 0, 0, 1, 1)")
            db.execSQL("INSERT INTO workers (id, name, active, photo) VALUES ('w1', 'Worker', 1, '$oldBase/WorkerPhotos/worker.jpg')")
            db.execSQL("INSERT INTO activities (id, assetId, activityType, startedAt, isSuperseded, isSynced, createdAt) VALUES ('act1', 'a1', 'PLANT', 1, 0, 0, 1)")
            db.execSQL("INSERT INTO photos (id, assetId, localUri, thumbnailUri, takenAt) VALUES ('p1', 'a1', '$oldBase/Photos/old.jpg', '$oldBase/Photos/old_thumb.jpg', 1)")
            db.execSQL("INSERT INTO documents (id, assetId, filename, storedPath, docType, sizeBytes, addedAt) VALUES ('d1', 'a1', 'doc.pdf', '$oldBase/Documents/doc.pdf', 'MANUAL', 3, 1)")
        }
        // The class-based MigrationTestHelper leaves a stray connection open on the
        // default farm.db path. If it stays open it can leave a hot farm.db-journal
        // behind; once restore swaps farm.db, that journal is replayed onto the
        // swapped-in database and rolls it back to its pre-restore (empty) content,
        // losing the restored schema/rows. Force-close the stray connection.
        SQLiteDatabase.openDatabase(context.getDatabasePath("farm.db").absolutePath, null, SQLiteDatabase.OPEN_READWRITE).close()
        val sourceDb = context.getDatabasePath(oldDb)
        val zipFile = File(context.cacheDir, "smart-farm-v4.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zip ->
            zip.putNextEntry(ZipEntry("database.db"))
            sourceDb.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
            listOf("photos/old.jpg", "photos/old_thumb.jpg", "documents/doc.pdf", "worker_photos/worker.jpg").forEach { name ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(("data:" + name).toByteArray())
                zip.closeEntry()
            }
            zip.putNextEntry(ZipEntry("settings.json"))
            zip.write("""{"schemaVersion":4,"activity_picker":{}}""".toByteArray())
            zip.closeEntry()
        }

        val room = Room.databaseBuilder(context, FarmDatabase::class.java, "farm.db")
            .addMigrations(*FarmDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val repo = BackupRepository(context, room)
        val result = runBlocking { repo.restore(zipFile) }
        assertTrue(result.exceptionOrNull()?.message, result.isSuccess)

        val files = context.filesDir
        // Read-write: a read-only connection may be refused when SQLite must set up its WAL index files.
        SQLiteDatabase.openDatabase(context.getDatabasePath("farm.db").absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.rawQuery("SELECT localUri, thumbnailUri FROM photos WHERE id='p1'", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(File(files, "FarmData/Photos/old.jpg").absolutePath, c.getString(0))
                assertEquals(File(files, "FarmData/Photos/old_thumb.jpg").absolutePath, c.getString(1))
            }
            db.rawQuery("SELECT storedPath FROM documents WHERE id='d1'", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(File(files, "FarmData/Documents/doc.pdf").absolutePath, c.getString(0))
            }
            db.rawQuery("SELECT photo FROM workers WHERE id='w1'", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(File(files, "FarmData/WorkerPhotos/worker.jpg").absolutePath, c.getString(0))
            }
        }
        assertTrue(File(files, "FarmData/Photos/old.jpg").isFile)
        assertTrue(File(files, "FarmData/WorkerPhotos/worker.jpg").isFile)

        // New backups carry worker photos and the current schema marker.
        val recreated = Room.databaseBuilder(context, FarmDatabase::class.java, "farm.db")
            .addMigrations(*FarmDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val newRepo = BackupRepository(context, recreated)
        val backup = runBlocking { newRepo.createBackup() }.getOrThrow()
        ZipInputStream(backup.inputStream()).use { zip ->
            val names = mutableListOf<String>()
            var settings: String? = null
            while (true) {
                val e = zip.nextEntry ?: break
                names.add(e.name)
                if (e.name == "settings.json") settings = zip.readBytes().decodeToString()
            }
            assertTrue(names.contains("worker_photos/worker.jpg"))
            assertTrue(settings!!.contains("\"schemaVersion\":$FARM_DATABASE_VERSION"))
        }

        // Import + save-a-copy helpers accept external file URIs.
        val external = File(context.cacheDir, "external-backup.zip").apply { writeBytes(backup.readBytes()) }
        val imported = runBlocking { newRepo.importBackup(Uri.fromFile(external)) }.getOrThrow()
        assertTrue(File(imported.absolutePath).isFile)
        val saved = File(context.cacheDir, "exported-copy.zip")
        val savedResult = runBlocking { newRepo.saveBackupCopy(imported, Uri.fromFile(saved)) }
        assertTrue(savedResult.exceptionOrNull()?.message, savedResult.isSuccess)
        assertTrue(saved.readBytes().contentEquals(File(imported.absolutePath).readBytes()))

        // Checking a backup reads it without touching live data and records the verified copy.
        val entry = newRepo.listBackups().first { it.fileName == backup.name }
        val check = runBlocking { newRepo.verifyBackup(entry) }.getOrThrow()
        assertEquals(entry.fileName, check.fileName)
        assertTrue("tables counted", check.tables > 0)
        assertEquals(check.checkedAt, newRepo.lastVerifiedTimestamp())
        assertEquals(entry.fileName, newRepo.lastVerifiedBackup())
        // A damaged zip fails the check and leaves the last verified copy unchanged.
        val damaged = File(context.cacheDir, "damaged-backup.zip")
        ZipOutputStream(FileOutputStream(damaged)).use { zip ->
            zip.putNextEntry(ZipEntry("database.db"))
            zip.write("not a database".toByteArray())
            zip.closeEntry()
        }
        val badEntry = BackupEntry(damaged.name, damaged.absolutePath, damaged.length(), damaged.lastModified())
        val bad = runBlocking { newRepo.verifyBackup(badEntry) }
        assertTrue("damaged backup is rejected", bad.isFailure)
        assertEquals(check.checkedAt, newRepo.lastVerifiedTimestamp())
        assertEquals(entry.fileName, newRepo.lastVerifiedBackup())
        // A backup made by a newer schema is refused before any restore.
        val newer = File(context.cacheDir, "newer-backup.zip")
        ZipOutputStream(FileOutputStream(newer)).use { zip ->
            zip.putNextEntry(ZipEntry("database.db"))
            zip.write(backup.readBytes()) // any bytes; schema check runs after the zip read
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("settings.json"))
            zip.write("""{"schemaVersion":${FARM_DATABASE_VERSION + 1}}""".toByteArray())
            zip.closeEntry()
        }
        val newerEntry = BackupEntry(newer.name, newer.absolutePath, newer.length(), newer.lastModified())
        assertTrue(runBlocking { newRepo.verifyBackup(newerEntry) }.isFailure)
    }

    @Test
    fun restoreV3ZipKeepsExistingWorkerPhotosAndSkipsMissingColumns() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val oldDb = "smart-farm-v3"
        helper.createDatabase(oldDb, 3).use { db ->
            db.execSQL("INSERT INTO assets (id, type, name, status, isArchived, isSynced, createdAt, updatedAt) VALUES ('a1', 'PLANT', 'Old', 'HEALTHY', 0, 0, 1, 1)")
            db.execSQL("INSERT INTO activities (id, assetId, activityType, startedAt, isSuperseded, isSynced, createdAt) VALUES ('act1', 'a1', 'PLANT', 1, 0, 0, 1)")
            db.execSQL("INSERT INTO photos (id, assetId, localUri, thumbnailUri, takenAt) VALUES ('p1', 'a1', '/data/user/0/com.example.old/files/FarmData/Photos/v3.jpg', '/data/user/0/com.example.old/files/FarmData/Photos/v3_thumb.jpg', 1)")
            db.execSQL("INSERT INTO documents (id, assetId, filename, storedPath, docType, sizeBytes, addedAt) VALUES ('d1', 'a1', 'doc.pdf', '/data/user/0/com.example.old/files/FarmData/Documents/v3.pdf', 'MANUAL', 3, 1)")
        }
        // The class-based MigrationTestHelper leaves a stray connection open on the
        // default farm.db path. If it stays open it can leave a hot farm.db-journal
        // behind; once restore swaps farm.db, that journal is replayed onto the
        // swapped-in database and rolls it back to its pre-restore (empty) content,
        // losing the restored schema/rows. Force-close the stray connection.
        SQLiteDatabase.openDatabase(context.getDatabasePath("farm.db").absolutePath, null, SQLiteDatabase.OPEN_READWRITE).close()
        val liveWorkerPhoto = File(context.filesDir, "FarmData/WorkerPhotos/worker.jpg").apply {
            parentFile?.mkdirs()
            writeBytes("keep".toByteArray())
        }
        val zipFile = File(context.cacheDir, "smart-farm-v3.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zip ->
            zip.putNextEntry(ZipEntry("database.db"))
            context.getDatabasePath(oldDb).inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
            listOf("photos/v3.jpg", "photos/v3_thumb.jpg", "documents/v3.pdf").forEach { name ->
                zip.putNextEntry(ZipEntry(name))
                zip.write("data".toByteArray())
                zip.closeEntry()
            }
            zip.putNextEntry(ZipEntry("settings.json"))
            zip.write("""{"schemaVersion":3}""".toByteArray())
            zip.closeEntry()
        }
        val room = Room.databaseBuilder(context, FarmDatabase::class.java, "farm.db")
            .addMigrations(*FarmDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val repo = BackupRepository(context, room)
        val result = runBlocking { repo.restore(zipFile) }
        assertTrue(result.exceptionOrNull()?.message, result.isSuccess)
        assertTrue("existing worker photos must survive an older ZIP", liveWorkerPhoto.isFile)
        // Read-write: a read-only connection may be refused when SQLite must set up its WAL index files.
        SQLiteDatabase.openDatabase(context.getDatabasePath("farm.db").absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.rawQuery("SELECT localUri FROM photos WHERE id='p1'", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(File(context.filesDir, "FarmData/Photos/v3.jpg").absolutePath, c.getString(0))
            }
        }
    }

    @Test
    fun restoreRefusesAForeignDatabaseAndKeepsLiveData() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val room = Room.databaseBuilder(context, FarmDatabase::class.java, "farm.db")
            .addMigrations(*FarmDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        // Live data exists before the foreign restore is tried.
        room.openHelper.writableDatabase.execSQL(
            "INSERT INTO assets (id, type, name, status, isArchived, isSynced, createdAt, updatedAt) VALUES ('live1', 'PLANT', 'Live', 'HEALTHY', 0, 0, 1, 1)"
        )
        val repo = BackupRepository(context, room)

        val foreign = File(context.cacheDir, "foreign-restore.db")
        SQLiteDatabase.openOrCreateDatabase(foreign, null).use { db ->
            db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, body TEXT)")
        }
        val zipFile = File(context.cacheDir, "foreign-restore.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zip ->
            zip.putNextEntry(ZipEntry("database.db"))
            foreign.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("settings.json"))
            zip.write("""{"schemaVersion":$FARM_DATABASE_VERSION}""".toByteArray())
            zip.closeEntry()
        }
        val entry = BackupEntry(zipFile.name, zipFile.absolutePath, zipFile.length(), zipFile.lastModified())

        // The check refuses it, and so does the restore: live data stays untouched.
        assertTrue("foreign backup is refused by the check", runBlocking { repo.verifyBackup(entry) }.isFailure)
        val result = runBlocking { repo.restore(File(entry.absolutePath)) }
        assertTrue("foreign backup is refused by the restore", result.isFailure)
        SQLiteDatabase.openDatabase(context.getDatabasePath("farm.db").absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.rawQuery("SELECT count(*) FROM assets WHERE id='live1'", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1, c.getInt(0))
            }
        }
    }

    @Test
    fun inspectBackupShowsItemsRecordsAndDateWithoutMarkingVerified() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val room = Room.databaseBuilder(context, FarmDatabase::class.java, "farm.db")
            .addMigrations(*FarmDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        room.openHelper.writableDatabase.execSQL(
            "INSERT INTO assets (id, type, name, status, isArchived, isSynced, createdAt, updatedAt) VALUES ('a1', 'PLANT', 'Mango', 'HEALTHY', 0, 0, 1, 1)"
        )
        room.openHelper.writableDatabase.execSQL(
            "INSERT INTO activities (id, assetId, activityType, startedAt, isSuperseded, isSynced, createdAt) VALUES ('act1', 'a1', 'PLANT', 1, 0, 0, 1)"
        )
        val repo = BackupRepository(context, room)
        val backup = runBlocking { repo.createBackup() }.getOrThrow()
        val entry = repo.listBackups().first { it.fileName == backup.name }

        val check = runBlocking { repo.inspectBackup(entry) }.getOrThrow()
        assertEquals(entry.fileName, check.fileName)
        assertEquals(1, check.items)
        assertEquals(1, check.records)
        assertTrue("the date made is carried", check.madeAt > 0)
        // Inspecting does not record the verified copy; only the Check button does.
        assertEquals(null, repo.lastVerifiedBackup())
        assertEquals(null, repo.lastVerifiedTimestamp())
    }

    @Test
    fun verifyBackupRefusesForeignAndNewerDatabasesAndForgetsAPrunedMark() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val room = Room.databaseBuilder(context, FarmDatabase::class.java, "farm.db")
            .addMigrations(*FarmDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val repo = BackupRepository(context, room)

        fun zip(name: String, dbFile: File, settings: String?): BackupEntry {
            val zipFile = File(context.cacheDir, name)
            ZipOutputStream(FileOutputStream(zipFile)).use { zip ->
                zip.putNextEntry(ZipEntry("database.db"))
                dbFile.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                if (settings != null) {
                    zip.putNextEntry(ZipEntry("settings.json"))
                    zip.write(settings.toByteArray())
                    zip.closeEntry()
                }
            }
            return BackupEntry(zipFile.name, zipFile.absolutePath, zipFile.length(), zipFile.lastModified())
        }

        // A real but empty Farmeez database: accepted, and it honestly says 0.
        val emptyName = "empty-farmeez"
        Room.databaseBuilder(context, FarmDatabase::class.java, emptyName)
            .addMigrations(*FarmDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
            .apply { openHelper.writableDatabase }
            .close()
        val emptyDb = context.getDatabasePath(emptyName)
        val emptyCheck = runBlocking {
            repo.verifyBackup(zip("empty-backup.zip", emptyDb, """{"schemaVersion":$FARM_DATABASE_VERSION}"""))
        }.getOrThrow()
        assertEquals(0, emptyCheck.items)
        assertEquals(0, emptyCheck.records)
        assertTrue("the schema tables are counted", emptyCheck.tables > 0)

        // A foreign sqlite file is not a Farmeez backup, even with a current marker.
        val foreign = File(context.cacheDir, "foreign.db")
        SQLiteDatabase.openOrCreateDatabase(foreign, null).use { db ->
            db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, body TEXT)")
        }
        val foreignEntry = zip("foreign-backup.zip", foreign, """{"schemaVersion":$FARM_DATABASE_VERSION}""")
        assertTrue("foreign database is refused", runBlocking { repo.verifyBackup(foreignEntry) }.isFailure)

        // The database's own schema version is checked, not only settings.json.
        val newer = File(context.cacheDir, "newer.db")
        emptyDb.copyTo(newer, overwrite = true)
        SQLiteDatabase.openDatabase(newer.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.version = FARM_DATABASE_VERSION + 1
        }
        val newerEntry = zip("newer-db-backup.zip", newer, """{"schemaVersion":1}""")
        assertTrue("newer database is refused", runBlocking { repo.verifyBackup(newerEntry) }.isFailure)

        // The verified mark goes when that file is pruned.
        val backupsDir = File(context.filesDir, "Backups").apply { mkdirs() }
        repeat(5) { i ->
            File(backupsDir, "backup-old-$i.zip").apply { writeText("x") }.setLastModified(1_000L + i)
        }
        val prefs = context.getSharedPreferences("farm_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString("last_verified_backup", "backup-old-0.zip")
            .putLong("last_verified_timestamp", 5L).apply()
        runBlocking { repo.createBackup() }.getOrThrow()
        assertEquals(null, repo.lastVerifiedBackup())
        assertEquals(null, repo.lastVerifiedTimestamp())
        assertEquals(null, prefs.getString("last_verified_backup", null))
    }
}
