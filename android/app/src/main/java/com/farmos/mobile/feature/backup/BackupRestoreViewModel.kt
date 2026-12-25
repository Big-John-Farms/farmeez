package com.farmos.mobile.feature.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.MainActivity
import com.farmos.mobile.R
import com.farmos.mobile.data.backup.BackupCheck
import com.farmos.mobile.data.backup.BackupEntry
import com.farmos.mobile.data.backup.BackupRepository
import com.farmos.mobile.data.backup.FolderBackupFile
import com.farmos.mobile.data.backup.PhoneBackupException
import com.farmos.mobile.data.backup.PhoneBackupFolder
import com.farmos.mobile.data.backup.PhoneBackupProblem
import com.farmos.mobile.data.backup.PhoneBackupRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber

// docs/02 §16 — one-tap manual backup + destructive-confirm restore. Restore closes the Room
// singleton via the repository; the process restarts afterwards so Hilt rebuilds the DB.
@HiltViewModel
class BackupRestoreViewModel @Inject constructor(
    @ApplicationContext val context: Context,
    private val repository: BackupRepository,
    private val phoneBackupRepository: PhoneBackupRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow<BackupUiState>(BackupUiState.Loading)
    val uiState: StateFlow<BackupUiState> = _uiState.asStateFlow()

    // A2.7 (G31) — the farmer's own folder: remembered folder, files in it, last backup there.
    private val _phoneBackup = MutableStateFlow(PhoneBackupUi())
    val phoneBackup: StateFlow<PhoneBackupUi> = _phoneBackup.asStateFlow()

    private val _isWorking = MutableStateFlow(false)
    val isWorking: StateFlow<Boolean> = _isWorking.asStateFlow()

    // What is inside the backup the farmer is about to restore (items, records, date).
    private val _restoreInspect = MutableStateFlow<RestoreInspect>(RestoreInspect.Idle)
    val restoreInspect: StateFlow<RestoreInspect> = _restoreInspect.asStateFlow()

    private val _events = MutableSharedFlow<BackupEvent>()
    val events: SharedFlow<BackupEvent> = _events.asSharedFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.value = BackupUiState.Ready(
                entries = repository.listBackups(),
                lastBackupTimestamp = repository.lastBackupTimestamp(),
                lastVerifiedTimestamp = repository.lastVerifiedTimestamp(),
                lastVerifiedBackup = repository.lastVerifiedBackup()
            )
            _phoneBackup.value = when (val folder = phoneBackupRepository.folderState()) {
                PhoneBackupFolder.None -> PhoneBackupUi()
                is PhoneBackupFolder.Gone ->
                    PhoneBackupUi(folderName = folder.displayName, folderGone = true)
                is PhoneBackupFolder.Ready -> PhoneBackupUi(
                    folderName = folder.displayName,
                    files = folder.files,
                    lastBackupAt = folder.lastBackupAt
                )
            }
        }
    }

    /** The folder picker returned a tree the farmer chose; keep it and write the first file. */
    fun chooseFolder(uri: Uri) {
        if (_isWorking.value) return
        viewModelScope.launch {
            _isWorking.value = true
            val chosen = phoneBackupRepository.chooseFolder(uri)
            _isWorking.value = false
            chosen.fold(
                onSuccess = { name ->
                    refresh()
                    _events.emit(BackupEvent.PhoneFolderChosen(name))
                    backupToFolder()
                },
                onFailure = { e ->
                    refresh()
                    _events.emit(BackupEvent.PhoneBackupFailed(problemMessage(e)))
                }
            )
        }
    }

    fun backupToFolder() {
        if (_isWorking.value) return
        viewModelScope.launch {
            _isWorking.value = true
            val result = phoneBackupRepository.backupNow()
            _isWorking.value = false
            result.fold(
                onSuccess = { file ->
                    refresh()
                    _events.emit(BackupEvent.PhoneBackupCreated(file.name))
                },
                onFailure = { e ->
                    refresh()
                    _events.emit(BackupEvent.PhoneBackupFailed(problemMessage(e)))
                }
            )
        }
    }

    /** Restore one file from the folder: import it, then the normal confirm dialog takes over. */
    fun restoreFromFolder(file: FolderBackupFile) {
        if (_isWorking.value) return
        viewModelScope.launch {
            _isWorking.value = true
            val result = phoneBackupRepository.importForRestore(file)
            _isWorking.value = false
            result.fold(
                onSuccess = { entry -> _events.emit(BackupEvent.PhoneRestoreReady(entry)) },
                onFailure = { e ->
                    refresh()
                    _events.emit(BackupEvent.PhoneBackupFailed(problemMessage(e)))
                }
            )
        }
    }

    /** One plain sentence per problem; the raw exception text never reaches the screen. */
    private fun problemMessage(e: Throwable): String = when ((e as? PhoneBackupException)?.problem) {
        PhoneBackupProblem.FOLDER_GONE -> context.getString(R.string.phone_backup_folder_gone)
        PhoneBackupProblem.UNWRITABLE -> context.getString(R.string.phone_backup_unwritable)
        else -> context.getString(R.string.phone_backup_failed, e.message ?: "Unknown error")
    }

    fun backupNow() {
        if (_isWorking.value) return
        viewModelScope.launch {
            _isWorking.value = true
            val result = repository.createBackup()
            _isWorking.value = false
            result.fold(
                onSuccess = {
                    refresh()
                    _events.emit(BackupEvent.BackupCreated)
                },
                onFailure = { e ->
                    Timber.e(e, "manual backup failed")
                    _events.emit(BackupEvent.BackupFailed(e.message ?: "Unknown error"))
                }
            )
        }
    }

    fun importBackup(uri: Uri) {
        if (_isWorking.value) return
        viewModelScope.launch {
            _isWorking.value = true
            val result = repository.importBackup(uri)
            _isWorking.value = false
            result.fold(
                onSuccess = {
                    refresh()
                    _events.emit(BackupEvent.BackupImported)
                },
                onFailure = { e ->
                    Timber.e(e, "import backup failed")
                    _events.emit(BackupEvent.BackupImportFailed(e.message ?: "Unknown error"))
                }
            )
        }
    }

    fun saveCopy(entry: BackupEntry, uri: Uri) {
        if (_isWorking.value) return
        viewModelScope.launch {
            _isWorking.value = true
            val result = repository.saveBackupCopy(entry, uri)
            _isWorking.value = false
            result.fold(
                onSuccess = { _events.emit(BackupEvent.BackupSaved) },
                onFailure = { e ->
                    Timber.e(e, "save backup copy failed")
                    _events.emit(BackupEvent.BackupSaveFailed(e.message ?: "Unknown error"))
                }
            )
        }
    }

    fun verify(entry: BackupEntry) {
        if (_isWorking.value) return
        viewModelScope.launch {
            _isWorking.value = true
            val result = repository.verifyBackup(entry)
            _isWorking.value = false
            result.fold(
                onSuccess = { check ->
                    refresh()
                    _events.emit(BackupEvent.BackupVerified(check))
                },
                onFailure = { e ->
                    Timber.e(e, "verify backup failed")
                    _events.emit(BackupEvent.BackupVerifyFailed(e.message ?: "Unknown error"))
                }
            )
        }
    }

    fun restore(entry: BackupEntry) {
        if (_isWorking.value) return
        viewModelScope.launch {
            _isWorking.value = true
            val result = repository.restore(File(entry.absolutePath))
            if (result.isSuccess) {
                _events.emit(BackupEvent.RestoreSucceeded)
                restartApp()
            } else {
                _isWorking.value = false
                Timber.e(result.exceptionOrNull(), "restore failed")
                _events.emit(
                    BackupEvent.RestoreFailed(result.exceptionOrNull()?.message ?: "Unknown error")
                )
            }
        }
    }

    /** Reads what is inside one backup before the restore dialog asks. */
    fun inspectForRestore(entry: BackupEntry) {
        if (_isWorking.value) return
        _restoreInspect.value = RestoreInspect.Loading
        viewModelScope.launch {
            _restoreInspect.value = repository.inspectBackup(entry).fold(
                onSuccess = { RestoreInspect.Ready(it) },
                onFailure = { RestoreInspect.Failed(it.message ?: "Unknown error") }
            )
        }
    }

    fun cancelRestoreInspect() {
        _restoreInspect.value = RestoreInspect.Idle
    }

    // docs/02 §16 — the repository closed the Room DB to replace it; only a fresh process
    // reopens the replaced database cleanly.
    private fun restartApp() {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        Runtime.getRuntime().exit(0)
    }

    fun formatTimestamp(ts: Long?): String =
        ts?.let { SimpleDateFormat("d MMM yyyy HH:mm", Locale.getDefault()).format(Date(it)) }
            ?: context.getString(com.farmos.mobile.R.string.backup_none)

    fun formatSize(bytes: Long): String = when {
        bytes >= 1_048_576 -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
        bytes >= 1_024 -> String.format(Locale.US, "%.0f KB", bytes / 1_024.0)
        else -> "$bytes B"
    }
}

