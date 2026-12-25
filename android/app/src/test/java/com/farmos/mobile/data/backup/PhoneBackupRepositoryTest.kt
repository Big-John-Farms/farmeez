package com.farmos.mobile.data.backup

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.prefs.UserPrefsRepository
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A2.7 (G31) phone-only backup with a fake folder (no folder picker in a unit test):
 * the chosen folder is remembered, a file lands there, it is only refreshed after 7 days,
 * old files are pruned, a lost folder is said in plain words, and a file from the folder
 * restores every record on a "new phone".
 */
@RunWith(RobolectricTestRunner::class)
// A plain Application, not FarmApplication: the real app seeds five demo assets in a
// background coroutine on first launch, and that seed can land in farm.db after this
// test's setUp has emptied it (7 assets instead of the 2 seeded here). The test builds
// every dependency itself, so it needs no Hilt graph or first-launch work.
@Config(sdk = [34], application = Application::class)
class PhoneBackupRepositoryTest {

    private val day = TimeUnit.DAYS.toMillis(1)
    private val t0 = 1_766_470_000_000L // a fixed moment; file names truncate to seconds
    private val folder: Uri = Uri.parse("content://test.docs/tree/backups")

    private lateinit var context: Context
    private lateinit var folderDir: File
    private lateinit var fakeIo: FakeFolderIo
    private lateinit var room: FarmDatabase
    private lateinit var backupRepository: BackupRepository
    private lateinit var prefs: UserPrefsRepository
    private lateinit var repo: PhoneBackupRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        folderDir = File(context.cacheDir, "chosen-folder").apply { mkdirs() }
        fakeIo = FakeFolderIo(folderDir)
        // Robolectric can share one files dir across test methods: start from an empty farm.
        context.deleteDatabase("farm.db")
        room = Room.databaseBuilder(context, FarmDatabase::class.java, "farm.db")
            .addMigrations(*FarmDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        backupRepository = BackupRepository(context, room)
        prefs = UserPrefsRepository(context)
        // The DataStore delegate is one instance per test sandbox, so a previous test's
        // values can still be there. Start every test from "no folder, no backup".
        runBlocking {
            prefs.setBackupFolder(null, null)
            prefs.setPhoneBackupAt(0L)
        }
        repo = PhoneBackupRepository(context, prefs, fakeIo, backupRepository)
    }

    @After
    fun tearDown() {
        // Each test gets its own files dir, but leaving a connection open keeps a hot
        // journal around until GC; close it so nothing is replayed into a later test.
        room.close()
    }

    private fun seedFarm() {
        room.openHelper.writableDatabase.execSQL(
            "INSERT INTO assets (id, type, name, status, isArchived, isSynced, createdAt, updatedAt) VALUES ('a1', 'PLANT', 'Mango', 'HEALTHY', 0, 0, 1, 1)"
        )
        room.openHelper.writableDatabase.execSQL(
            "INSERT INTO assets (id, type, name, status, isArchived, isSynced, createdAt, updatedAt) VALUES ('a2', 'ANIMAL', 'Cow', 'HEALTHY', 0, 0, 1, 1)"
        )
        repeat(3) { i ->
            room.openHelper.writableDatabase.execSQL(
                "INSERT INTO activities (id, assetId, activityType, startedAt, isSuperseded, isSynced, createdAt) VALUES ('act$i', 'a1', 'PLANT', 1, 0, 0, 1)"
            )
        }
    }

    private fun folderFiles(): List<File> =
        folderDir.listFiles().orEmpty().filter { it.isFile }.sortedBy { it.name }

    @Test
    fun chosenFolderIsRememberedAndABackupFileLandsInIt() = runBlocking {
        seedFarm()
        assertEquals(PhoneBackupFolder.None, repo.folderState())

        assertEquals("Test folder", repo.chooseFolder(folder).getOrThrow())
        val state = repo.folderState() as PhoneBackupFolder.Ready
        assertEquals("Test folder", state.displayName)
        assertTrue(state.files.isEmpty())

        val written = repo.backupNow(now = t0).getOrThrow()
        assertTrue(written.name, PhoneBackup.isBackupFileName(written.name))
        assertTrue(File(folderDir, written.name).isFile)
        assertEquals(t0, prefs.prefs.first().phoneBackupAt)

        val after = repo.folderState() as PhoneBackupFolder.Ready
        assertEquals(listOf(written.name), after.files.map { it.name })
        assertEquals(t0, after.lastBackupAt)
    }

    @Test
    fun weeklyFileIsWrittenOnlyAfterSevenDays() = runBlocking {
        seedFarm()
        repo.chooseFolder(folder).getOrThrow()
        repo.backupNow(now = t0).getOrThrow()
        assertEquals(1, folderFiles().size)

        assertNull("3 days: nothing due", repo.weeklyBackupIfDue(now = t0 + 3 * day).getOrThrow())
        assertEquals(1, folderFiles().size)

        assertNotNull("8 days: a new file", repo.weeklyBackupIfDue(now = t0 + 8 * day).getOrThrow())
        assertEquals(2, folderFiles().size)
        assertEquals(t0 + 8 * day, prefs.prefs.first().phoneBackupAt)
    }

