package com.farmos.mobile.feature.weigh

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G23 proof (SRP A2.3): 5 animals and 25 kg give a 5 kg average, previous samples give the
 * growth line, and missing or zero count/weight are refused the same way the Hub refuses them.
 */
class WeighRulesTest {

    private fun fields(
        count: String? = "5",
        total: String? = "25",
        unit: String? = "kg",
        day: String? = "2026-12-20",
        asset: String? = "animal-1",
        note: String? = null
    ) = WeighRules.validateDraft(asset, day, count, total, unit, note)

    private fun error(block: () -> WeighValidation): WeighError? =
        (block() as? WeighValidation.Rejected)?.error

    private fun sample(
        id: String,
        day: String,
        avg: String,
        unit: String = "kg",
        count: Int = 5,
        total: String = avg
    ) = WeighSample(
        id = id,
        assetId = "animal-1",
        day = day,
        sampleCount = count,
        totalWeight = BigDecimal(total),
        avgWeight = BigDecimal(avg),
        unit = unit
    )

    @Test
    fun fiveAnimalsAt25kgGive5kgAverage() {
        val ok = fields() as WeighValidation.Ok
        assertEquals(5, ok.fields.sampleCount)
        assertEquals("25.000", WeighRules.formatWire(ok.fields.totalWeight))
        assertEquals("5.000", WeighRules.formatWire(ok.fields.avgWeight))
        assertEquals("5", WeighRules.formatDisplay(ok.fields.avgWeight))
        assertEquals(BigDecimal("5.000"), WeighRules.average(BigDecimal("25"), 5))
        assertEquals(BigDecimal("5.000"), WeighRules.previewAverage("25", "5"))
        assertEquals("2026-12-20", ok.fields.day)
        assertEquals("kg", ok.fields.unit)
    }

    @Test
    fun averageRoundsHalfUpToThreeDecimalsLikeTheHub() {
        // 105.5 / 3 = 35.1666... -> 35.167 (same example as the Hub contract test).
        val ok = fields(count = "3", total = "105.5") as WeighValidation.Ok
        assertEquals("105.500", WeighRules.formatWire(ok.fields.totalWeight))
        assertEquals("35.167", WeighRules.formatWire(ok.fields.avgWeight))
        // 1 / 8 = 0.125 exactly; 1 / 16 = 0.0625 -> 0.063 with HALF_UP.
        assertEquals("0.125", WeighRules.formatWire(WeighRules.average(BigDecimal("1"), 8)))
        assertEquals("0.063", WeighRules.formatWire(WeighRules.average(BigDecimal("1"), 16)))
        // Trimmed input and note behave like the Hub mapper.
        val trimmed = WeighRules.validateDraft(
            " animal-1 ", " 2026-12-20 ", " 5 ", " 25.000 ", " kg ", "  morning "
        ) as WeighValidation.Ok
        assertEquals("animal-1", trimmed.fields.assetId)
        assertEquals("kg", trimmed.fields.unit)
        assertEquals("morning", trimmed.fields.note)
        assertNull((fields(note = "   ") as WeighValidation.Ok).fields.note)
        // Any real unit up to 32 chars is accepted, not only a preset list.
        val customUnit = fields(unit = " lb ") as WeighValidation.Ok
        assertEquals("lb", customUnit.fields.unit)
    }

    @Test
    fun missingOrZeroCountAndWeightAreRefused() {
        assertEquals(WeighError.MISSING_ASSET, error { fields(asset = "  ") })
        assertEquals(WeighError.BAD_DAY, error { fields(day = "20 Dec") })
        assertEquals(WeighError.MISSING_COUNT, error { fields(count = "") })
        assertEquals(WeighError.MISSING_COUNT, error { fields(count = "   ") })
        assertEquals(WeighError.BAD_COUNT, error { fields(count = "0") })
        assertEquals(WeighError.BAD_COUNT, error { fields(count = "-2") })
        assertEquals(WeighError.BAD_COUNT, error { fields(count = "1.5") })
        assertEquals(WeighError.COUNT_TOO_LARGE, error { fields(count = "2147483648") })
        assertEquals(WeighError.COUNT_TOO_LARGE, error { fields(count = "999999999999999999999") })
        assertEquals(WeighError.MISSING_TOTAL, error { fields(total = "") })
        assertEquals(WeighError.BAD_TOTAL, error { fields(total = "0") })
        assertEquals(WeighError.BAD_TOTAL, error { fields(total = "-1") })
        assertEquals(WeighError.BAD_TOTAL, error { fields(total = "25 kg") })
        // 0.0004 rounds to 0.000 at 3 decimals: too small, never silently zero.
        assertEquals(WeighError.TOTAL_TOO_SMALL, error { fields(total = "0.0004") })
        assertEquals(WeighError.TOTAL_TOO_LARGE, error { fields(total = "100000000000") })
        assertEquals(WeighError.MISSING_UNIT, error { fields(unit = " ") })
        assertEquals(WeighError.UNIT_TOO_LONG, error { fields(unit = "k".repeat(33)) })
        assertEquals(WeighError.NOTE_TOO_LONG, error { fields(note = "n".repeat(1001)) })
        // The exact bounds pass.
        assertTrue(fields(total = "0.001") is WeighValidation.Ok)
        assertTrue(fields(total = "99999999999.999") is WeighValidation.Ok)
        assertTrue(fields(count = "2147483647") is WeighValidation.Ok)
        assertTrue(fields(unit = "u".repeat(32)) is WeighValidation.Ok)
        assertNull(WeighRules.previewAverage("25", "0"))
        assertNull(WeighRules.previewAverage("", "5"))
        assertNull(WeighRules.previewAverage("abc", "5"))
    }

    @Test
    fun growthLineUsesPreviousSamplesInDateOrder() {
        val samples = listOf(
            sample("s2", "2026-12-15", "5.000"),
            sample("s1", "2026-12-01", "4.000")
        )
        val line = WeighRules.growthLine(samples)
        assertEquals(listOf("2026-12-01", "2026-12-15"), line.map { it.day })
        assertEquals(listOf("4.000", "5.000"), line.map { WeighRules.formatWire(it.avgWeight) })
        assertEquals(BigDecimal("1.000"), WeighRules.growthDelta(samples))
        assertEquals("+1", WeighRules.formatDelta(WeighRules.growthDelta(samples)!!))
        assertEquals("-0.5", WeighRules.formatDelta(BigDecimal("-0.500")))
        assertNull(WeighRules.growthDelta(samples.take(1)))
        assertTrue(WeighRules.growthLine(emptyList()).isEmpty())
    }

    @Test
    fun growthLineNeverMixesUnits() {
        val samples = listOf(
            sample("s1", "2026-12-01", "4000.000", unit = "g", count = 5, total = "20000"),
            sample("s2", "2026-12-15", "5.000", unit = "kg"),
            sample("s3", "2026-12-20", "5.500", unit = "kg")
        )
        val line = WeighRules.growthLine(samples)
        assertEquals(listOf("s2", "s3"), line.map { it.id })
        assertEquals(BigDecimal("0.500"), WeighRules.growthDelta(samples))
    }
}
