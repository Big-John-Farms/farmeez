package com.farmos.mobile.data.weigh

import com.farmos.mobile.data.sync.PayloadBuilders
import com.farmos.mobile.feature.weigh.WeighRules
import com.farmos.mobile.feature.weigh.WeighSample
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Wire shape shared with the Hub's weigh_sample sync entity (H15/H23). */
object WeighWire {
    const val ENTITY = "weigh_sample"

    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonObject.strOrNull(key: String): String? {
        val value = this[key]
        return when (value) {
            null, JsonNull -> null
            is JsonPrimitive -> value.content
            else -> null
        }
    }

    private fun JsonObject.decimal(vararg keys: String): BigDecimal? {
        for (key in keys) {
            val raw = strOrNull(key)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            runCatching { return BigDecimal(raw) }
        }
        return null
    }

    private fun JsonObject.long(vararg keys: String): Long? {
        for (key in keys) {
            val raw = strOrNull(key)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            raw.toLongOrNull()?.let { return it }
            raw.toDoubleOrNull()?.takeIf { it % 1.0 == 0.0 }?.let { return it.toLong() }
        }
        return null
    }

    fun parse(dataJson: String): WeighSample? = runCatching {
        parse(json.parseToJsonElement(dataJson).jsonObject)
    }.getOrNull()

    fun parse(record: JsonObject, fallbackId: String? = null): WeighSample? {
        val id = record.strOrNull("id")?.takeIf { it.isNotBlank() } ?: fallbackId ?: return null
        val assetId = record.strOrNull("assetId")?.takeIf { it.isNotBlank() }
            ?: record.strOrNull("asset_id")?.takeIf { it.isNotBlank() } ?: return null
        val day = record.strOrNull("day")?.trim()?.take(10)?.takeIf { WeighRules.parseDay(it) != null }
            ?: return null
        val countLong = record.long("sampleCount", "sample_count") ?: return null
        if (countLong <= 0 || countLong > WeighRules.MAX_SAMPLE_COUNT) return null
        val count = countLong.toInt()
        val total = record.decimal("totalWeight", "total_weight") ?: return null
        if (total <= BigDecimal.ZERO) return null
        val expected = WeighRules.average(total.setScale(3, RoundingMode.HALF_UP), count)
        val avg = record.decimal("avgWeight", "avg_weight") ?: expected
        val unit = record.strOrNull("unit")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val note = if ("note" in record) record.strOrNull("note")?.trim()?.takeIf { it.isNotEmpty() } else null
        return WeighSample(
            id = id,
            assetId = assetId,
            day = day,
            sampleCount = count,
            totalWeight = total,
            avgWeight = avg,
            unit = unit,
            note = note
        )
    }

    /** Only the writable wire fields (never Hub-managed rev/createdAt/updatedAt). */
    fun canonical(record: JsonObject, id: String): JsonObject? {
        val sample = parse(record, fallbackId = id) ?: return null
        return PayloadBuilders.weighSample(sample.copy(id = id))
    }

    /** Parses a stored local/Hub row; returns null for tombstones or malformed data. */
    fun parseStored(dataJson: String, state: String): WeighSample? {
        if (state == "DELETED") return null
        return parse(dataJson)
    }
}