    @Test
    fun theNewestFileInTheFolderCountsWhenTheSavedTimeIsLost() = runBlocking {
        seedFarm()
        repo.chooseFolder(folder).getOrThrow()
        repo.backupNow(now = t0).getOrThrow()
        // A new phone restores the folder but not the app's saved time.
        prefs.setPhoneBackupAt(0L)

        assertNull(repo.weeklyBackupIfDue(now = t0 + 3 * day).getOrThrow())
        assertNotNull(repo.weeklyBackupIfDue(now = t0 + 7 * day).getOrThrow())
    }

    @Test
    fun oldFilesArePrunedAndOtherFilesInTheFolderAreKept() = runBlocking {
        seedFarm()
        repeat(10) { i ->
            File(folderDir, "farmeez-backup-2025010${i}-120000.zip").writeText("old backup $i")
        }
        File(folderDir, "notes.txt").writeText("the farmer's own file")

        repo.chooseFolder(folder).getOrThrow()
        repo.backupNow(now = t0).getOrThrow()

        val backupFiles = folderFiles().filter { PhoneBackup.isBackupFileName(it.name) }
        assertEquals(PhoneBackup.KEEP_FILES, backupFiles.size)
        assertTrue("the new file is kept", backupFiles.any { it.name == PhoneBackup.fileNameAt(t0) })
        assertTrue("a foreign file is never deleted", File(folderDir, "notes.txt").isFile)
    }

    @Test
    fun aGoneFolderIsSaidInPlainWords() = runBlocking {
        seedFarm()
        repo.chooseFolder(folder).getOrThrow()

        fakeIo.canRead = false
        assertTrue("permission lost", repo.folderState() is PhoneBackupFolder.Gone)
        val refused = repo.backupNow(now = t0)
        assertEquals(
            PhoneBackupProblem.FOLDER_GONE,
            (refused.exceptionOrNull() as PhoneBackupException).problem
        )

        // Readable again, but the folder is really not there any more.
        fakeIo.canRead = true
        fakeIo.listFails = true
        assertTrue("folder missing", repo.folderState() is PhoneBackupFolder.Gone)
        assertEquals(
            PhoneBackupProblem.FOLDER_GONE,
            (repo.weeklyBackupIfDue(now = t0).exceptionOrNull() as PhoneBackupException).problem
        )
    }

    @Test
    fun aReadOnlyFolderIsSaidAsUnwritable() = runBlocking {
        seedFarm()
        repo.chooseFolder(folder).getOrThrow()
        fakeIo.writeFails = true
        val result = repo.backupNow(now = t0)
        assertEquals(
            PhoneBackupProblem.UNWRITABLE,
            (result.exceptionOrNull() as PhoneBackupException).problem
        )
    }

    @Test
    fun aFileFromTheFolderRestoresEveryRecordOnANewPhone() = runBlocking {
        seedFarm()
        repo.chooseFolder(folder).getOrThrow()
        val written = repo.backupNow(now = t0).getOrThrow()

        // The "new phone": the live farm is empty again.
        room.openHelper.writableDatabase.execSQL("DELETE FROM activities")
        room.openHelper.writableDatabase.execSQL("DELETE FROM assets")

        val imported = repo.importForRestore(written).getOrThrow()
        val check = backupRepository.inspectBackup(imported).getOrThrow()
        assertEquals(2, check.items)
        assertEquals(3, check.records)

        val restored = backupRepository.restore(File(imported.absolutePath))
        assertTrue(restored.exceptionOrNull()?.message, restored.isSuccess)
        SQLiteDatabase.openDatabase(
            context.getDatabasePath("farm.db").absolutePath, null, SQLiteDatabase.OPEN_READWRITE
        ).use { db ->
            db.rawQuery("SELECT count(*) FROM assets", null).use {
                assertTrue(it.moveToFirst()); assertEquals(2, it.getInt(0))
            }
            db.rawQuery("SELECT count(*) FROM activities", null).use {
                assertTrue(it.moveToFirst()); assertEquals(3, it.getInt(0))
            }
        }
        // The folder choice is a setting on this phone, so it survives a restore.
        assertTrue(repo.folderState() is PhoneBackupFolder.Ready)
    }

    /** A folder on a File dir: no folder picker is involved in these tests. */
    private class FakeFolderIo(private val dir: File) : BackupFolderIo {
        var canRead = true
        var listFails = false
        var writeFails = false

        override fun canRead(folder: Uri): Boolean = canRead

        override fun displayName(folder: Uri): String = "Test folder"

        override fun list(folder: Uri): List<FolderBackupFile> {
            if (listFails) throw FileNotFoundException("Backup folder not found")
            return dir.listFiles().orEmpty()
                .filter { it.isFile && PhoneBackup.isBackupFileName(it.name) }
                .sortedByDescending { it.name }
                .map { FolderBackupFile(it.name, Uri.fromFile(it), it.length(), it.lastModified()) }
        }

        override fun write(folder: Uri, name: String, source: File): Uri {
            if (writeFails) throw IOException("Read-only folder")
            val target = File(dir, name)
            source.copyTo(target, overwrite = true)
            return Uri.fromFile(target)
        }

        override fun read(file: FolderBackupFile): InputStream = File(file.uri.path!!).inputStream()

        override fun delete(file: FolderBackupFile) {
            File(file.uri.path!!).delete()
        }
    }
}
