package com.farmos.mobile.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G38: core-model tests for ThaiFarmUnitConverter (3 call sites, no core-model test yet).
 * Thai land-area and rice-weight conversions, pure math with hand-worked sums.
 */
class ThaiFarmUnitConverterTest {

    // raiNganSqWaToSqm: 1 rai = 1,600 sqm, 1 ngan = 400 sqm, 1 sq wa = 4 sqm.
    //   2 rai + 3 ngan + 5 sq wa = (2*1600) + (3*400) + (5*4) = 3200 + 1200 + 20 = 4420
    @Test
    fun raiNganSqWaToSqm_composesThaiUnits() {
        assertEquals(1600.0, ThaiFarmUnitConverter.raiNganSqWaToSqm(1.0), 1e-9)
        assertEquals(400.0, ThaiFarmUnitConverter.raiNganSqWaToSqm(0.0, 1.0), 1e-9)
        assertEquals(4.0, ThaiFarmUnitConverter.raiNganSqWaToSqm(0.0, 0.0, 1.0), 1e-9)
        assertEquals(4420.0, ThaiFarmUnitConverter.raiNganSqWaToSqm(2.0, 3.0, 5.0), 1e-9)
    }

    // sqmToThaiLandText: 1600*5 + 400 + 20*4 = 8000 + 400 + 80 = 8480 sqm
    //   -> 5 ไร่ 1 งาน 20 ตร.ว.
    @Test
    fun sqmToThaiLandText_breaksDownRaiNganSqWa() {
        assertEquals("0 ไร่ 0 งาน 0 ตร.ว.", ThaiFarmUnitConverter.sqmToThaiLandText(0.0))
        assertEquals("1 ไร่ 0 งาน 0 ตร.ว.", ThaiFarmUnitConverter.sqmToThaiLandText(1600.0))
        assertEquals("5 ไร่ 1 งาน 20 ตร.ว.", ThaiFarmUnitConverter.sqmToThaiLandText(8480.0))
    }

    // paddyRiceTangToKg: default 15 kg per tang.
    //   1 tang -> 15 kg, 10 tang -> 150 kg, 1 tang at 13.5 kg/tang -> 13.5 kg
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

    // tangKg round trip: 7 tang * 14 kg/tang = 98 kg; 98 / 14 = 7 tang
    @Test
    fun tangKg_roundTrips() {
        val kg = ThaiFarmUnitConverter.paddyRiceTangToKg(7.0, kgPerTang = 14.0) // 7 * 14 = 98
        assertEquals(98.0, kg, 1e-9)
        assertEquals(7.0, ThaiFarmUnitConverter.kgToPaddyRiceTang(kg, kgPerTang = 14.0), 1e-9) // 98 / 14 = 7
    }

    // areaToSqm: 1 rai = 1600, 1 ngan = 400, 1 sqwa = 4, sqm passthrough
    @Test
    fun areaToSqm_mapsThaiUnits() {
        assertEquals(1600.0, ThaiFarmUnitConverter.areaToSqm(1.0, "rai"), 1e-9)
        assertEquals(400.0, ThaiFarmUnitConverter.areaToSqm(1.0, "ngan"), 1e-9)
        assertEquals(4.0, ThaiFarmUnitConverter.areaToSqm(1.0, "sqwa"), 1e-9)
        assertEquals(123.0, ThaiFarmUnitConverter.areaToSqm(123.0, "sqm"), 1e-9)
        assertEquals(99.0, ThaiFarmUnitConverter.areaToSqm(99.0, "unknown-code"), 1e-9)
    }

    // sqmToArea round trip: 1600*2 + 400 + 4*7.5 = 3200 + 400 + 30 = 3630 sqm
    @Test
    fun sqmToArea_roundTripsThroughArea() {
        val sqm = 3630.0
        assertEquals(sqm, ThaiFarmUnitConverter.areaToSqm(ThaiFarmUnitConverter.sqmToArea(sqm, "rai"), "rai"), 1e-9)
        assertEquals(sqm, ThaiFarmUnitConverter.areaToSqm(ThaiFarmUnitConverter.sqmToArea(sqm, "ngan"), "ngan"), 1e-9)
    }

    // formatNumber: integer values lose decimal, others keep up to 2 places.
    //   50.0 -> "50", 2.5 -> "2.5", 1600.0 -> "1600", 1.333333 -> "1.33", -3.0 -> "-3"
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
        assertEquals(4.0, ThaiFarmUnitConverter.SQM_PER_RAI / ThaiFarmUnitConverter.SQM_PER_NGAN, 1e-9) // 1600/400 = 4
        assertEquals(4.0, ThaiFarmUnitConverter.SQM_PER_SQWA, 1e-9)
    }
}
