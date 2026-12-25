package com.farmos.mobile.utils

import java.util.Locale

// docs/04 §7 — Thai land-area and rice-weight conversions. Pure object: no resources access,
// so UI code maps area-unit codes to localized labels via string resources.
object ThaiFarmUnitConverter {

    const val SQM_PER_RAI = 1600.0
    const val SQM_PER_NGAN = 400.0
    const val SQM_PER_SQWA = 4.0

    fun raiNganSqWaToSqm(rai: Double, ngan: Double = 0.0, sqWa: Double = 0.0): Double =
        (rai * SQM_PER_RAI) + (ngan * SQM_PER_NGAN) + (sqWa * SQM_PER_SQWA)

    // "5 ไร่ 1 งาน 20.0 ตร.ว." — Thai land-text breakdown (used by TH locales; EN UI formats via formatNumber).
    fun sqmToThaiLandText(sqm: Double): String {
        var remaining = sqm
        val rai = (remaining / SQM_PER_RAI).toInt()
        remaining %= SQM_PER_RAI
        val ngan = (remaining / SQM_PER_NGAN).toInt()
        remaining %= SQM_PER_NGAN
        val sqWa = remaining / SQM_PER_SQWA
        return "$rai ไร่ $ngan งาน ${formatNumber(sqWa)} ตร.ว."
    }

    // Default only - user-editable in Settings, real weight varies with moisture/variety/region.
    fun paddyRiceTangToKg(tang: Double, kgPerTang: Double = 15.0): Double = tang * kgPerTang
    fun kgToPaddyRiceTang(kg: Double, kgPerTang: Double = 15.0): Double = kg / kgPerTang

    /** FieldDetailsEntity.areaUnit codes: "sqm" | "rai" | "ngan" | "sqwa" (docs/01 §3). */
    fun areaToSqm(value: Double, unit: String): Double = when (unit) {
        "rai" -> value * SQM_PER_RAI
        "ngan" -> value * SQM_PER_NGAN
        "sqwa" -> value * SQM_PER_SQWA
        else -> value // "sqm" and any unknown code fall back to square metres
    }

    fun sqmToArea(sqm: Double, unit: String): Double = when (unit) {
        "rai" -> sqm / SQM_PER_RAI
        "ngan" -> sqm / SQM_PER_NGAN
        "sqwa" -> sqm / SQM_PER_SQWA
        else -> sqm
    }

    /** "50" / "2.5" / "1,600" — integer values lose the decimal, others keep up to 2 places. */
    fun formatNumber(value: Double): String {
        val abs = kotlin.math.abs(value)
        return if (abs % 1.0 == 0.0) {
            value.toLong().toString()
        } else {
            String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
        }
    }
}
