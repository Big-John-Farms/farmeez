package com.farmos.mobile.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThaiFarmUnitConverterTest {

    @Test
    fun raiNganSqWaToSqm_composesThaiUnits() {
        assertEquals(1600.0, ThaiFarmUnitConverter.raiNganSqWaToSqm(1.0), 1e-9)
        assertEquals(400.0, ThaiFarmUnitConverter.raiNganSqWaToSqm(0.0, 1.0), 1e-9)
        assertEquals(4.0, ThaiFarmUnitConverter.raiNganSqWaToSqm(0.0, 0.0, 1.0), 1e-9)
        assertEquals(
            1600.0 * 2 + 400.0 * 3 + 4.0 * 5,
            ThaiFarmUnitConverter.raiNganSqWaToSqm(2.0, 3.0, 5.0),
            1e-9
        )
    }

    @Test
    fun sqmToThaiLandText_breaksDownRaiNganSqWa() {
        assertEquals("0 ไร่ 0 งาน 0 ตร.ว.", ThaiFarmUnitConverter.sqmToThaiLandText(0.0))
        assertEquals("1 ไร่ 0 งาน 0 ตร.ว.", ThaiFarmUnitConverter.sqmToThaiLandText(1600.0))
        assertEquals(
            "5 ไร่ 1 งาน 20 ตร.ว.",
            ThaiFarmUnitConverter.sqmToThaiLandText(1600.0 * 5 + 400.0 + 20.0 * 4)
        )
    }

    @Test
    fun paddyRiceTangToKg_usesDefaultFifteen() {
        assertEquals(0.0, ThaiFarmUnitConverter.paddyRiceTangToKg(0.0), 1e-9)
        assertEquals(15.0, ThaiFarmUnitConverter.paddyRiceTangToKg(1.0), 1e-9)
        assertEquals(150.0, ThaiFarmUnitConverter.paddyRiceTangToKg(10.0), 1e-9)
    }

    @Test
    fun paddyRiceTangToKg_respectsCustomKgPerTang() {
        assertEquals(13.5, ThaiFarmUnitConverter.paddyRiceTangToKg(1.0, kgPerTang = 13.5), 1e-9)
        assertEquals(12.0, ThaiFarmUnitConverter.paddyRiceTangToKg(2.0, kgPerTang = 6.0), 1e-9)
    }

    @Test
    fun tangKg_roundTrips() {
        val kg = ThaiFarmUnitConverter.paddyRiceTangToKg(7.0, kgPerTang = 14.0)
        assertEquals(7.0, ThaiFarmUnitConverter.kgToPaddyRiceTang(kg, kgPerTang = 14.0), 1e-9)
    }

    @Test
    fun areaToSqm_mapsThaiUnits() {
        assertEquals(1600.0, ThaiFarmUnitConverter.areaToSqm(1.0, "rai"), 1e-9)
        assertEquals(400.0, ThaiFarmUnitConverter.areaToSqm(1.0, "ngan"), 1e-9)
        assertEquals(4.0, ThaiFarmUnitConverter.areaToSqm(1.0, "sqwa"), 1e-9)
        assertEquals(123.0, ThaiFarmUnitConverter.areaToSqm(123.0, "sqm"), 1e-9)
        assertEquals(99.0, ThaiFarmUnitConverter.areaToSqm(99.0, "unknown-code"), 1e-9)
    }

    @Test
    fun sqmToArea_roundTripsThroughArea() {
        val sqm = 1600 * 2 + 400 + 4 * 7.5
        assertEquals(sqm, ThaiFarmUnitConverter.areaToSqm(ThaiFarmUnitConverter.sqmToArea(sqm, "rai"), "rai"), 1e-9)
        assertEquals(sqm, ThaiFarmUnitConverter.areaToSqm(ThaiFarmUnitConverter.sqmToArea(sqm, "ngan"), "ngan"), 1e-9)
    }

    @Test
    fun formatNumber_dropsTrailingZeros() {
        assertEquals("50", ThaiFarmUnitConverter.formatNumber(50.0))
        assertEquals("2.5", ThaiFarmUnitConverter.formatNumber(2.5))
        assertEquals("1600", ThaiFarmUnitConverter.formatNumber(1600.0))
        assertEquals("1.33", ThaiFarmUnitConverter.formatNumber(1.333333))
        assertEquals("-3", ThaiFarmUnitConverter.formatNumber(-3.0))
    }

    @Test
    fun conversionConstants_areStandard() {
        assertTrue(ThaiFarmUnitConverter.SQM_PER_RAI > ThaiFarmUnitConverter.SQM_PER_NGAN)
        assertEquals(1600.0 / 400.0, ThaiFarmUnitConverter.SQM_PER_RAI / ThaiFarmUnitConverter.SQM_PER_NGAN, 1e-9)
        assertEquals(4.0, ThaiFarmUnitConverter.SQM_PER_SQWA, 1e-9)
    }
}
