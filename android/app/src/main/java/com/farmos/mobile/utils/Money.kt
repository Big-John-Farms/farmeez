package com.farmos.mobile.utils

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/**
 * G1/G2: money is THB everywhere and is always displayed one way: ฿1,250, or
 * ฿1,250.50 when there are satang. The currency code lives in one constant so a
 * later currency can replace it without touching call sites.
 */
const val THB = "THB"
const val CURRENCY_CODE = THB
const val CURRENCY_SYMBOL = "\u0e3f" // ฿

/** Formats a THB amount for display: ฿1,250 / ฿1,250.50 (negative: -฿1,250). */
fun formatMoney(value: Double): String {
    if (!value.isFinite()) return CURRENCY_SYMBOL + "0"
    val rounded = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros()
    val hasSatang = rounded.scale() > 0
    val number = NumberFormat.getNumberInstance(Locale.US).apply {
        minimumFractionDigits = if (hasSatang) 2 else 0
        maximumFractionDigits = if (hasSatang) 2 else 0
    }
    val sign = if (rounded.signum() < 0) "-" else ""
    return sign + CURRENCY_SYMBOL + number.format(rounded.abs())
}
