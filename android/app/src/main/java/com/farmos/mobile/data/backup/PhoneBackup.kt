package com.farmos.mobile.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.farmos.mobile.data.prefs.UserPrefsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import timber.log.Timber

// A2.7 (G31) phone-only backup. The farmer picks a folder with the Android folder picker
// (ACTION_OPEN_DOCUMENT_TREE); the app keeps that permission and remembers the folder, writes
// one backup ZIP there a week, reminds after 7 days without one, and restores on another phone
// from a file in that folder. No network is needed and nothing leaves the phone.
// The chosen folder lives in DataStore (not Room), so no database migration is needed.
object PhoneBackup {
    const val FILE_PREFIX = "farmeez-backup-"
    const val FILE_SUFFIX = ".zip"
    const val FILE_MIME = "application/zip"

    /** Keep two months of weekly files in the farmer's folder. */
    const val KEEP_FILES = 8
    const val WEEK_MS = 7L * 24 * 60 * 60 * 1000

    private const val NAME_PATTERN = "yyyyMMdd-HHmmss"

    /** `farmeez-backup-20261223-105959.zip` */
    fun fileNameAt(epochMillis: Long): String =
        FILE_PREFIX + SimpleDateFormat(NAME_PATTERN, Locale.US).format(Date(epochMillis)) + FILE_SUFFIX

    fun isBackupFileName(name: String?): Boolean =
        name != null && name.startsWith(FILE_PREFIX) && name.endsWith(FILE_SUFFIX)

    /** The time written in a backup file name, or null when it is not one of ours. */
    fun timeOfFileName(name: String): Long? {
        if (!isBackupFileName(name)) return null
        val stamp = name.removePrefix(FILE_PREFIX).removeSuffix(FILE_SUFFIX)
        return runCatching { SimpleDateFormat(NAME_PATTERN, Locale.US).parse(stamp)?.time }.getOrNull()
    }

    /** True after 7 days without a folder backup (and when none was ever made). */
    fun isReminderDue(lastBackupAt: Long?, now: Long): Boolean =
        lastBackupAt == null || lastBackupAt <= 0L || now - lastBackupAt >= WEEK_MS
}

/** One backup file inside the farmer's folder. */
data class FolderBackupFile(
    val name: String,
    val uri: Uri,
    val sizeBytes: Long,
    val lastModified: Long
)

/** What the remembered folder looks like right now. */
sealed interface PhoneBackupFolder {
    data object None : PhoneBackupFolder
    data class Ready(
        val folder: Uri,
        val displayName: String,
        val files: List<FolderBackupFile>,
        val lastBackupAt: Long?
    ) : PhoneBackupFolder
    /** The folder is gone, revoked or unreadable (SD card out, permission removed). */
    data class Gone(val folder: Uri, val displayName: String?) : PhoneBackupFolder
}

enum class PhoneBackupProblem { FOLDER_GONE, UNWRITABLE, FAILED }

class PhoneBackupException(
    val problem: PhoneBackupProblem,
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

/**
 * The small part of a document tree this feature needs, behind an interface so the
 * backup logic can be tested without a real folder picker.
 */
interface BackupFolderIo {
    fun canRead(folder: Uri): Boolean
    fun displayName(folder: Uri): String?
    fun list(folder: Uri): List<FolderBackupFile>
    fun write(folder: Uri, name: String, source: File): Uri
    fun read(file: FolderBackupFile): InputStream
    fun delete(file: FolderBackupFile)
}

/** SAF implementation over a persisted document tree (SD card, USB drive, folder). */
@Singleton
class SafBackupFolderIo @Inject constructor(
    @ApplicationContext private val context: Context
) : BackupFolderIo {

    private fun resolver() = context.contentResolver

    private fun treeDocument(folder: Uri): Uri =
        DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))

    override fun canRead(folder: Uri): Boolean =
        resolver().persistedUriPermissions.any { it.uri == folder && it.isReadPermission }

    override fun displayName(folder: Uri): String? = runCatching {
        resolver().query(
            treeDocument(folder),
            arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null
        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()

    override fun list(folder: Uri): List<FolderBackupFile> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(
            folder, DocumentsContract.getTreeDocumentId(folder)
        )
        val out = mutableListOf<FolderBackupFile>()
        resolver().query(
            children,
            arrayOf(
                Document.COLUMN_DOCUMENT_ID,
                Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_SIZE,
                Document.COLUMN_LAST_MODIFIED
            ),
            null, null, null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                if (!PhoneBackup.isBackupFileName(name)) continue
                out.add(
                    FolderBackupFile(
                        name = name,
                        uri = DocumentsContract.buildDocumentUriUsingTree(folder, cursor.getString(0)),
                        sizeBytes = cursor.getLong(2),
                        lastModified = cursor.getLong(3)
                    )
                )
            }
        } ?: throw FileNotFoundException("Backup folder not found")
        return out
    }

    override fun write(folder: Uri, name: String, source: File): Uri {
        val created = DocumentsContract.createDocument(
            resolver(), treeDocument(folder), PhoneBackup.FILE_MIME, name
        ) ?: throw IOException("Could not create $name in the folder")
        try {
            resolver().openOutputStream(created, "w")?.use { out ->
                source.inputStream().use { it.copyTo(out) }
            } ?: throw IOException("Could not write $name")
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver(), created) }
            throw e
        }
        return created
    }

    override fun read(file: FolderBackupFile): InputStream =
        resolver().openInputStream(file.uri) ?: throw FileNotFoundException(file.name)

    override fun delete(file: FolderBackupFile) {
        DocumentsContract.deleteDocument(resolver(), file.uri)
    }
}

