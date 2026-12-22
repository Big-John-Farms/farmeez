package com.farmos.mobile.data.report

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.farmos.mobile.utils.AppDateFormats

// docs/02 §15 — date filter presets. All ranges are local-time day boundaries so a farmer
// selecting "Today" gets midnight-to-now local, not UTC.
enum class ReportDateRange {
    TODAY, WEEK, MONTH, YEAR, CUSTOM;

    fun startEnd(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Pair<Long, Long> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val start = when (this) {
            TODAY -> today.atStartOfDay(zone).toInstant().toEpochMilli()
            WEEK -> today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
            MONTH -> today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
            YEAR -> today.withDayOfYear(1).atStartOfDay(zone).toInstant().toEpochMilli()
            CUSTOM -> today.atStartOfDay(zone).toInstant().toEpochMilli()
        }
        val end = when (this) {
            CUSTOM -> now
            else -> today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        }
        return start to end
    }

    companion object {
        fun fromName(name: String?): ReportDateRange =
            entries.firstOrNull { it.name == name } ?: TODAY
    }
}

// Convenience for the UI: format a millis instant as a local date string.
// build49 — day-first (d MMM yyyy) matches the app's other date displays and Thai locale.
fun Long.toLocalDateText(zone: ZoneId = ZoneId.systemDefault()): String {
    val date: LocalDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()
    return date.format(DAY_FIRST_FORMAT)
}

private val DAY_FIRST_FORMAT: DateTimeFormatter = AppDateFormats.of("d MMM yyyy")
