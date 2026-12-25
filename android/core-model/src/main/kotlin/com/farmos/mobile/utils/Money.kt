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

/**
 * G24: rounds a THB amount to satang with the same HALF_UP rule as the Hub
 * (services/money.py `money()`) and returns plain digits ("12.34") for the
 * log payload, so both sides store and show the same satang.
 */
fun formatSatang(value: Double): String {
    if (!value.isFinite()) return "0.00"
    return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString()
}

/** G24: parses typed THB into satang-rounded baht; null when blank, invalid, or not positive. */
fun parseMoneyToSatang(text: String): Double? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    val parsed = trimmed.toBigDecimalOrNull() ?: return null
    val rounded = parsed.setScale(2, RoundingMode.HALF_UP)
    if (rounded.signum() <= 0) return null
    return rounded.toDouble()
}
