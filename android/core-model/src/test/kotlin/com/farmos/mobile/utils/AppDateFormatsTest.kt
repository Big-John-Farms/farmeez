package com.farmos.mobile.utils

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G38: tests for AppDateFormats, the most-used core-model helper without a test (23 call sites).
 * The chronology is pinned to ISO so the YEAR always renders as CE (2026) even under a Thai
 * locale, where java.time would otherwise default to ThaiBuddhist (2569).
 */
class AppDateFormatsTest {

    // ISO year under English locale: 2026-12-23 renders as "23/12/2026".
    @Test
    fun isoYearUnderEnglishLocale() {
        val f = AppDateFormats.of("dd/MM/yyyy", Locale.ENGLISH)
        assertEquals("23/12/2026", f.format(LocalDate.of(2026, 12, 23)))
    }

    // ISO year under Thai locale: still 2026, NOT 2569 (ThaiBuddhist default would be 2569).
    @Test
    fun isoYearUnderThaiLocaleStaysCE() {
        val f = AppDateFormats.of("dd/MM/yyyy", Locale("th", "TH"))
        assertEquals("23/12/2026", f.format(LocalDate.of(2026, 12, 23)))
    }

    // Month name localizes: December = "ธันวาคม" under Thai locale.
    @Test
    fun monthNameLocalizesToThai() {
        val f = AppDateFormats.of("dd MMMM yyyy", Locale("th", "TH"))
        val out = f.format(LocalDate.of(2026, 12, 23))
        assertTrue("Thai month name expected, got $out", out.contains("ธันวาคม"))
        assertTrue("ISO year 2026 present", out.contains("2026"))
    }

    // Default locale is used when none supplied.
    @Test
    fun defaultLocaleIsUsed() {
        val f = AppDateFormats.of("yyyy")
        assertEquals("2026", f.format(LocalDate.of(2026, 1, 1)))
    }
}
