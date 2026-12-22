package com.farmos.mobile.data.domain

import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.data.repository.TaskRepository
import javax.inject.Inject

// docs/02 — completing a task is terminal: status flips to COMPLETED with a timestamp and the task
// becomes read-only in the UI (no further edits; the audit trail lives in the completedAt fields).
// Idempotent: completing an already-completed task is a no-op (completedAt is never overwritten).
class CompleteTaskUseCase @Inject constructor(
    private val taskRepository: TaskRepository
) {
    suspend operator fun invoke(
        id: String,
        completedByWorkerId: String? = null,
        completionNote: String? = null
    ) {
        val current = taskRepository.getByIdOnce(id) ?: return
        if (current.status == TaskStatus.COMPLETED) return
        taskRepository.markCompleted(
            id,
            completedByWorkerId = completedByWorkerId,
            completionNote = completionNote
        )
    }
}
