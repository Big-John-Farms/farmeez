package app.farmeez.sync

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * A local write that may need to reach the Hub. Events are recorded inside the
 * same database transaction as the write itself (see outbox recording) and
 * handed to [WriteHook]s and mappers downstream.
 */
data class WriteEvent(
    val entity: String,
    val entityId: String,
    val action: String,
    val payload: JsonElement? = null,
    val changed: List<String> = emptyList(),
    val baseRev: Long? = null
)

/**
 * Called for every local write, inside the write's transaction.
 * Core contributes a hook that records the outbox (when paired); extensions
 * may add their own. Implementations must be fast and must not throw for
 * unrelated entities.
 */
fun interface WriteHook {
    suspend fun onWrite(event: WriteEvent)
}

/**
 * Maps one synced entity between phone rows and Hub payloads.
 * Implementations land with outbox recording; this contract is the extension point.
 */
interface SyncEntityMapper {
    /** Entity name this mapper handles, e.g. `asset`, `log`, `task`. */
    val entity: String

    /** Build the Hub payload (`data`) for a local row, or null when not mappable. */
    suspend fun toServerPayload(entityId: String): JsonElement?

    /** Apply a Hub payload (`data`) to local storage. */
    suspend fun applyFromServer(data: JsonElement)
}

/** Selects the mapper for an entity name from a multibound set, if any. */
fun Set<SyncEntityMapper>.forEntity(entity: String): SyncEntityMapper? =
    firstOrNull { it.entity == entity }

/**
 * Enriches an outbox payload before it is diffed/recorded (e.g. resolving a
 * local link to the Hub id). Core contributes none; extensions may add some.
 * Implementations must not throw for unrelated entities.
 */
fun interface PayloadEnricher {
    suspend fun enrich(entity: String, payload: JsonObject): JsonObject
}
