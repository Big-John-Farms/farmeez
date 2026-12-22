package com.farmos.mobile.feature.workers

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.entity.WorkerEntity
import com.farmos.mobile.data.repository.WorkerRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// docs/02 §11 — Add/Edit Worker: Name → Phone → Role → Photo → Personal data → Active → Save.
@HiltViewModel
class AddWorkerViewModel @Inject constructor(
    private val workerRepository: WorkerRepository,
    @ApplicationContext private val context: Context,
    // Kept for parity with route-scoped VMs; the editor screen passes the id
    // explicitly via load() because it is hosted inside the extension's own
    // navigation entry rather than a typed route.
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private var workerId: String? = null

    private val _name = MutableStateFlow("")
    val name: StateFlow<String> = _name.asStateFlow()
    private val _nickname = MutableStateFlow("")
    val nickname: StateFlow<String> = _nickname.asStateFlow()
    private val _phone = MutableStateFlow("")
    val phone: StateFlow<String> = _phone.asStateFlow()
    private val _role = MutableStateFlow("")
    val role: StateFlow<String> = _role.asStateFlow()
    private val _photo = MutableStateFlow("")
    val photo: StateFlow<String> = _photo.asStateFlow()
    private val _personalData = MutableStateFlow("")
    val personalData: StateFlow<String> = _personalData.asStateFlow()
    private val _active = MutableStateFlow(true)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    /** Loads the worker being edited (null = new worker, fields cleared). */
    fun load(id: String?) {
        workerId = id
        _saved.value = false
        if (id == null) {
            _name.value = ""
            _nickname.value = ""
            _phone.value = ""
            _role.value = ""
            _photo.value = ""
            _personalData.value = ""
            _active.value = true
            return
        }
        viewModelScope.launch {
            val worker = workerRepository.getById(id)
            if (worker != null && workerId == id) {
                _name.value = worker.name
                _nickname.value = worker.nickname.orEmpty()
                _phone.value = worker.phone.orEmpty()
                _role.value = worker.role.orEmpty()
                _photo.value = worker.photo.orEmpty()
                _personalData.value = worker.personalData.orEmpty()
                _active.value = worker.active
            }
        }
    }

    fun setName(value: String) { _name.value = value }
    fun setNickname(value: String) { _nickname.value = value }
    fun setPhone(value: String) { _phone.value = value }
    fun setRole(value: String) { _role.value = value }
    fun setPhoto(value: String) { _photo.value = value }
    fun setPersonalData(value: String) { _personalData.value = value }
    fun setActive(value: Boolean) { _active.value = value }

    /** Copies a picked image (gallery GetContent) into app-private WorkerPhotos/, stored as a path. */
    fun importPhoto(uri: Uri) {
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) {
                val dir = File(context.filesDir, "FarmData/WorkerPhotos").apply { mkdirs() }
                val out = File(dir, "worker_${System.currentTimeMillis()}.jpg")
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        out.outputStream().use { input.copyTo(it) }
                    }
                }
                out.absolutePath
            }
            _photo.value = path
        }
    }

    fun removePhoto() { _photo.value = "" }

    fun canSave(): Boolean = _name.value.isNotBlank()

    fun save() {
        if (!canSave()) return
        viewModelScope.launch {
            val existing = workerId?.let { id -> workerRepository.getById(id) }
            if (existing != null) {
                workerRepository.update(
                    existing.copy(
                        name = _name.value.trim(),
                        nickname = _nickname.value.trim().ifBlank { null },
                        phone = _phone.value.trim().ifBlank { null },
                        role = _role.value.trim().ifBlank { null },
                        photo = _photo.value.trim().ifBlank { null },
                        personalData = _personalData.value.trim().ifBlank { null },
                        active = _active.value
                    )
                )
            } else {
                workerRepository.insert(
                    WorkerEntity(
                        name = _name.value.trim(),
                        nickname = _nickname.value.trim().ifBlank { null },
                        phone = _phone.value.trim().ifBlank { null },
                        role = _role.value.trim().ifBlank { null },
                        photo = _photo.value.trim().ifBlank { null },
                        personalData = _personalData.value.trim().ifBlank { null },
                        active = _active.value
                    )
                )
            }
            _saved.value = true
        }
    }
}