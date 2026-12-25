package com.farmos.mobile.data.holds

import com.farmos.mobile.data.local.entity.TreatmentHoldEntity
import com.farmos.mobile.feature.holds.HoldRules
import com.farmos.mobile.feature.holds.HubHoldRow
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** The plain statement shown before a sale, harvest or slaughter. */
enum class HoldGateKind { BLOCKED, UNKNOWN_DATE }

data class HoldGate(
    val kind: HoldGateKind = HoldGateKind.BLOCKED,
    val products: List<String> = emptyList(),
    /** The latest release date among blocking holds; null when one has no known date. */
    val releaseDate: String? = null
)

object HoldGateRules {

    /**
     * G22: a sale, harvest or slaughter is warned while any unreleased hold exists for the
     * item. A hold with no release date blocks too: the date is unknown, not past.
     */
    fun gate(holds: List<TreatmentHoldEntity>): HoldGate? {
        val blocking = holds.filter { HoldRules.isBlocking(it.releasedAt, it.deletedAt) }
        if (blocking.isEmpty()) return null
        val dates = blocking.mapNotNull { HoldRules.parseDate(it.releaseDate) }
        val latest = dates.maxOrNull()
        return HoldGate(
            kind = if (dates.size < blocking.size) HoldGateKind.UNKNOWN_DATE else HoldGateKind.BLOCKED,
            products = blocking.map { it.productName }.distinct(),
            releaseDate = latest?.toString()
        )
    }

    /**
     * The same warning from a raw Hub hold row, used before the phone has stored it.
     * releasedAt is a Hub timestamp; only a present value releases the hold.
     */
    fun gateFromHub(rows: List<HubHoldRow>): HoldGate? {
        val blocking = rows.filter { row ->
            row.deletedAt == null && HoldRules.isBlocking(row.releasedAt, null)
        }
        if (blocking.isEmpty()) return null
        val dates = blocking.mapNotNull { HoldRules.parseDate(it.releaseDate) }
        val latest = dates.maxOrNull()
        return HoldGate(
            kind = if (dates.size < blocking.size) HoldGateKind.UNKNOWN_DATE else HoldGateKind.BLOCKED,
            products = blocking.map { it.productName }.distinct(),
            releaseDate = latest?.toString()
        )
    }

    /** ISO day of a Hub/phone millis timestamp, for comparing activity days to release dates. */
    fun dayOf(epochMillis: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String =
        java.time.Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate().toString()

    fun isOnOrAfterRelease(dayIso: String, releaseDateIso: String?): Boolean {
        val day = parse(dayIso) ?: return false
        val release = parse(releaseDateIso) ?: return false
        return !day.isBefore(release)
    }

    /** A warning sentence key (engine side, no resources here). */
    fun warnReason(gate: HoldGate): HoldGateKind = gate.kind

    private fun parse(raw: String?): LocalDate? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        return try {
            LocalDate.parse(text)
        } catch (_: DateTimeParseException) {
            null
        }
    }
}
