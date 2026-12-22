package app.farmeez.sync

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/** One pending outbox operation considered for coalescing before a push batch. */
data class PendingSyncOp(
    val opId: String,
    val entity: String,
    val entityId: String,
    val action: String,
    val payloadJson: String,
    val changed: List<String>,
    val baseRev: Long? = null,
    val createdAt: Long = 0L,
    val attempts: Int = 0,
    /** All outbox op ids merged into this pending op (the oldest id first). */
    val sourceOpIds: List<String> = listOf(opId)
)

/**
 * Merge PENDING `upsert` ops for the same (entity, entityId) into the oldest one:
 * union changed (ordered), latest payload, keep oldest baseRev/opId/createdAt.
 * Never merge across complete, cancel, archive or log_supersede.
 */
fun coalescePendingOps(ops: List<PendingSyncOp>): List<PendingSyncOp> {
    val result = mutableListOf<PendingSyncOp>()
    val mergeIndex = mutableMapOf<Pair<String, String>, Int>()
    for (op in ops) {
        val key = op.entity to op.entityId
        // Only never-tried upserts may coalesce; a tried op stays as-is so a new edit never
        // reuses an op_id the Hub may already have stored (lost push response).
        val mergeable = op.action == "upsert" && op.entity != "log_supersede" &&
            op.entity != "photo_link" && op.attempts == 0
        if (mergeable && mergeIndex.containsKey(key)) {
            // merge into the oldest untried upsert
            val idx = mergeIndex.getValue(key)
            val oldest = result[idx]
            val mergedChanged = (oldest.changed + op.changed).distinct()
            result[idx] = oldest.copy(
                payloadJson = op.payloadJson,
                changed = mergedChanged,
                sourceOpIds = (oldest.sourceOpIds + op.sourceOpIds).distinct()
                // keep oldest baseRev, opId and createdAt
            )
        } else {
            if (mergeable && op.entity != "log_supersede") {
                mergeIndex[key] = result.size
            } else {
                // non-upsert / log_supersede ops break the merge chain for this record
                mergeIndex.entries.removeAll { it.key.second == op.entityId }
            }
            result.add(op)
        }
    }
    return result
}

/** Encode a changed-field list as compact JSON array text for sync_outbox.changedJson. */
fun changedJson(changed: List<String>): String =
    JsonArray(changed.map { JsonPrimitive(it) }).toString()
