package com.farmos.mobile.feature.workers

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.form.SavedFormField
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
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    private var workerId: String? = null

    // SRP A3.3: typed worker fields survive turning the device and activity recreation.
    private val _name = SavedFormField(savedStateHandle, KEY_WORKER_NAME, "")
    val name: StateFlow<String> = _name.flow
    private val _nickname = SavedFormField(savedStateHandle, KEY_WORKER_NICKNAME, "")
    val nickname: StateFlow<String> = _nickname.flow
    private val _phone = SavedFormField(savedStateHandle, KEY_WORKER_PHONE, "")
    val phone: StateFlow<String> = _phone.flow
    private val _role = SavedFormField(savedStateHandle, KEY_WORKER_ROLE, "")
    val role: StateFlow<String> = _role.flow
    private val _photo = SavedFormField(savedStateHandle, KEY_WORKER_PHOTO, "")
    val photo: StateFlow<String> = _photo.flow
    private val _personalData = SavedFormField(savedStateHandle, KEY_WORKER_DATA, "")
    val personalData: StateFlow<String> = _personalData.flow
    private val _active = SavedFormField(savedStateHandle, KEY_WORKER_ACTIVE, true)
    val active: StateFlow<Boolean> = _active.flow

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    /**
     * Loads the worker being edited (null = new worker, fields cleared). Re-entering
     * composition after turning the device calls this again with the same id; the
     * restored form is kept instead of reloading over the farmer's typing.
     */
    fun load(id: String?) {
        val loaded = savedStateHandle.get<Boolean>(KEY_WORKER_LOADED) == true
        val loadedId = savedStateHandle.get<String>(KEY_WORKER_LOADED_ID).orEmpty()
        if (loaded && loadedId == id.orEmpty()) {
            workerId = id
            return
        }
        workerId = id
        savedStateHandle[KEY_WORKER_LOADED] = true
        savedStateHandle[KEY_WORKER_LOADED_ID] = id.orEmpty()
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
            // A saved form starts fresh the next time the editor opens.
            savedStateHandle[KEY_WORKER_LOADED] = false
            _saved.value = true
        }
    }
}

// SRP A3.3: SavedStateHandle keys for the worker form.
private const val KEY_WORKER_NAME = "worker_form_name"
private const val KEY_WORKER_NICKNAME = "worker_form_nickname"
private const val KEY_WORKER_PHONE = "worker_form_phone"
private const val KEY_WORKER_ROLE = "worker_form_role"
private const val KEY_WORKER_PHOTO = "worker_form_photo"
private const val KEY_WORKER_DATA = "worker_form_personal_data"
private const val KEY_WORKER_ACTIVE = "worker_form_active"
private const val KEY_WORKER_LOADED = "worker_form_loaded"
private const val KEY_WORKER_LOADED_ID = "worker_form_loaded_id"