package com.farmos.mobile.feature.people

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import app.farmeez.model.PairLoginField
import app.farmeez.sync.PayloadEnricher
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.repository.WorkerRepository
import com.farmos.mobile.extension.TaskListFilterEntry
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * M2.5 helpers sync:
 * - PIN pairing field (helpers sign in with a 6-digit PIN; Hub core authenticates it).
 * - Outbox payload enrichment resolving a local assignee link to the Hub user id.
 * - Task-list filter for a paired helper account: own + unassigned tasks.
 */

/** Extra pairing sign-in field: the 6-digit helper PIN. */
object PinLoginField : PairLoginField {
    override val key: String = "pin"

    @Composable
    override fun Content(value: String, onValueChange: (String) -> Unit) {
        OutlinedTextField(
            value = value,
            onValueChange = { changed ->
                onValueChange(changed.filter { it.isDigit() }.take(6))
            },
            label = { Text(stringResource(R.string.team_pin_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** Resolves `assignedWorkerId` → `assigneeUserId` (Hub user id) in task payloads. */
class TaskPayloadEnricher(
    private val workerRepository: WorkerRepository
) : PayloadEnricher {

    override suspend fun enrich(entity: String, payload: JsonObject): JsonObject {
        if (entity != "task") return payload
        val assignedWorkerId = payload["assignedWorkerId"]
            ?.let { runCatching { (it as? JsonPrimitive)?.contentOrNull }.getOrNull() }
            ?.takeIf { it.isNotBlank() }
        val hubUserId = assignedWorkerId
            ?.let { workerId -> workerRepository.getById(workerId)?.hubUserId }
            ?.takeIf { it.isNotBlank() }
        return JsonObject(
            payload + ("assigneeUserId" to (hubUserId?.let { JsonPrimitive(it) } ?: JsonNull))
        )
    }
}

/** Helper phones see their own assigned tasks plus unassigned ones. */
object TaskListFilter : TaskListFilterEntry {

    override fun filter(
        tasks: List<TaskEntity>,
        pairedRole: String?,
        pairedUserId: String?
    ): List<TaskEntity> {
        if (pairedRole != "worker") return tasks
        return tasks.filter { task ->
            task.assigneeUserId == null ||
                (pairedUserId != null && task.assigneeUserId == pairedUserId)
        }
    }
}
