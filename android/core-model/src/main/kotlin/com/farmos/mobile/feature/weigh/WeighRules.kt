package com.farmos.mobile.feature.weigh

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * G23 (SRP A2.3): pure rules for weighing a batch of animals. Number of animals and total
 * weight give the average; previous samples give the growth line. The same limits and
 * rounding as the Hub's weigh_sample contract (H15): weights fit Numeric(14,3), 3 decimals,
 * ROUND_HALF_UP, sample count is a positive 32-bit int, unit and day are required.
 */
enum class WeighError {
    MISSING_ASSET,
    BAD_DAY,
    MISSING_COUNT,
    BAD_COUNT,
    COUNT_TOO_LARGE,
    MISSING_TOTAL,
    BAD_TOTAL,
    TOTAL_TOO_SMALL,
    TOTAL_TOO_LARGE,
    MISSING_UNIT,
    UNIT_TOO_LONG,
    NOTE_TOO_LONG,
    ALREADY_EXISTS
}

data class WeighFields(
    val assetId: String,
    val day: String,
    val sampleCount: Int,
    val totalWeight: BigDecimal,
    val avgWeight: BigDecimal,
    val unit: String,
    val note: String?
)

sealed interface WeighValidation {
    data class Ok(val fields: WeighFields) : WeighValidation
    data class Rejected(val error: WeighError) : WeighValidation
}

/** One weighing sample in the Hub's weigh_sample shape. */
data class WeighSample(
    val id: String,
    val assetId: String,
    val day: String,
    val sampleCount: Int,
    val totalWeight: BigDecimal,
    val avgWeight: BigDecimal,
    val unit: String,
    val note: String? = null
)

object WeighRules {
    const val MAX_SAMPLE_COUNT = 2_147_483_647
    const val MAX_UNIT = 32
    const val MAX_NOTE = 1000
    val MAX_WEIGHT: BigDecimal = BigDecimal("99999999999.999")
    val QUANTITY_STEP: BigDecimal = BigDecimal("0.001")

