package com.farmos.mobile.feature.weigh

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.farmos.mobile.R
import com.farmos.mobile.ui.design5.D5Field
import com.farmos.mobile.ui.design5.D5Group
import com.farmos.mobile.ui.design5.D5SectionHeader
import com.farmos.mobile.ui.design5.d5ink
import com.farmos.mobile.ui.design5.d5red
import com.farmos.mobile.ui.design5.d5sub
import com.farmos.mobile.ui.design5.d5tint
import com.farmos.mobile.ui.theme.LocalFarmText
import com.farmos.mobile.ui.theme.LocalFarmeezColors
import com.farmos.mobile.utils.AppDateFormats
import java.time.LocalDate
import java.time.format.DateTimeParseException

@StringRes
fun weighErrorRes(error: WeighError): Int = when (error) {
    WeighError.MISSING_ASSET -> R.string.weigh_error_asset
    WeighError.BAD_DAY -> R.string.weigh_error_day
    WeighError.MISSING_COUNT -> R.string.weigh_error_count_missing
    WeighError.BAD_COUNT -> R.string.weigh_error_count
    WeighError.COUNT_TOO_LARGE -> R.string.weigh_error_count_large
    WeighError.MISSING_TOTAL -> R.string.weigh_error_total_missing
    WeighError.BAD_TOTAL -> R.string.weigh_error_total
    WeighError.TOTAL_TOO_SMALL -> R.string.weigh_error_total_small
    WeighError.TOTAL_TOO_LARGE -> R.string.weigh_error_total_large
    WeighError.MISSING_UNIT -> R.string.weigh_error_unit_missing
    WeighError.UNIT_TOO_LONG -> R.string.weigh_error_unit_long
    WeighError.NOTE_TOO_LONG -> R.string.weigh_error_note_long
    WeighError.ALREADY_EXISTS -> R.string.weigh_error_exists
}

private fun formatDay(iso: String): String {
    if (iso.isBlank()) return iso
    return try {
        LocalDate.parse(iso).format(AppDateFormats.of("d MMM yyyy"))
    } catch (_: DateTimeParseException) {
        iso
    }
}

/**
 * G23 record-screen section: number of animals + total weight -> live average per animal,
 * and a growth line built from the item's earlier samples. Works fully offline.
 */
@Composable
fun WeighRecordSection(
    visible: Boolean,
    sampleCount: String,
    onSampleCount: (String) -> Unit,
    totalWeight: String,
    onTotalWeight: (String) -> Unit,
    unit: String,
    onUnit: (String) -> Unit,
    existing: List<WeighSample>,
    @StringRes errorRes: Int? = null
) {
    if (!visible) return
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    val average = remember(sampleCount, totalWeight) {
        WeighRules.previewAverage(totalWeight, sampleCount)
    }
    val line = remember(existing) { WeighRules.growthLine(existing) }
    val cleanUnit = unit.trim()
    val showAverage = average != null && cleanUnit.isNotEmpty()

    D5SectionHeader(stringResource(R.string.weigh_section_title))
    D5Group {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(stringResource(R.string.weigh_section_hint), style = t.Detail, color = c.d5sub)
            D5Field(
                value = sampleCount,
                onValueChange = onSampleCount,
                label = stringResource(R.string.weigh_animals)
            )
            D5Field(
                value = totalWeight,
                onValueChange = onTotalWeight,
                label = stringResource(R.string.weigh_total_weight)
            )
            // Hub contract: unit is required and is not guessed. Free text so any real
            // unit (kg, g, lb, ...) can be entered; blank is refused on save.
            D5Field(
                value = unit,
                onValueChange = onUnit,
                label = stringResource(R.string.weigh_unit)
            )
            Text(stringResource(R.string.weigh_unit_hint), style = t.Detail, color = c.d5sub)
            Text(
                text = if (showAverage) {
                    stringResource(
                        R.string.weigh_average_preview,
                        WeighRules.formatDisplay(average!!),
                        cleanUnit
                    )
                } else {
                    stringResource(R.string.weigh_average_hint)
                },
                style = if (showAverage) t.RowName else t.Detail,
                color = if (showAverage) c.d5ink else c.d5sub
            )
            if (errorRes != null) {
                Text(stringResource(errorRes), style = t.Detail, color = c.d5red)
            }
        }
    }

    if (line.isNotEmpty()) {
        D5SectionHeader(stringResource(R.string.weigh_growth_title))
        D5Group {
            WeighGrowthContent(line)
        }
    }
}

