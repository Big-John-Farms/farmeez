package com.farmos.mobile.feature.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.domain.CompleteTaskUseCase
import com.farmos.mobile.data.SeedDataInitializer
import com.farmos.mobile.data.domain.RecordUndoManager
import com.farmos.mobile.data.prefs.UserPrefs
import com.farmos.mobile.data.prefs.UserPrefsRepository
import com.farmos.mobile.data.sync.HubStatus
import com.farmos.mobile.data.sync.PairingRepository
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.relation.ActivityWithDetails
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.data.repository.TaskRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Design 5 Today checklist: late first, then to do, then done. Tapping the
 * check circle finishes a job and shows an undo bar for 10 seconds.
 */
@HiltViewModel
class TodayViewModel @Inject constructor(
    private val taskRepository: TaskRepository,
    private val completeTaskUseCase: CompleteTaskUseCase,
    private val recordUndoManager: RecordUndoManager,
    private val pairingRepository: PairingRepository,
    private val prefsRepository: UserPrefsRepository,
    private val seedDataInitializer: SeedDataInitializer,
    assetRepository: AssetRepository,
    activityRepository: ActivityRepository
) : ViewModel() {

    val hubStatus: StateFlow<HubStatus> = pairingRepository.observeStatus()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HubStatus())

    val prefs: StateFlow<UserPrefs> = prefsRepository.prefs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPrefs())

    /** HC2: the "Connect to Farmeez Hub" card can be put away until the next launch. */
    fun dismissHubCard() {
        viewModelScope.launch { prefsRepository.setHubCardDismissed(true) }
    }

    /** start the offline sample farm demo from the unpaired card. */
    fun startDemo() {
        viewModelScope.launch {
            // Only an empty phone may enter demo: its exit clears only sample rows.
            if (seedDataInitializer.seedDemo()) {
                prefsRepository.setDemoMode(true)
                prefsRepository.setHubCardDismissed(true)
            }
        }
    }


    private val zone = ZoneId.systemDefault()
    private val today: LocalDate = LocalDate.now(zone)
    private val startOfDay = today.atStartOfDay(zone).toInstant().toEpochMilli()
    private val endOfDay = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    data class TodayExtra(
        val animals: Int = 0,
        val plants: Int = 0,
        val fields: Int = 0,
        val upcoming: List<TaskEntity> = emptyList(),
        val recent: List<ActivityWithDetails> = emptyList()
    )

    val extra: StateFlow<TodayExtra> = combine(
        assetRepository.getActive(),
        taskRepository.getUpcoming(endOfDay),
        activityRepository.getAll()
    ) { assets, upcoming, activities ->
        TodayExtra(
            animals = assets.count { it.type == AssetType.ANIMAL },
            plants = assets.count { it.type == AssetType.PLANT },
            fields = assets.count { it.type == AssetType.FIELD },
            upcoming = upcoming.sortedBy { it.dueDate ?: Long.MAX_VALUE }.take(5),
            recent = activities.take(4)
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayExtra())

    data class TodayState(
        val late: List<TaskEntity> = emptyList(),
        val todo: List<TaskEntity> = emptyList(),
        val done: List<TaskEntity> = emptyList()
    )

    val state: StateFlow<TodayState> = combine(
        taskRepository.getToday(startOfDay, endOfDay),
        taskRepository.getOverdue(System.currentTimeMillis()),
        taskRepository.getByStatus(TaskStatus.COMPLETED)
    ) { todayTasks, overdue, completed ->
        val doneToday = completed
            .filter { task ->
                val at = task.completedAt
                at != null && at >= startOfDay && at < endOfDay
            }
            .sortedByDescending { it.completedAt }
        TodayState(
            late = overdue.sortedBy { it.dueDate ?: Long.MAX_VALUE },
            todo = todayTasks.filter { it.status != TaskStatus.COMPLETED }
                .sortedBy { it.dueDate ?: Long.MAX_VALUE },
            done = doneToday
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayState())

    private val _undo = MutableStateFlow<TaskEntity?>(null)
    val undo: StateFlow<TaskEntity?> = _undo.asStateFlow()
    private var undoTimer: Job? = null

    /** Finishes the task and offers undo for 10 seconds. */
    fun finish(task: TaskEntity) {
        viewModelScope.launch {
            val snapshot = taskRepository.getByIdOnce(task.id) ?: return@launch
            completeTaskUseCase(task.id)
            _undo.value = snapshot
            undoTimer?.cancel()
            undoTimer = viewModelScope.launch {
                delay(10_000)
                _undo.value = null
            }
        }
    }

    /** Restores the snapshot taken before finishing (status, completed times, notes). */
    fun undoFinish() {
        val snapshot = _undo.value ?: return
        undoTimer?.cancel()
        _undo.value = null
        viewModelScope.launch {
            taskRepository.update(snapshot)
        }
    }

    val recordUndo: StateFlow<RecordUndoManager.PendingUndo?> = recordUndoManager.undo

    /** B6: Undo the just-recorded activity (deletes activity, quantities and photos). */
    fun undoRecord() = recordUndoManager.undo()

    fun todayLabel(): Long = startOfDay
    fun endLabel(): Long = endOfDay
}