sealed interface BackupUiState {
    data object Loading : BackupUiState
    data class Ready(
        val entries: List<BackupEntry>,
        val lastBackupTimestamp: Long?,
        val lastVerifiedTimestamp: Long? = null,
        val lastVerifiedBackup: String? = null
    ) : BackupUiState
    data class Error(val message: String) : BackupUiState
}

sealed interface RestoreInspect {
    data object Idle : RestoreInspect
    data object Loading : RestoreInspect
    data class Ready(val check: BackupCheck) : RestoreInspect
    data class Failed(val message: String) : RestoreInspect
}

sealed interface BackupEvent {
    data object BackupCreated : BackupEvent
    data object BackupImported : BackupEvent
    data object BackupSaved : BackupEvent
    data class BackupVerified(val check: BackupCheck) : BackupEvent
    data class BackupVerifyFailed(val message: String) : BackupEvent
    data object RestoreSucceeded : BackupEvent
    data class BackupFailed(val message: String) : BackupEvent
    data class BackupImportFailed(val message: String) : BackupEvent
    data class BackupSaveFailed(val message: String) : BackupEvent
    data class RestoreFailed(val message: String) : BackupEvent
    data class PhoneFolderChosen(val name: String) : BackupEvent
    data class PhoneBackupCreated(val fileName: String) : BackupEvent
    data class PhoneBackupFailed(val message: String) : BackupEvent
    data class PhoneRestoreReady(val entry: BackupEntry) : BackupEvent
}

/** A2.7 (G31) — the farmer's folder on the Backup & Restore screen. */
data class PhoneBackupUi(
    val folderName: String? = null,
    val files: List<FolderBackupFile> = emptyList(),
    val lastBackupAt: Long? = null,
    val folderGone: Boolean = false
)
