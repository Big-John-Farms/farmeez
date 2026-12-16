package app.farmeez.go.feature.tasks

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.farmeez.go.data.local.entity.AssetEntity
import app.farmeez.go.data.local.entity.TaskEntity
import app.farmeez.go.data.local.entity.TaskPriority
import app.farmeez.go.data.local.entity.TaskStatus
import app.farmeez.go.data.local.entity.WorkerEntity
import app.farmeez.go.data.repository.AssetRepository
import app.farmeez.go.data.repository.TaskRepository
import app.farmeez.go.data.repository.WorkerRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// docs/02 §10 — Create Task: Title → Asset (optional) → Priority → Due Date → Assign Worker
// → Reminder → Save. dueDate defaults to today; reminder is an optional extra date.
// build56 — also edits an existing task when the route carries a taskId (prefill + update).
@HiltViewModel
class AddTaskViewModel @Inject constructor(
    private val taskRepository: TaskRepository,
    savedStateHandle: SavedStateHandle,
    assetRepository: AssetRepository,
    workerRepository: WorkerRepository
) : ViewModel() {

    private val taskId: String? = savedStateHandle["taskId"]
    private val isEditing: Boolean get() = taskId != null

    // build56 — the Add-Task header switches to Edit Task when preloaded.
    val editingTitleRes: Int get() = if (isEditing) app.farmeez.go.R.string.task_edit else app.farmeez.go.R.string.task_add

    private val _title = MutableStateFlow("")
    val title: StateFlow<String> = _title.asStateFlow()
    private val _description = MutableStateFlow("")
    val description: StateFlow<String> = _description.asStateFlow()
    private val _assetId = MutableStateFlow<String?>(null)
    val assetId: StateFlow<String?> = _assetId.asStateFlow()
    private val _priority = MutableStateFlow(TaskPriority.NORMAL)
    val priority: StateFlow<TaskPriority> = _priority.asStateFlow()
    private val _dueDate = MutableStateFlow(
        (savedStateHandle.get<Long>("dueDate") ?: 0L).takeIf { it > 0L } ?: System.currentTimeMillis()
    )
    val dueDate: StateFlow<Long> = _dueDate.asStateFlow()
    private val _assignedWorkerId = MutableStateFlow<String?>(null)
    val assignedWorkerId: StateFlow<String?> = _assignedWorkerId.asStateFlow()
    private val _reminderEnabled = MutableStateFlow(false)
    val reminderEnabled: StateFlow<Boolean> = _reminderEnabled.asStateFlow()
    private val _reminderDate = MutableStateFlow(System.currentTimeMillis())
    val reminderDate: StateFlow<Long> = _reminderDate.asStateFlow()

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    private val _assets = MutableStateFlow<List<AssetEntity>>(emptyList())
    val assets: StateFlow<List<AssetEntity>> = _assets.asStateFlow()
    private val _workers = MutableStateFlow<List<WorkerEntity>>(emptyList())
    val workers: StateFlow<List<WorkerEntity>> = _workers.asStateFlow()

    init {
        viewModelScope.launch {
            combine(assetRepository.getActive(), workerRepository.getActive()) { assets, workers ->
                assets to workers
            }.collect { (assets, workers) ->
                _assets.value = assets
                _workers.value = workers
            }
        }
    }

    fun setTitle(value: String) { _title.value = value }
    fun setDescription(value: String) { _description.value = value }
    fun setAssetId(value: String?) { _assetId.value = value }
    fun setPriority(value: TaskPriority) { _priority.value = value }
    fun setDueDate(value: Long) { _dueDate.value = value }
    fun setAssignedWorkerId(value: String?) { _assignedWorkerId.value = value }
    fun setReminderEnabled(value: Boolean) { _reminderEnabled.value = value }
    fun setReminderDate(value: Long) { _reminderDate.value = value }

    fun canSave(): Boolean = _title.value.isNotBlank()

    init {
        loadForEdit()
    }

    // build56 — prefill every field when editing an existing task.
    private fun loadForEdit() {
        val id = taskId ?: return
        viewModelScope.launch {
            val task = taskRepository.getById(id).first() ?: return@launch
            _title.value = task.title
            _description.value = task.description.orEmpty()
            _assetId.value = task.assetId
            _priority.value = task.priority
            _dueDate.value = task.dueDate ?: System.currentTimeMillis()
            _assignedWorkerId.value = task.assignedWorkerId
            _reminderEnabled.value = task.reminderDate != null
            _reminderDate.value = task.reminderDate ?: System.currentTimeMillis()
        }
    }

    fun save() {
        if (!canSave()) return
        if (isEditing) {
            viewModelScope.launch {
                val existing = taskRepository.getById(taskId!!).first() ?: return@launch
                taskRepository.update(
                    existing.copy(
                        title = _title.value.trim(),
                        description = _description.value.trim().ifBlank { null },
                        assetId = _assetId.value,
                        priority = _priority.value,
                        assignedWorkerId = _assignedWorkerId.value,
                        dueDate = _dueDate.value,
                        reminderDate = if (_reminderEnabled.value) _reminderDate.value else null
                    )
                )
                _saved.value = true
            }
            return
        }
        val task = TaskEntity(
            title = _title.value.trim(),
            description = _description.value.trim().ifBlank { null },
            assetId = _assetId.value,
            priority = _priority.value,
            status = TaskStatus.OPEN,
            assignedWorkerId = _assignedWorkerId.value,
            dueDate = _dueDate.value,
            reminderDate = if (_reminderEnabled.value) _reminderDate.value else null
        )
        viewModelScope.launch {
            taskRepository.insert(task)
            _saved.value = true
        }
    }
}