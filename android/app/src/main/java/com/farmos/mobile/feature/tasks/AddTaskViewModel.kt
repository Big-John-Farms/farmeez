package com.farmos.mobile.feature.tasks

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.form.SavedFormField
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
// SRP A3.3: SavedStateHandle keys for the task form.
private const val KEY_TASK_TITLE = "task_form_title"
private const val KEY_TASK_DESC = "task_form_description"
private const val KEY_TASK_ASSET = "task_form_asset"
private const val KEY_TASK_PRIORITY = "task_form_priority"
private const val KEY_TASK_DUE = "task_form_due"
private const val KEY_TASK_DUE_USER_SET = "task_form_due_user_set"
private const val KEY_TASK_TITLE_USER_SET = "task_form_title_user_set"
private const val KEY_TASK_DESC_USER_SET = "task_form_desc_user_set"
private const val KEY_TASK_ASSET_USER_SET = "task_form_asset_user_set"
private const val KEY_TASK_PRIORITY_USER_SET = "task_form_priority_user_set"
private const val KEY_TASK_LOADED = "task_form_loaded"

@HiltViewModel
class AddTaskViewModel @Inject constructor(
    private val taskRepository: TaskRepository,
    private val savedStateHandle: SavedStateHandle,
    assetRepository: AssetRepository
) : ViewModel() {

    private val taskId: String? = savedStateHandle["taskId"]
    private val isEditing: Boolean get() = taskId != null

    // build56 — the Add-Task header switches to Edit Task when preloaded.
    val editingTitleRes: Int get() = if (isEditing) com.farmos.mobile.R.string.task_edit else com.farmos.mobile.R.string.task_add

    // SRP A3.3: typed fields live in SavedStateHandle so turning the device keeps them.
    private val _title = SavedFormField(savedStateHandle, KEY_TASK_TITLE, "")
    val title: StateFlow<String> = _title.flow
    private val _description = SavedFormField(savedStateHandle, KEY_TASK_DESC, "")
    val description: StateFlow<String> = _description.flow
    private val _assetId = MutableStateFlow(
        savedStateHandle.get<String>(KEY_TASK_ASSET)?.takeIf { it.isNotEmpty() }
    )
    val assetId: StateFlow<String?> = _assetId.asStateFlow()
    private val _priority = MutableStateFlow(
        savedStateHandle.get<String>(KEY_TASK_PRIORITY)?.let { raw ->
            runCatching { enumValueOf<TaskPriority>(raw) }.getOrNull()
        } ?: TaskPriority.NORMAL
    )
    val priority: StateFlow<TaskPriority> = _priority.asStateFlow()
    private val _dueDate = SavedFormField(
        savedStateHandle,
        KEY_TASK_DUE,
        (savedStateHandle.get<Long>("dueDate") ?: 0L).takeIf { it > 0L } ?: System.currentTimeMillis()
    )
    val dueDate: StateFlow<Long> = _dueDate.flow

    // G39: track whether the farmer has typed a due date, so loadForEdit() never overwrites it.
    private val _dueDateUserSet = MutableStateFlow(
        savedStateHandle.get<Boolean>(KEY_TASK_DUE_USER_SET) ?: false
    )
    val dueDateUserSet: StateFlow<Boolean> = _dueDateUserSet.asStateFlow()

    // G42: the same guard for the other form fields, so a stored task that
    // finishes loading never overwrites edits the farmer already made.
    private val _titleUserSet = MutableStateFlow(
        savedStateHandle.get<Boolean>(KEY_TASK_TITLE_USER_SET) ?: false
    )
    val titleUserSet: StateFlow<Boolean> = _titleUserSet.asStateFlow()
    private val _descriptionUserSet = MutableStateFlow(
        savedStateHandle.get<Boolean>(KEY_TASK_DESC_USER_SET) ?: false
    )
    val descriptionUserSet: StateFlow<Boolean> = _descriptionUserSet.asStateFlow()
    private val _assetIdUserSet = MutableStateFlow(
        savedStateHandle.get<Boolean>(KEY_TASK_ASSET_USER_SET) ?: false
    )
    val assetIdUserSet: StateFlow<Boolean> = _assetIdUserSet.asStateFlow()
    private val _priorityUserSet = MutableStateFlow(
        savedStateHandle.get<Boolean>(KEY_TASK_PRIORITY_USER_SET) ?: false
    )
    val priorityUserSet: StateFlow<Boolean> = _priorityUserSet.asStateFlow()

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

    fun setTitle(value: String) {
        _title.value = value
        _titleUserSet.value = true
        savedStateHandle[KEY_TASK_TITLE_USER_SET] = true
    }
    fun setDescription(value: String) {
        _description.value = value
        _descriptionUserSet.value = true
        savedStateHandle[KEY_TASK_DESC_USER_SET] = true
    }
    fun setAssetId(value: String?) {
        _assetId.value = value
        _assetIdUserSet.value = true
        savedStateHandle[KEY_TASK_ASSET] = value.orEmpty()
        savedStateHandle[KEY_TASK_ASSET_USER_SET] = true
    }
    fun setPriority(value: TaskPriority) {
        _priority.value = value
        _priorityUserSet.value = true
        savedStateHandle[KEY_TASK_PRIORITY] = value.name
        savedStateHandle[KEY_TASK_PRIORITY_USER_SET] = true
    }
    fun setDueDate(value: Long) {
        _dueDate.value = value
        _dueDateUserSet.value = true
        savedStateHandle[KEY_TASK_DUE_USER_SET] = true
    }

    fun canSave(): Boolean = _title.value.isNotBlank()

    init {
        // A restored form already holds the farmer's edits; do not reload the stored task over them.
        if (taskId != null && savedStateHandle.get<Boolean>(KEY_TASK_LOADED) != true) {
            loadForEdit()
        }
    }

    // build56 — prefill every field when editing an existing task.
    private fun loadForEdit() {
        val id = taskId ?: return
        // G42: capture the initial contributed-field selection before the load
        // suspends. If the farmer changes a field while the task is loading,
        // the loaded value must not replace that edit.
        val initialAssignedId = extensionSelection.assignedId
        val initialReminderOn = extensionSelection.reminderOn
        val initialReminderAt = extensionSelection.reminderAt
        viewModelScope.launch {
            val task = taskRepository.getByIdOnce(id) ?: return@launch
            // G42: never overwrite a field the farmer already edited.
            if (!_titleUserSet.value) {
                _title.value = task.title
            }
            if (!_descriptionUserSet.value) {
                _description.value = task.description.orEmpty()
            }
            if (!_assetIdUserSet.value) {
                _assetId.value = task.assetId
                savedStateHandle[KEY_TASK_ASSET] = task.assetId.orEmpty()
            }
            if (!_priorityUserSet.value) {
                _priority.value = task.priority
                savedStateHandle[KEY_TASK_PRIORITY] = task.priority.name
            }
            // G39: never overwrite a due date the farmer typed while the stored task loads.
            if (!_dueDateUserSet.value) {
                _dueDate.value = task.dueDate ?: System.currentTimeMillis()
            }
            if (extensionSelection.assignedId == initialAssignedId) {
                extensionSelection.assignedId = task.assignedWorkerId
            }
            if (extensionSelection.reminderOn == initialReminderOn) {
                extensionSelection.reminderOn = task.reminderDate != null
            }
            if (extensionSelection.reminderAt == initialReminderAt) {
                extensionSelection.reminderAt = task.reminderDate ?: System.currentTimeMillis()
            }
            savedStateHandle[KEY_TASK_LOADED] = true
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
