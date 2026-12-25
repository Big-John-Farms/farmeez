package com.farmos.mobile.data.sync

import androidx.annotation.StringRes
import com.farmos.mobile.R

/**
 * G26: the refusal codes the Hub sync service (services/sync.py in the Hub repo) sends as a
 * rejected op or a result error, plus the plain-word sentence shown in the phone's failed
 * list. The raw "code: detail" lastError must never reach the screen (SRP A2.6).
 *
 * Read from the Hub source on 2026-12-23: the SyncReject(...) codes in services/sync.py plus
 * the {"code": ...} error payloads (code_reassigned, conflict, error).
 */
object HubRefusal {

    val CODES: List<String> = listOf(
        "already_done", "already_resolved", "cancelled", "deleted", "forbidden",
        "invalid_data", "invalid_op", "not_found", "unknown_action", "unknown_entity",
        "unknown_ref", "code_reassigned", "conflict", "error",
        // H15/G22 hold and weighing sync refusals.
        "hold_shorter", "hold_released", "asset_mismatch", "day_mismatch", "period_closed"
    )

    val KNOWN: Set<String> = CODES.toSet()

    /** "invalid_data: invalid id required" -> "invalid_data". Null/blank/unknown -> null. */
    fun parseCode(lastError: String?): String? {
        if (lastError == null) return null
        val code = lastError.substringBefore(':').trim()
        return if (code in KNOWN) code else null
    }

    /** Sentence resource per known code; unknown or null -> the fallback sentence. */
    @StringRes
    fun sentenceRes(code: String?): Int = when (code) {
        null -> R.string.refusal_unknown
        "already_done" -> R.string.refusal_already_done
        "already_resolved" -> R.string.refusal_already_resolved
        "cancelled" -> R.string.refusal_cancelled
        "deleted" -> R.string.refusal_deleted
        "forbidden" -> R.string.refusal_forbidden
        "invalid_data" -> R.string.refusal_invalid_data
        "invalid_op" -> R.string.refusal_invalid_op
        "not_found" -> R.string.refusal_not_found
        "unknown_action" -> R.string.refusal_unknown_action
        "unknown_entity" -> R.string.refusal_unknown_entity
        "unknown_ref" -> R.string.refusal_unknown_ref
        "code_reassigned" -> R.string.refusal_code_reassigned
        "conflict" -> R.string.refusal_conflict
        "error" -> R.string.refusal_error
        "hold_shorter" -> R.string.refusal_hold_shorter
        "hold_released" -> R.string.refusal_hold_released
        "asset_mismatch" -> R.string.refusal_asset_mismatch
        "day_mismatch" -> R.string.refusal_day_mismatch
        "period_closed" -> R.string.refusal_period_closed
        else -> R.string.refusal_unknown
    }
}
