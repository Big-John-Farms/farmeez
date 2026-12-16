package app.farmeez.go.feature.workers

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.farmeez.go.data.local.entity.WorkerEntity
import app.farmeez.go.data.repository.WorkerRepository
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

// docs/02 §11 — Add/Edit Worker: Name → Phone → Role → Photo → Personal data → Pay → Active → Save.
@HiltViewModel
class AddWorkerViewModel @Inject constructor(
    private val workerRepository: WorkerRepository,
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val workerId: String? = savedStateHandle["workerId"]

    private val _name = MutableStateFlow("")
    val name: StateFlow<String> = _name.asStateFlow()
    private val _phone = MutableStateFlow("")
    val phone: StateFlow<String> = _phone.asStateFlow()
    private val _role = MutableStateFlow("")
    val role: StateFlow<String> = _role.asStateFlow()
    private val _photo = MutableStateFlow("")
    val photo: StateFlow<String> = _photo.asStateFlow()
    private val _personalData = MutableStateFlow("")
    val personalData: StateFlow<String> = _personalData.asStateFlow()
    private val _payType = MutableStateFlow("")
    val payType: StateFlow<String> = _payType.asStateFlow()
    private val _payRate = MutableStateFlow("")
    val payRate: StateFlow<String> = _payRate.asStateFlow()
    private val _active = MutableStateFlow(true)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    init {
        if (workerId != null) {
            viewModelScope.launch {
                val worker = workerRepository.getById(workerId)
                if (worker != null) {
                    _name.value = worker.name
                    _phone.value = worker.phone.orEmpty()
                    _role.value = worker.role.orEmpty()
                    _photo.value = worker.photo.orEmpty()
                    _personalData.value = worker.personalData.orEmpty()
                    _payType.value = worker.payType.orEmpty()
                    _payRate.value = worker.payRate?.let { formatRate(it) }.orEmpty()
                    _active.value = worker.active
                }
            }
        }
    }

    fun setName(value: String) { _name.value = value }
    fun setPhone(value: String) { _phone.value = value }
    fun setRole(value: String) { _role.value = value }
    fun setPhoto(value: String) { _photo.value = value }
    fun setPersonalData(value: String) { _personalData.value = value }
    fun setPayType(value: String) { _payType.value = value }
    fun setPayRate(value: String) { _payRate.value = value }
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
            val parsedRate = _payRate.value.trim().toDoubleOrNull()
            val existing = workerId?.let { id -> workerRepository.getById(id) }
            if (existing != null) {
                workerRepository.update(
                    existing.copy(
                        name = _name.value.trim(),
                        phone = _phone.value.trim().ifBlank { null },
                        role = _role.value.trim().ifBlank { null },
                        photo = _photo.value.trim().ifBlank { null },
                        personalData = _personalData.value.trim().ifBlank { null },
                        payType = _payType.value.trim().ifBlank { null },
                        payRate = parsedRate,
                        active = _active.value
                    )
                )
            } else {
                workerRepository.insert(
                    WorkerEntity(
                        name = _name.value.trim(),
                        phone = _phone.value.trim().ifBlank { null },
                        role = _role.value.trim().ifBlank { null },
                        photo = _photo.value.trim().ifBlank { null },
                        personalData = _personalData.value.trim().ifBlank { null },
                        payType = _payType.value.trim().ifBlank { null },
                        payRate = parsedRate,
                        active = _active.value
                    )
                )
            }
            _saved.value = true
        }
    }

    private fun formatRate(rate: Double): String =
        if (rate % 1.0 == 0.0) rate.toLong().toString() else rate.toString()
}