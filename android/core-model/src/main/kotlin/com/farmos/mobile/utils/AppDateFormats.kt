package com.farmos.mobile.utils

import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter

// Date display policy: month/day names localize to the device locale (Thai included), but the
// chronology is pinned to ISO so the YEAR always renders as CE (2026). Under a Thai locale,
// java.time defaults to ThaiBuddhist chronology and bare formatters render "2569" while the
// Material3 DatePicker shows ISO years — this keeps every screen consistent with the pickers.
object AppDateFormats {
    fun of(pattern: String, locale: java.util.Locale = java.util.Locale.getDefault()): DateTimeFormatter =
        DateTimeFormatter.ofPattern(pattern, locale).withChronology(IsoChronology.INSTANCE)
}
