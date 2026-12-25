package com.farmos.mobile.feature.holds

import com.farmos.mobile.data.local.entity.TreatmentHoldEntity
import com.farmos.mobile.feature.holds.HoldRules

/**
 * G22: a hold as the phone shows it. [status] mirrors the Hub's hold_state words but is
 * worked out on the phone, so the screen is right with no signal and with no Hub at all.
 */
enum class HoldStatus { ACTIVE, UNKNOWN, DUE_REVIEW, RELEASED }

data class HoldView(
    val id: String,
    val assetId: String,
    val productName: String,
    val outputType: String,
    val treatedOn: String,
    val releaseDate: String?,
    val releaseSource: String,
    val note: String?,
    val status: HoldStatus,
    val daysLeft: Int?,
    val daysOver: Int?,
    val releasedAt: String?,
    val fromHub: Boolean
)

object HoldStatusRules {

    /** Hub-like state of one hold on a given day. Unknown date = blocking, needs review. */
    fun statusOf(releasedAt: String?, releaseDate: String?, todayIso: String): HoldStatus {
        if (!releasedAt.isNullOrBlank()) return HoldStatus.RELEASED
        val release = HoldRules.parseDate(releaseDate) ?: return HoldStatus.UNKNOWN
        val today = HoldRules.parseDate(todayIso) ?: return HoldStatus.UNKNOWN
        val days = java.time.temporal.ChronoUnit.DAYS.between(today, release).toInt()
        return if (days > 0) HoldStatus.ACTIVE else HoldStatus.DUE_REVIEW
    }

    fun daysLeft(releaseDate: String?, todayIso: String): Int? {
        val release = HoldRules.parseDate(releaseDate) ?: return null
        val today = HoldRules.parseDate(todayIso) ?: return null
        val days = java.time.temporal.ChronoUnit.DAYS.between(today, release).toInt()
        return days.takeIf { it > 0 }
    }

    fun daysOver(releaseDate: String?, todayIso: String): Int? {
        val release = HoldRules.parseDate(releaseDate) ?: return null
        val today = HoldRules.parseDate(todayIso) ?: return null
        val days = java.time.temporal.ChronoUnit.DAYS.between(release, today).toInt()
        return days.takeIf { it > 0 }
    }

    fun view(hold: TreatmentHoldEntity, todayIso: String, fromHub: Boolean = hold.rev != null): HoldView =
        HoldView(
            id = hold.id,
            assetId = hold.assetId,
            productName = hold.productName,
            outputType = hold.outputType,
            treatedOn = hold.treatedOn,
            releaseDate = hold.releaseDate,
            releaseSource = hold.releaseSource,
            note = hold.note,
            status = statusOf(hold.releasedAt, hold.releaseDate, todayIso),
            daysLeft = daysLeft(hold.releaseDate, todayIso),
            daysOver = daysOver(hold.releaseDate, todayIso),
            releasedAt = hold.releasedAt,
            fromHub = fromHub
        )
}
