package com.farmos.mobile.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G38: hand-worked money examples as tests with the sums in the comment.
 * All amounts are THB. Every expected value is derived by writing out the arithmetic
 * in the comment so a reader can verify the sum without running the code.
 */
class MoneyTest {

    // formatMoney: grouping thousands, no satang when whole, ฿ prefix.
    //   1250.0 -> ฿1,250          (1250 = 1,250)
    //   1250.50 -> ฿1,250.50      (1250.50 = 1,250.50)
    //   0.0 -> ฿0                 (0 = 0)
    //   12.0 -> ฿12               (12 = 12)
    //   1_000_000.0 -> ฿1,000,000 (1,000,000 = 1,000,000)
    //   1234567.89 -> ฿1,234,567.89 (1,234,567.89 = 1,234,567.89)
    //   -1250.0 -> -฿1,250        (-1250 = -1,250)
    //   1250.049999 -> ฿1,250.05  (1250.049999 rounds HALF_UP to 1250.05)
    @Test
    fun formatsBahtWithGroupingAndOptionalSatang() {
        assertEquals("฿1,250", formatMoney(1250.0))
        assertEquals("฿1,250.50", formatMoney(1250.5))
        assertEquals("฿0", formatMoney(0.0))
        assertEquals("฿12", formatMoney(12.0))
        assertEquals("฿1,000,000", formatMoney(1_000_000.0))
        assertEquals("฿1,234,567.89", formatMoney(1234567.89))
        assertEquals("-฿1,250", formatMoney(-1250.0))
        assertEquals("฿1,250.05", formatMoney(1250.049999))
    }

    // formatSatang: HALF_UP to 2 decimal places, plain digits.
    //   1250.5 -> "1250.50"       (1250.50)
    //   12.345 -> "12.35"         (12.345 rounds HALF_UP to 12.35)
    //   0.005 -> "0.01"           (0.005 rounds HALF_UP to 0.01)
    @Test
    fun satangStringsMatchHubHalfUpRule() {
        assertEquals("1250.50", formatSatang(1250.5))
        assertEquals("12.35", formatSatang(12.345))
        assertEquals("0.01", formatSatang(0.005))
    }

    // parseMoneyToSatang: satang-rounded baht; null when blank/invalid/not positive.
    //   "1250.50" -> 1250.5       (1250.50 parses to 1250.5)
    //   "12.345" -> 12.35         (12.345 rounds HALF_UP to 12.35)
    //   "" -> null                (blank)
    //   "abc" -> null             (invalid)
    //   "0" -> null               (not positive)
    //   "0.001" -> null           (rounds to 0.00, not positive)
    @Test
    fun parseMoneyToSatang_handWorked() {
        assertEquals(1250.5, parseMoneyToSatang("1250.50")!!, 0.0)
        assertEquals(12.35, parseMoneyToSatang("12.345")!!, 0.0)
        assertNull(parseMoneyToSatang(""))
        assertNull(parseMoneyToSatang("abc"))
        assertNull(parseMoneyToSatang("0"))
        assertNull(parseMoneyToSatang("0.001"))
    }

    // Pay example: buying 15 kg of feed at ฿22.00/kg = ฿330.00 (15 * 22.00 = 330.00).
    @Test
    fun payFeedPurchase_15kgAt22Baht() {
        val qty = 15.0
        val pricePerKg = 22.0
        val total = qty * pricePerKg // 15 * 22 = 330.00
        assertEquals(330.0, total, 1e-9)
        assertEquals("฿330", formatMoney(total))
        assertEquals("330.00", formatSatang(total))
    }

    // Pay example: selling 8.5 kg of vegetables at ฿35.50/kg = ฿301.75 (8.5 * 35.50 = 301.75).
    @Test
    fun payVegSale_8_5kgAt35_50Baht() {
        val qty = 8.5
        val pricePerKg = 35.5
        val total = qty * pricePerKg // 8.5 * 35.5 = 301.75
        assertEquals(301.75, total, 1e-9)
        assertEquals("฿301.75", formatMoney(total))
        assertEquals("301.75", formatSatang(total))
    }

    // Growth example: rice paddy yield grows from 4.0 tang to 5.5 tang (+1.5 tang),
    // at ฿15.00/kg per tang: 4.0 tang -> 60.0 kg, 5.5 tang -> 82.5 kg, gain 22.5 kg.
    @Test
    fun growthRiceYield_4To5_5Tang() {
        val firstTang = 4.0
        val secondTang = 5.5
        val gainTang = secondTang - firstTang // 5.5 - 4.0 = 1.5 tang gained
        assertEquals(1.5, gainTang, 1e-9)
        val firstKg = firstTang * 15.0 // 4.0 * 15 = 60.0 kg
        val secondKg = secondTang * 15.0 // 5.5 * 15 = 82.5 kg
        val gainKg = gainTang * 15.0 // 1.5 * 15 = 22.5 kg gained
        assertEquals(60.0, firstKg, 1e-9)
        assertEquals(82.5, secondKg, 1e-9)
        assertEquals(22.5, gainKg, 1e-9)
        assertEquals("฿900", formatMoney(firstKg * 15.0))      // 60.0 kg * ฿15 = ฿900
        assertEquals("฿1,237.50", formatMoney(secondKg * 15.0)) // 82.5 kg * ฿15 = ฿1,237.50
        assertEquals("฿337.50", formatMoney(gainKg * 15.0))     // 22.5 kg * ฿15 = ฿337.50
    }

    @Test
    fun thbCurrencyConstant() {
        assertEquals("THB", THB)
        assertEquals("฿", CURRENCY_SYMBOL)
    }
}
