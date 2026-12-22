package com.farmos.mobile.feature.tasks

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskPriority
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.data.repository.TaskRepository
import com.farmos.mobile.extension.TaskSelection
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// docs/02 §10 — Create Task: Title → Asset (optional) → Priority → Due Date → Save.
// Extra fields (assignment, reminder) are contributed by optional extensions
// through the TaskFieldsEntry hook; the values they choose are passed to
// save(). When editing, the existing task's stored values are exposed as the
// initial selection so a plain edit preserves them untouched.
@HiltViewModel
class AddTaskViewModel @Inject constructor(
    private val taskRepository: TaskRepository,
    savedStateHandle: SavedStateHandle,
    assetRepository: AssetRepository
) : ViewModel() {

    private val taskId: String? = savedStateHandle["taskId"]
    private val isEditing: Boolean get() = taskId != null

    // build56 — the Add-Task header switches to Edit Task when preloaded.
    val editingTitleRes: Int get() = if (isEditing) com.farmos.mobile.R.string.task_edit else com.farmos.mobile.R.string.task_add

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

    // Selection holder for contributed fields (assignment/reminder). Lives in
    // the view model so it survives navigation to the extension's own screens
    // and back; seeded from the edited task's stored values in loadForEdit().
    val extensionSelection = TaskSelection()

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    private val _assets = MutableStateFlow<List<AssetEntity>>(emptyList())
    val assets: StateFlow<List<AssetEntity>> = _assets.asStateFlow()

    init {
        viewModelScope.launch {
            assetRepository.getActive().collect { assets ->
                _assets.value = assets
            }
        }
    }

    fun setTitle(value: String) { _title.value = value }
    fun setDescription(value: String) { _description.value = value }
    fun setAssetId(value: String?) { _assetId.value = value }
    fun setPriority(value: TaskPriority) { _priority.value = value }
    fun setDueDate(value: Long) { _dueDate.value = value }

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
            extensionSelection.assignedId = task.assignedWorkerId
            extensionSelection.reminderOn = task.reminderDate != null
            extensionSelection.reminderAt = task.reminderDate ?: System.currentTimeMillis()
        }
    }

    /**
     * [assignedId] / [reminderAt] come from the contributed-fields selection
     * holder on screen (seeded from the existing values above), so plain
     * edits keep whatever an extension build stored on the task.
     */
    fun save(assignedId: String?, reminderAt: Long?) {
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
                        assignedWorkerId = assignedId,
                        dueDate = _dueDate.value,
                        reminderDate = reminderAt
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
            assignedWorkerId = assignedId,
            dueDate = _dueDate.value,
            reminderDate = reminderAt
        )
        viewModelScope.launch {
            taskRepository.insert(task)
            _saved.value = true
        }
    }
}
