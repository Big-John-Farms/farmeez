package com.farmos.mobile.feature.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.dao.NotificationDao
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.NotificationEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import timber.log.Timber

// docs/03 §4 — in-app notification center. Tap on a row marks it read and emits a deep
// navigation target (related task, or related asset resolved to its concrete type) that
// the NavHost collects to push TaskDetail/AssetDetail (build56).
@HiltViewModel
class NotificationsViewModel @Inject constructor(
    private val notificationDao: NotificationDao,
    private val assetDao: com.farmos.mobile.data.local.dao.AssetDao,
    private val taskDao: com.farmos.mobile.data.local.dao.TaskDao
) : ViewModel() {

    private val _uiState = MutableStateFlow<NotificationsUiState>(NotificationsUiState.Loading)
    val uiState: StateFlow<NotificationsUiState> = _uiState.asStateFlow()

    private val _unreadCount = MutableStateFlow(0)
    val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

    private val _openEvents = MutableSharedFlow<NotificationTarget>(extraBufferCapacity = 1)
    val openEvents: SharedFlow<NotificationTarget> = _openEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            notificationDao.getAll()
                .onStart { _uiState.value = NotificationsUiState.Loading }
                .catch { e -> _uiState.value = NotificationsUiState.Error(e.message ?: "Unknown error") }
                .collect { list ->
                    _uiState.value =
                        if (list.isEmpty()) NotificationsUiState.Empty else NotificationsUiState.Success(list)
                }
        }
        viewModelScope.launch {
            notificationDao.getUnread().collect { _unreadCount.value = it.size }
        }
    }

    fun markRead(id: String) {
        viewModelScope.launch {
            runCatching { notificationDao.markRead(id) }
                .onFailure { Timber.e(it, "markRead failed") }
        }
    }

    fun markAllRead() {
        viewModelScope.launch {
            runCatching { notificationDao.markAllRead() }
                .onFailure { Timber.e(it, "markAllRead failed") }
        }
    }

    /** Row tap: mark read, then surface the related record for navigation. */
    fun open(item: NotificationEntity) {
        viewModelScope.launch {
            markRead(item.id)
            val target = when {
                item.relatedTaskId != null -> NotificationTarget.Task(item.relatedTaskId)
                item.relatedAssetId != null -> {
                    val asset = assetDao.getByIdOnce(item.relatedAssetId)
                    if (asset == null) null else NotificationTarget.Asset(asset.id, asset.type)
                }
                else -> null
            }
            if (target == null) {
                Timber.w("Notification ${item.id} has no resolvable related record")
                return@launch
            }
            _openEvents.emit(target)
        }
    }
}

/** Where a tapped notification should land: a task detail or an asset detail. */
sealed interface NotificationTarget {
    data class Task(val taskId: String) : NotificationTarget
    data class Asset(val assetId: String, val type: AssetType) : NotificationTarget
}

sealed interface NotificationsUiState {
    data object Loading : NotificationsUiState
    data object Empty : NotificationsUiState
    data class Success(val items: List<NotificationEntity>) : NotificationsUiState
    data class Error(val message: String) : NotificationsUiState
}