    fun parseDay(raw: String?): LocalDate? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        return try {
            LocalDate.parse(text)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    /** Average weight per animal, rounded to 3 decimals like the Hub (ROUND_HALF_UP). */
    fun average(totalWeight: BigDecimal, sampleCount: Int): BigDecimal =
        totalWeight.divide(BigDecimal(sampleCount), 3, RoundingMode.HALF_UP)

    /** "5.000" -> "5"; "35.167" -> "35.167". Display only, never the wire value. */
    fun formatDisplay(value: BigDecimal): String {
        val plain = value.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        return if (plain == "-0" || plain == "-0.0") "0" else plain
    }

    /** Wire value: always 3 decimals (the Hub's Numeric(14,3) shape). */
    fun formatWire(value: BigDecimal): String =
        value.setScale(3, RoundingMode.HALF_UP).toPlainString()

    fun formatDelta(delta: BigDecimal): String {
        val plain = formatDisplay(delta)
        return if (delta.signum() > 0) "+$plain" else plain
    }

    /**
     * Live preview for the form: average per animal, or null while either field is not
     * yet a usable positive whole number / positive weight.
     */
    fun previewAverage(totalWeightText: String?, sampleCountText: String?): BigDecimal? {
        val (count, total) = parseCountAndTotal(sampleCountText, totalWeightText) ?: return null
        if (count <= 0 || total <= BigDecimal.ZERO) return null
        val rounded = total.setScale(3, RoundingMode.HALF_UP)
        if (rounded <= BigDecimal.ZERO || rounded > MAX_WEIGHT) return null
        return average(rounded, count)
    }

    private fun parseCountAndTotal(
        sampleCountText: String?,
        totalWeightText: String?
    ): Pair<Int, BigDecimal>? {
        val countText = sampleCountText?.trim().orEmpty()
        if (countText.isEmpty() || !countText.all { it.isDigit() }) return null
        val count = countText.toLongOrNull()?.takeIf { it in 1..MAX_SAMPLE_COUNT }?.toInt() ?: return null
        val totalText = totalWeightText?.trim().orEmpty()
        if (totalText.isEmpty()) return null
        val total = runCatching { BigDecimal(totalText) }.getOrNull() ?: return null
        return count to total
    }

    /** Validates and trims a new sample the way the Hub's sync mapper will. */
    fun validateDraft(
        assetId: String?,
        dayIso: String?,
        sampleCountText: String?,
        totalWeightText: String?,
        unit: String?,
        note: String?
    ): WeighValidation {
        val asset = assetId?.trim().orEmpty()
        if (asset.isEmpty()) return WeighValidation.Rejected(WeighError.MISSING_ASSET)

        val day = parseDay(dayIso) ?: return WeighValidation.Rejected(WeighError.BAD_DAY)

        val countText = sampleCountText?.trim().orEmpty()
        if (countText.isEmpty()) return WeighValidation.Rejected(WeighError.MISSING_COUNT)
        if (!countText.all { it.isDigit() }) return WeighValidation.Rejected(WeighError.BAD_COUNT)
        val countLong = countText.toLongOrNull() ?: return WeighValidation.Rejected(WeighError.COUNT_TOO_LARGE)
        if (countLong == 0L) return WeighValidation.Rejected(WeighError.BAD_COUNT)
        if (countLong > MAX_SAMPLE_COUNT) return WeighValidation.Rejected(WeighError.COUNT_TOO_LARGE)
        val count = countLong.toInt()

        val totalText = totalWeightText?.trim().orEmpty()
        if (totalText.isEmpty()) return WeighValidation.Rejected(WeighError.MISSING_TOTAL)
        val rawTotal = try {
            BigDecimal(totalText)
        } catch (_: NumberFormatException) {
            return WeighValidation.Rejected(WeighError.BAD_TOTAL)
        }
        if (rawTotal <= BigDecimal.ZERO) return WeighValidation.Rejected(WeighError.BAD_TOTAL)
        val total = rawTotal.setScale(3, RoundingMode.HALF_UP)
        if (total <= BigDecimal.ZERO) return WeighValidation.Rejected(WeighError.TOTAL_TOO_SMALL)
        if (total > MAX_WEIGHT) return WeighValidation.Rejected(WeighError.TOTAL_TOO_LARGE)

        val cleanUnit = unit?.trim().orEmpty()
        if (cleanUnit.isEmpty()) return WeighValidation.Rejected(WeighError.MISSING_UNIT)
        if (cleanUnit.length > MAX_UNIT) return WeighValidation.Rejected(WeighError.UNIT_TOO_LONG)

        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanNote != null && cleanNote.length > MAX_NOTE) {
            return WeighValidation.Rejected(WeighError.NOTE_TOO_LONG)
        }

        return WeighValidation.Ok(
            WeighFields(
                assetId = asset,
                day = day.toString(),
                sampleCount = count,
                totalWeight = total,
                avgWeight = average(total, count),
                unit = cleanUnit,
                note = cleanNote
            )
        )
    }

    /**
     * The growth line for one item: samples in date order, using only the unit of the most
     * recent sample so a graph never mixes kg and g. Input order is kept for the same day.
     */
    fun growthLine(samples: List<WeighSample>): List<WeighSample> {
        if (samples.isEmpty()) return emptyList()
        val chronological = samples.sortedBy { it.day }
        val unit = chronological.last().unit.trim()
        return chronological.filter { it.unit.trim().equals(unit, ignoreCase = true) }
    }

    /** Change in average weight per animal from the first to the latest sample on the line. */
    fun growthDelta(samples: List<WeighSample>): BigDecimal? {
        val line = growthLine(samples)
        if (line.size < 2) return null
        return line.last().avgWeight.subtract(line.first().avgWeight)
            .setScale(3, RoundingMode.HALF_UP)
    }
}
