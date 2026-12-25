package com.farmos.mobile.feature.holds

import java.time.LocalDate
import java.time.format.DateTimeParseException

/** One hold row as the Hub sends it on pull (H15 treatment_hold payload). */
data class HubHoldRow(
    val id: String,
    val assetId: String,
    val productName: String,
    val releaseDate: String?,
    val releasedAt: String?,
    val deletedAt: String? = null
)

/**
 * G22 (SRP A2.2): the pure rules for treatment holds, shared by the phone screens and sync.
 * A phone may create a hold and make the release date later, never shorter, released or
 * deleted, and an unknown release date stays unknown. The Hub keeps the same rules.
 */
enum class HoldError {
    MISSING_ASSET,
    MISSING_PRODUCT,
    PRODUCT_TOO_LONG,
    MISSING_REASON,
    REASON_TOO_LONG,
    MISSING_OUTPUT,
    OUTPUT_TOO_LONG,
    BAD_TREATED_ON,
    BAD_DAYS,
    BAD_RELEASE_DATE,
    RELEASE_BEFORE_TREATED,
    MISSING_SOURCE,
    SOURCE_TOO_SHORT,
    SOURCE_TOO_LONG,
    NOTE_TOO_LONG,
    NOT_FOUND,
    ALREADY_EXISTS,
    RELEASED,
    UNKNOWN_DATE,
    SHORTEN
}

data class HoldFields(
    val assetId: String,
    val productName: String,
    val reason: String,
    val outputType: String,
    val treatedOn: String,
    val releaseDate: String?,
    val releaseSource: String,
    val note: String?
)

sealed interface HoldValidation {
    data class Ok(val fields: HoldFields) : HoldValidation
    data class Rejected(val error: HoldError) : HoldValidation
}

object HoldRules {
    const val MAX_PRODUCT = 128
    const val MAX_REASON = 1000
    const val MAX_OUTPUT = 64
    const val MAX_SOURCE = 1000
    const val MAX_NOTE = 1000
    const val MAX_DAYS = 3650

    /** The affected outputs the phone offers, in Hub wire-code form. */
    val OUTPUT_TYPES: List<String> = listOf(
        "meat", "milk", "eggs", "fish", "slaughter", "treatment", "other"
    )

    fun parseDate(raw: String?): LocalDate? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        return try {
            LocalDate.parse(text)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    /**
     * Turns the days typed from the label into an ISO release date. A blank days field
     * means the release date is unknown (null), never a guessed date.
     */
    fun releaseDateFromDays(treatedOnIso: String, daysText: String): Pair<String?, HoldError?> {
        val treated = parseDate(treatedOnIso) ?: return null to HoldError.BAD_TREATED_ON
        val text = daysText.trim()
        if (text.isEmpty()) return null to null
        if (!text.all { it.isDigit() } || text.length > 5) return null to HoldError.BAD_DAYS
        val days = text.toLongOrNull() ?: return null to HoldError.BAD_DAYS
        if (days > MAX_DAYS) return null to HoldError.BAD_DAYS
        return treated.plusDays(days).toString() to null
    }

    /** Validates and trims a new hold the way the Hub's TreatmentHoldIn and sync mapper do. */
    fun validateDraft(
        assetId: String?,
        productName: String?,
        reason: String?,
        outputType: String?,
        treatedOnIso: String?,
        releaseDateIso: String?,
        releaseSource: String?,
        note: String?
    ): HoldValidation {
        val asset = assetId?.trim().orEmpty()
        if (asset.isEmpty()) return HoldValidation.Rejected(HoldError.MISSING_ASSET)

        val product = productName?.trim().orEmpty()
        if (product.isEmpty()) return HoldValidation.Rejected(HoldError.MISSING_PRODUCT)
        if (product.length > MAX_PRODUCT) return HoldValidation.Rejected(HoldError.PRODUCT_TOO_LONG)

        val cleanReason = reason?.trim().orEmpty()
        if (cleanReason.isEmpty()) return HoldValidation.Rejected(HoldError.MISSING_REASON)
        if (cleanReason.length > MAX_REASON) return HoldValidation.Rejected(HoldError.REASON_TOO_LONG)

        val output = outputType?.trim().orEmpty()
        if (output.isEmpty()) return HoldValidation.Rejected(HoldError.MISSING_OUTPUT)
        if (output.length > MAX_OUTPUT) return HoldValidation.Rejected(HoldError.OUTPUT_TOO_LONG)

        val treated = parseDate(treatedOnIso) ?: return HoldValidation.Rejected(HoldError.BAD_TREATED_ON)

        val rawRelease = releaseDateIso?.trim().orEmpty()
        val release: LocalDate? = if (rawRelease.isEmpty()) null else {
            parseDate(rawRelease) ?: return HoldValidation.Rejected(HoldError.BAD_RELEASE_DATE)
        }
        if (release != null && release.isBefore(treated)) {
            return HoldValidation.Rejected(HoldError.RELEASE_BEFORE_TREATED)
        }

        val source = releaseSource?.trim().orEmpty()
        if (source.isEmpty()) return HoldValidation.Rejected(HoldError.MISSING_SOURCE)
        if (source.length < 2) return HoldValidation.Rejected(HoldError.SOURCE_TOO_SHORT)
        if (source.length > MAX_SOURCE) return HoldValidation.Rejected(HoldError.SOURCE_TOO_LONG)

        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanNote != null && cleanNote.length > MAX_NOTE) {
            return HoldValidation.Rejected(HoldError.NOTE_TOO_LONG)
        }

        return HoldValidation.Ok(
            HoldFields(
                assetId = asset,
                productName = product,
                reason = cleanReason,
                outputType = output,
                treatedOn = treated.toString(),
                releaseDate = release?.toString(),
                releaseSource = source,
                note = cleanNote
            )
        )
    }

    /** A hold still blocks sale, harvest and slaughter until released on the Hub (or deleted). */
    fun isBlocking(releasedAt: String?, deletedAt: Long?): Boolean =
        releasedAt.isNullOrBlank() && deletedAt == null

    /**
     * Two records of the same hold merge to the longer release date. An unknown date (null)
     * never erases a known date, and a known date fills an unknown one.
     */
    fun mergeReleaseDate(existing: String?, incoming: String?): String? {
        val a = existing?.trim()?.takeIf { it.isNotEmpty() }
        val b = incoming?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            a == null -> b
            b == null -> a
            else -> maxOf(a, b)
        }
    }

    /**
     * Why a phone edit to a hold's release date is refused, or null when the new date is
     * valid and not earlier than the stored date. A released hold, or a hold with an
     * unknown date, cannot be changed from the phone.
     */
    fun checkExtend(existingReleaseDate: String?, existingReleasedAt: String?, newReleaseDateIso: String?): HoldError? {
        if (!existingReleasedAt.isNullOrBlank()) return HoldError.RELEASED
        if (existingReleaseDate.isNullOrBlank()) return HoldError.UNKNOWN_DATE
        val existing = parseDate(existingReleaseDate) ?: return HoldError.BAD_RELEASE_DATE
        val incoming = parseDate(newReleaseDateIso) ?: return HoldError.BAD_RELEASE_DATE
        if (incoming.isBefore(existing)) return HoldError.SHORTEN
        return null
    }
}
