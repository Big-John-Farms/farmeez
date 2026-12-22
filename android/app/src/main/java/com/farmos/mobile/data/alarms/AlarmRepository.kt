package com.farmos.mobile.data.alarms

import com.farmos.mobile.data.sync.PairingRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One open Hub alert, as the phone needs it for the urgent alarm. */
data class HubAlarm(
    val id: Int,
    val serial: String,
    val point: String,
    val value: Double?,
    val severity: String,
    val message: String,
    val firstStep: String?,
    val place: String?,
    val rings: Boolean,
    val acknowledgedBy: String?,
    val triggeredAt: Long
)

/** What the phone knows about alarms right now. */
sealed interface AlarmCheck {
    /** No contact with the Hub: alarms CANNOT be checked (never "all clear"). */
    data object Offline : AlarmCheck

    data object Clear : AlarmCheck

    data class Active(val alarms: List<HubAlarm>) : AlarmCheck
}

interface AlarmSource {
    suspend fun check(): AlarmCheck
    suspend fun acknowledge(id: Int): Result<Unit>
}

/**
 * Reads the Hub's alerts and records "I'm going".
 *
 * The rules live on the Hub (`api/app/services/alarms.py`); the phone only reads
 * `rings`, `first_step` and `acknowledged_by` and posts the acknowledge.
 */
@Singleton
class AlarmRepository @Inject constructor(
    private val pairingRepository: PairingRepository
) : AlarmSource {

    override suspend fun check(): AlarmCheck {
        val api = pairingRepository.storedHubApi() ?: return AlarmCheck.Offline
        return try {
            val body = api.hubGet("/api/alerts")
            val alarms = body.jsonArray
                .mapNotNull { element -> parseAlarm(element) }
                .filter { it.rings }
            if (alarms.isEmpty()) AlarmCheck.Clear else AlarmCheck.Active(alarms)
        } catch (_: Exception) {
            // No answer is not "all clear": the bar says alarms cannot be checked.
            AlarmCheck.Offline
        }
    }

    override suspend fun acknowledge(id: Int): Result<Unit> {
        val api = pairingRepository.storedHubApi()
            ?: return Result.failure(IllegalStateException("not paired"))
        return try {
            api.hubSend("POST", "/api/alerts/$id/acknowledge", buildJsonObject { })
            Result.success(Unit)
        } catch (e: Exception) {
            // Never queued silently: the caller keeps ringing and says it was not saved.
            Result.failure(e)
        }
    }

}

/** ISO-8601 from the Hub, or epoch milliseconds. */
internal fun parseAlarmTime(text: String): Long =
    text.toLongOrNull()
        ?: runCatching { java.time.OffsetDateTime.parse(text).toInstant().toEpochMilli() }
            .recoverCatching { java.time.Instant.parse(text).toEpochMilli() }
            .getOrDefault(0L)

/** One alert row from `GET /api/alerts`; null when it is closed or has no id. */
internal fun parseAlarm(element: JsonElement): HubAlarm? {
    val row = element as? JsonObject ?: return null
    val id = row["id"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return null
    val resolved = row["resolved_at"]?.jsonPrimitive?.contentOrNull
    if (!resolved.isNullOrBlank()) return null
    val ringsRaw = row["rings"]?.jsonPrimitive?.contentOrNull
    val rings = ringsRaw == "true" || (ringsRaw?.toDoubleOrNull() ?: 0.0) > 0.0
    return HubAlarm(
        id = id,
        serial = row["serial"]?.jsonPrimitive?.contentOrNull
            ?: row["device_serial"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        point = row["point"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        value = row["value"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull(),
        severity = row["severity"]?.jsonPrimitive?.contentOrNull ?: "warning",
        message = row["message"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        firstStep = row["first_step"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
        place = row["place"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
        rings = rings,
        acknowledgedBy = row["acknowledged_by"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
        triggeredAt = row["triggered_at"]?.jsonPrimitive?.contentOrNull?.let(::parseAlarmTime) ?: 0L
    )
}
