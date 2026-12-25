package com.farmos.mobile.data.weigh

import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.ExtRowEntity
import com.farmos.mobile.data.sync.PayloadBuilders
import com.farmos.mobile.data.sync.SyncRecorder
import com.farmos.mobile.feature.weigh.WeighError
import com.farmos.mobile.feature.weigh.WeighRules
import com.farmos.mobile.feature.weigh.WeighSample
import com.farmos.mobile.feature.weigh.WeighValidation
import androidx.room.withTransaction
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class WeighDraft(
    val id: String,
    val assetId: String?,
    val dayIso: String,
    val sampleCountText: String,
    val totalWeightText: String,
    val unit: String,
    val note: String?
)

sealed interface WeighSaveResult {
    data class Saved(val id: String) : WeighSaveResult
    data class Failed(val error: WeighError) : WeighSaveResult
}

/**
 * G23: offline-first weighing samples. Samples live in the existing generic sync row store
 * under the weigh_sample entity (the same additive pattern core cash uses), so no database
 * migration is needed. The row and its outbox op share one Room transaction; a retry of the
 * same draft stores one sample and one op.
 */
@Singleton
class WeighSampleRepository @Inject constructor(
    private val database: FarmDatabase,
    private val syncRecorder: SyncRecorder
) {
    private fun parse(row: ExtRowEntity): WeighSample? =
        WeighWire.parseStored(row.dataJson, row.state)

    fun observeForAsset(assetId: String): Flow<List<WeighSample>> =
        database.extRowDao().observeByEntity(WeighWire.ENTITY).map { rows ->
            rows.mapNotNull { parse(it) }
                .filter { it.assetId == assetId }
                .sortedWith(compareBy({ it.day }, { it.id }))
        }

    suspend fun getAllOnce(): List<WeighSample> =
        database.extRowDao().byEntity(WeighWire.ENTITY).mapNotNull { parse(it) }

    suspend fun getById(id: String): WeighSample? =
        database.extRowDao().get(WeighWire.ENTITY, id)?.let { parse(it) }

    suspend fun save(draft: WeighDraft, now: Long = System.currentTimeMillis()): WeighSaveResult {
        val validation = WeighRules.validateDraft(
            assetId = draft.assetId,
            dayIso = draft.dayIso,
            sampleCountText = draft.sampleCountText,
            totalWeightText = draft.totalWeightText,
            unit = draft.unit,
            note = draft.note
        )
        val fields = when (validation) {
            is WeighValidation.Rejected -> return WeighSaveResult.Failed(validation.error)
            is WeighValidation.Ok -> validation.fields
        }
        val existing = database.extRowDao().get(WeighWire.ENTITY, draft.id)
        if (existing != null) {
            val stored = parse(existing)
            if (stored != null &&
                existing.state != "DELETED" &&
                stored.assetId == fields.assetId &&
                stored.day == fields.day &&
                stored.sampleCount == fields.sampleCount &&
                stored.totalWeight.compareTo(fields.totalWeight) == 0 &&
                stored.avgWeight.compareTo(fields.avgWeight) == 0 &&
                stored.unit == fields.unit &&
                stored.note == fields.note
            ) {
                // Retry of an already stored draft: one sample, one outbox op.
                return WeighSaveResult.Saved(draft.id)
            }
            return WeighSaveResult.Failed(WeighError.ALREADY_EXISTS)
        }
        val sample = WeighSample(
            id = draft.id,
            assetId = fields.assetId,
            day = fields.day,
            sampleCount = fields.sampleCount,
            totalWeight = fields.totalWeight,
            avgWeight = fields.avgWeight,
            unit = fields.unit,
            note = fields.note
        )
        val payload = PayloadBuilders.weighSample(sample)
        database.withTransaction {
            database.extRowDao().upsert(
                ExtRowEntity(
                    entity = WeighWire.ENTITY,
                    id = draft.id,
                    dataJson = payload.toString(),
                    rev = null,
                    state = "LOCAL",
                    updatedAt = now
                )
            )
            syncRecorder.weighSample(draft.id)
        }
        return WeighSaveResult.Saved(draft.id)
    }
}