/**
 * Phone-only backup to the farmer's folder: choose, weekly file, restore.
 * The ZIP itself is the existing whole-farm backup (database + photos + documents + settings),
 * so a file from this folder restores like one from the app's own Backups list.
 */
@Singleton
class PhoneBackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefsRepository: UserPrefsRepository,
    private val folderIo: BackupFolderIo,
    private val backupRepository: BackupRepository
) {

    suspend fun folderState(): PhoneBackupFolder = withContext(Dispatchers.IO) {
        val prefs = prefsRepository.prefs.first()
        val folder = prefs.backupFolderUri?.takeIf { it.isNotBlank() }?.let(Uri::parse)
            ?: return@withContext PhoneBackupFolder.None
        val name = prefs.backupFolderName ?: folderIo.displayName(folder)
        if (!folderIo.canRead(folder)) return@withContext PhoneBackupFolder.Gone(folder, name)
        val files = try {
            folderIo.list(folder)
        } catch (e: Exception) {
            Timber.w(e, "Phone backup folder is unreadable")
            return@withContext PhoneBackupFolder.Gone(folder, name)
        }
        val newestFileAt = files.mapNotNull { PhoneBackup.timeOfFileName(it.name) }.maxOrNull()
        val last = maxOf(prefs.phoneBackupAt, newestFileAt ?: 0L).takeIf { it > 0L }
        PhoneBackupFolder.Ready(
            folder = folder,
            displayName = name ?: folder.toString(),
            files = files.sortedByDescending { PhoneBackup.timeOfFileName(it.name) ?: it.lastModified },
            lastBackupAt = last
        )
    }

    /** Keeps the folder picker's permission and remembers the folder. */
    suspend fun chooseFolder(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            try {
                resolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (e: SecurityException) {
                // Some folders are read-only: a read permission still lets a restore work.
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val name = folderIo.displayName(uri) ?: uri.lastPathSegment ?: uri.toString()
            prefsRepository.setBackupFolder(uri.toString(), name)
            name
        }
    }

    suspend fun forgetFolder() {
        prefsRepository.setBackupFolder(null, null)
    }

    /** Writes one dated backup file into the folder and prunes old ones. */
    suspend fun backupNow(now: Long = System.currentTimeMillis()): Result<FolderBackupFile> =
        withContext(Dispatchers.IO) {
            val state = folderState()
            if (state !is PhoneBackupFolder.Ready) {
                return@withContext Result.failure(
                    PhoneBackupException(PhoneBackupProblem.FOLDER_GONE, "The backup folder is gone")
                )
            }
            runCatching {
                // The same whole-farm ZIP as the app's own backup list; a copy stays on the phone.
                val zip = backupRepository.createBackup().getOrThrow()
                val name = PhoneBackup.fileNameAt(now)
                folderIo.write(state.folder, name, zip)
                prune(state.folder, keepName = name)
                prefsRepository.setPhoneBackupAt(now)
                runCatching { folderIo.list(state.folder) }.getOrNull()
                    ?.firstOrNull { it.name == name }
                    ?: FolderBackupFile(name, Uri.EMPTY, zip.length(), now)
            }.recoverCatching { e ->
                throw e.asPhoneBackupProblem()
            }
        }

    /**
     * The weekly job: writes a file only when the last one is 7 days old or older.
     * Null means "nothing was due"; no folder means there is nothing to do.
     */
    suspend fun weeklyBackupIfDue(now: Long = System.currentTimeMillis()): Result<FolderBackupFile?> =
        withContext(Dispatchers.IO) {
            when (val state = folderState()) {
                PhoneBackupFolder.None -> Result.success(null)
                is PhoneBackupFolder.Gone -> Result.failure(
                    PhoneBackupException(PhoneBackupProblem.FOLDER_GONE, "The backup folder is gone")
                )
                is PhoneBackupFolder.Ready ->
                    if (!PhoneBackup.isReminderDue(state.lastBackupAt, now)) Result.success(null)
                    else backupNow(now)
            }
        }

    /**
     * Copies one file from the folder into the app's own Backups list, so the normal
     * check-then-confirm restore flow can be used for it (counts shown before asking).
     */
    suspend fun importForRestore(file: FolderBackupFile): Result<BackupEntry> =
        withContext(Dispatchers.IO) {
            runCatching {
                val tmp = File(context.cacheDir, "phone_backup_import.zip")
                try {
                    folderIo.read(file).use { input ->
                        tmp.outputStream().use { out -> input.copyTo(out) }
                    }
                    backupRepository.importBackup(Uri.fromFile(tmp)).getOrThrow()
                } finally {
                    tmp.delete()
                }
            }.recoverCatching { e ->
                throw e.asPhoneBackupProblem()
            }
        }

    private fun prune(folder: Uri, keepName: String) {
        val files = runCatching { folderIo.list(folder) }.getOrNull() ?: return
        val ordered = files.sortedByDescending { PhoneBackup.timeOfFileName(it.name) ?: it.lastModified }
        val keep = ordered.take(PhoneBackup.KEEP_FILES).map { it.name }.toSet() + keepName
        ordered.filter { it.name !in keep }.forEach { old ->
            runCatching { folderIo.delete(old) }
                .onFailure { Timber.w(it, "Could not prune %s", old.name) }
        }
    }

    private fun Throwable.asPhoneBackupProblem(): PhoneBackupException = when (this) {
        is PhoneBackupException -> this
        is SecurityException, is FileNotFoundException ->
            PhoneBackupException(PhoneBackupProblem.FOLDER_GONE, message ?: "The backup folder is gone", this)
        is IOException ->
            PhoneBackupException(PhoneBackupProblem.UNWRITABLE, message ?: "Could not write to the folder", this)
        else -> PhoneBackupException(PhoneBackupProblem.FAILED, message ?: "Unknown error", this)
    }
}
