package com.farmos.mobile.data.holds

import androidx.room.withTransaction
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.TreatmentHoldEntity
import com.farmos.mobile.data.sync.PayloadBuilders
import com.farmos.mobile.data.sync.SyncRecorder
import com.farmos.mobile.feature.holds.HoldError
import com.farmos.mobile.feature.holds.HoldRules
import com.farmos.mobile.feature.holds.HoldValidation
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

data class HoldDraft(
    val id: String,
    val assetId: String?,
    val productName: String,
    val reason: String,
    val outputType: String,
    val treatedOn: String,
    val releaseDate: String?,
    val releaseSource: String,
    val note: String?
)

sealed interface HoldSaveResult {
    data class Saved(val id: String) : HoldSaveResult
    data class Failed(val error: HoldError) : HoldSaveResult
}

/**
 * G22: offline-first treatment holds. Writes and their outbox op share one Room
 * transaction; a phone can create a hold and make it longer, never shorten, release,
 * delete or fill in an unknown date. Only the Hub sets releasedAt.
 */
@Singleton
class TreatmentHoldRepository @Inject constructor(
    private val database: FarmDatabase,
    private val syncRecorder: SyncRecorder
) {
    private val dao get() = database.treatmentHoldDao()

    fun observeForAsset(assetId: String): Flow<List<TreatmentHoldEntity>> =
        database.treatmentHoldDao().observeForAsset(assetId)

    fun observeAll(): Flow<List<TreatmentHoldEntity>> =
        database.treatmentHoldDao().observeAll()

    suspend fun blockingForAsset(assetId: String): List<TreatmentHoldEntity> =
        database.treatmentHoldDao().blockingForAsset(assetId)

    suspend fun getById(id: String): TreatmentHoldEntity? =
        database.treatmentHoldDao().getById(id)

    suspend fun save(draft: HoldDraft, now: Long = System.currentTimeMillis()): HoldSaveResult {
        val validation = HoldRules.validateDraft(
            assetId = draft.assetId,
            productName = draft.productName,
            reason = draft.reason,
            outputType = draft.outputType,
            treatedOnIso = draft.treatedOn,
            releaseDateIso = draft.releaseDate,
            releaseSource = draft.releaseSource,
            note = draft.note
        )
        val fields = when (validation) {
            is HoldValidation.Rejected -> return HoldSaveResult.Failed(validation.error)
            is HoldValidation.Ok -> validation.fields
        }
        val existing = dao.getById(draft.id)
        if (existing != null) {
            if (existing.deletedAt == null &&
                existing.assetId == fields.assetId &&
                existing.productName == fields.productName &&
                existing.reason == fields.reason &&
                existing.outputType == fields.outputType &&
                existing.treatedOn == fields.treatedOn &&
                existing.releaseDate == fields.releaseDate &&
                existing.releaseSource == fields.releaseSource &&
                existing.note == fields.note
            ) {
                // Retry of an already stored draft: one hold, one outbox op.
                return HoldSaveResult.Saved(draft.id)
            }
            return HoldSaveResult.Failed(HoldError.ALREADY_EXISTS)
        }
        database.withTransaction {
            dao.insert(
                TreatmentHoldEntity(
                    id = draft.id,
                    assetId = fields.assetId,
                    productName = fields.productName,
                    reason = fields.reason,
                    outputType = fields.outputType,
                    treatedOn = fields.treatedOn,
                    releaseDate = fields.releaseDate,
                    releaseSource = fields.releaseSource,
                    note = fields.note,
                    releasedAt = null,
                    rev = null,
                    createdAt = now,
                    updatedAt = now
                )
            )
            syncRecorder.treatmentHold(draft.id)
        }
        return HoldSaveResult.Saved(draft.id)
    }

    /**
     * Makes a hold longer. Refused when the hold was released on the Hub, has an unknown
     * date (the phone never fills one in), or the new date is earlier than the stored one.
     */
    suspend fun extend(
        holdId: String,
        newReleaseDateIso: String,
        now: Long = System.currentTimeMillis()
    ): HoldSaveResult {
        val existing = dao.getById(holdId) ?: return HoldSaveResult.Failed(HoldError.NOT_FOUND)
        if (existing.deletedAt != null) return HoldSaveResult.Failed(HoldError.NOT_FOUND)
        HoldRules.checkExtend(existing.releaseDate, existing.releasedAt, newReleaseDateIso)
            ?.let { return HoldSaveResult.Failed(it) }
        val newDate = HoldRules.parseDate(newReleaseDateIso)?.toString()
            ?: return HoldSaveResult.Failed(HoldError.BAD_RELEASE_DATE)
        if (newDate == existing.releaseDate) return HoldSaveResult.Saved(holdId)
        val before = PayloadBuilders.treatmentHold(existing)
        database.withTransaction {
            dao.upsert(existing.copy(releaseDate = newDate, updatedAt = now))
            syncRecorder.treatmentHold(holdId, before = before, baseRev = existing.rev)
        }
        return HoldSaveResult.Saved(holdId)
    }
}
