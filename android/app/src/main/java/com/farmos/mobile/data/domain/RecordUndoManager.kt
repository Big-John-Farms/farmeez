package com.farmos.mobile.data.domain

import androidx.room.withTransaction
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.dao.ActivityDao
import com.farmos.mobile.data.local.dao.PhotoDao
import com.farmos.mobile.data.media.CapturedPhotoRef
import com.farmos.mobile.data.media.PhotoStorageManager
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * keeps the just-saved recording deletable for 10 seconds after the Record screen has
 * already navigated back to Today (the RecordAmount ViewModel is cleared by that hop).
 */
@Singleton
class RecordUndoManager @Inject constructor(
    private val activityDao: ActivityDao,
    private val photoDao: PhotoDao,
    private val photoStorage: PhotoStorageManager,
    private val database: FarmDatabase
) {
    data class PendingUndo(val activityId: String, val messageRes: Int? = null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _undo = MutableStateFlow<PendingUndo?>(null)
    val undo: StateFlow<PendingUndo?> = _undo.asStateFlow()
    private var timer: Job? = null

    fun offer(activityId: String, messageRes: Int? = null) {
        timer?.cancel()
        _undo.value = PendingUndo(activityId, messageRes)
        timer = scope.launch {
            delay(10_000)
            if (_undo.value?.activityId == activityId) _undo.value = null
        }
    }

    fun dismiss() {
        timer?.cancel()
        _undo.value = null
    }

    fun undo() {
        val pending = _undo.value ?: return
        timer?.cancel()
        _undo.value = null
        scope.launch { deleteActivity(pending.activityId) }
    }

    /** Test-friendly synchronous undo; Today's UI calls [undo]. */
    suspend fun undoNow(): Boolean {
        val pending = _undo.value ?: return false
        timer?.cancel()
        _undo.value = null
        deleteActivity(pending.activityId)
        return true
    }

    suspend fun deleteActivity(activityId: String) {
        val photos = photoDao.getListForActivity(activityId)
        database.withTransaction {
            activityDao.deleteQuantitiesFor(activityId)
            activityDao.deleteInventoryUsageFor(activityId)
            activityDao.deleteRelatedAssetsFor(activityId)
            photoDao.deleteByActivityId(activityId)
            activityDao.deleteById(activityId)
        }
        photos.forEach { photo ->
            photoStorage.delete(
                CapturedPhotoRef(
                    id = photo.id,
                    localUri = photo.localUri,
                    thumbnailUri = photo.thumbnailUri.orEmpty()
                )
            )
        }
    }
}