@Composable
fun WeighSummaryCard(samples: List<WeighSample>, modifier: Modifier = Modifier) {
    val line = remember(samples) { WeighRules.growthLine(samples) }
    if (line.isEmpty()) return
    Column(modifier.fillMaxWidth()) {
        D5SectionHeader(stringResource(R.string.weigh_growth_title))
        D5Group { WeighGrowthContent(line) }
    }
}

@Composable
private fun WeighGrowthContent(line: List<WeighSample>) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    val latest = line.last()
    val delta = remember(line) { WeighRules.growthDelta(line) }
    Column(
        Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(
                R.string.weigh_growth_latest,
                WeighRules.formatDisplay(latest.avgWeight),
                latest.unit,
                formatDay(latest.day)
            ),
            style = t.RowName,
            color = c.d5ink
        )
        WeighGrowthChart(line)
        if (delta != null) {
            Text(
                text = stringResource(
                    R.string.weigh_growth_change,
                    WeighRules.formatDelta(delta),
                    latest.unit
                ),
                style = t.Detail,
                color = c.d5sub
            )
        }
        if (line.size >= 2) {
            Text(
                text = stringResource(R.string.weigh_growth_previous),
                style = t.Detail,
                color = c.d5sub
            )
            line.takeLast(3).forEach { sample ->
                Text(
                    text = stringResource(
                        R.string.weigh_growth_point,
                        formatDay(sample.day),
                        WeighRules.formatDisplay(sample.avgWeight),
                        sample.unit
                    ),
                    style = t.Detail,
                    color = c.d5sub
                )
                Text(
                    text = stringResource(
                        R.string.weigh_growth_counts,
                        sample.sampleCount,
                        WeighRules.formatDisplay(sample.totalWeight),
                        sample.unit
                    ),
                    style = t.Detail,
                    color = c.d5sub
                )
            }
        }
    }
}

@Composable
private fun WeighGrowthChart(samples: List<WeighSample>, modifier: Modifier = Modifier) {
    val accent = LocalFarmeezColors.current.d5tint
    val grid = LocalFarmeezColors.current.d5sub.copy(alpha = 0.25f)
    val values = samples.map { it.avgWeight.toFloat() }
    val minValue = values.minOrNull() ?: 0f
    val maxValue = values.maxOrNull() ?: 0f
    val span = maxValue - minValue
    Canvas(
        modifier
            .fillMaxWidth()
            .height(110.dp)  // R5 fixed presentational size
            .padding(vertical = 4.dp)
    ) {
        val left = 10.dp.toPx()
        val right = size.width - 10.dp.toPx()
        val top = 10.dp.toPx()
        val bottom = size.height - 10.dp.toPx()
        if (right <= left || bottom <= top) return@Canvas
        drawLine(grid, Offset(left, bottom), Offset(right, bottom), strokeWidth = 1f)
        fun yFor(value: Float): Float {
            if (span <= 0f) return (top + bottom) / 2f
            return bottom - ((value - minValue) / span) * (bottom - top)
        }
        if (samples.size == 1) {
            val y = yFor(values[0])
            drawCircle(accent, radius = 5.dp.toPx(), center = Offset((left + right) / 2f, y))
            return@Canvas
        }
        val path = Path()
        samples.forEachIndexed { index, sample ->
            val x = left + (right - left) * index / (samples.size - 1)
            val point = Offset(x, yFor(values[index]))
            if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
        }
        drawPath(
            path = path,
            color = accent,
            style = Stroke(
                width = 2.5.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
        samples.forEachIndexed { index, _ ->
            val x = left + (right - left) * index / (samples.size - 1)
            val point = Offset(x, yFor(values[index]))
            drawCircle(accent, radius = 4.dp.toPx(), center = point)
        }
    }
}
