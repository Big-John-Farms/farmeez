package com.farmos.mobile.feature.holds

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.farmos.mobile.R
import com.farmos.mobile.data.holds.HoldGate
import com.farmos.mobile.data.holds.HoldGateKind
import com.farmos.mobile.ui.design5.D5Field
import com.farmos.mobile.ui.design5.D5Group
import com.farmos.mobile.ui.design5.D5Row
import com.farmos.mobile.ui.design5.D5SectionHeader
import com.farmos.mobile.ui.design5.FarmDatePickerDialog
import com.farmos.mobile.ui.design5.d5ink
import com.farmos.mobile.ui.design5.d5red
import com.farmos.mobile.ui.design5.d5sub
import com.farmos.mobile.ui.theme.LocalFarmText
import com.farmos.mobile.ui.theme.LocalFarmeezColors
import com.farmos.mobile.utils.AppDateFormats
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException

/** G22: the plain sentence for a refused hold field. */
@StringRes
fun holdErrorRes(error: HoldError): Int = when (error) {
    HoldError.MISSING_ASSET -> R.string.hold_error_asset
    HoldError.MISSING_PRODUCT, HoldError.PRODUCT_TOO_LONG -> R.string.hold_error_product
    HoldError.MISSING_REASON, HoldError.REASON_TOO_LONG -> R.string.hold_error_reason
    HoldError.MISSING_OUTPUT, HoldError.OUTPUT_TOO_LONG -> R.string.hold_error_output
    HoldError.BAD_TREATED_ON -> R.string.hold_error_treated
    HoldError.BAD_DAYS -> R.string.hold_error_days
    HoldError.BAD_RELEASE_DATE -> R.string.hold_error_date
    HoldError.RELEASE_BEFORE_TREATED -> R.string.hold_error_release_before_treated
    HoldError.MISSING_SOURCE, HoldError.SOURCE_TOO_SHORT, HoldError.SOURCE_TOO_LONG -> R.string.hold_error_source
    HoldError.NOTE_TOO_LONG -> R.string.hold_error_note
    HoldError.NOT_FOUND -> R.string.hold_error_not_found
    HoldError.ALREADY_EXISTS -> R.string.hold_error_exists
    HoldError.RELEASED -> R.string.hold_extend_released
    HoldError.UNKNOWN_DATE -> R.string.hold_extend_unknown
    HoldError.SHORTEN -> R.string.hold_extend_short
}

@Composable
fun holdOutputLabel(code: String): String = when (code) {
    "meat" -> stringResource(R.string.hold_output_meat)
    "milk" -> stringResource(R.string.hold_output_milk)
    "eggs" -> stringResource(R.string.hold_output_eggs)
    "fish" -> stringResource(R.string.hold_output_fish)
    "slaughter" -> stringResource(R.string.hold_output_slaughter)
    "treatment" -> stringResource(R.string.hold_output_treatment)
    else -> stringResource(R.string.hold_output_other)
}

@Composable
fun holdStatusLine(hold: HoldView): String = when (hold.status) {
    HoldStatus.RELEASED -> stringResource(R.string.hold_status_released)
    HoldStatus.UNKNOWN -> stringResource(R.string.hold_unknown_date)
    HoldStatus.ACTIVE -> stringResource(R.string.hold_status_active, hold.daysLeft ?: 0)
    HoldStatus.DUE_REVIEW -> hold.daysOver?.takeIf { it > 0 }
        ?.let { stringResource(R.string.hold_status_past, it) }
        ?: stringResource(R.string.hold_status_due)
}

private fun formatDay(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return try {
        LocalDate.parse(iso).format(AppDateFormats.of("d MMM yyyy"))
    } catch (_: DateTimeParseException) {
        iso
    }
}

/**
 * G22 record-screen section: the days from the label (never prefilled), the affected
 * output and where the days came from. Existing holds of the item are listed; a phone
 * may only make one longer, never release it.
 */
@Composable
fun HoldRecordSection(
    visible: Boolean,
    product: String,
    onProduct: (String) -> Unit,
    reason: String,
    onReason: (String) -> Unit,
    output: String,
    onOutput: (String) -> Unit,
    days: String,
    onDays: (String) -> Unit,
    source: String,
    onSource: (String) -> Unit,
    note: String,
    onNote: (String) -> Unit,
    treatedOnIso: String,
    existing: List<HoldView>,
    onExtend: (holdId: String, newReleaseDateIso: String) -> Unit,
    @StringRes errorRes: Int? = null
) {
    if (!visible) return
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    var outputMenu by remember { mutableStateOf(false) }
    var extending by remember { mutableStateOf<HoldView?>(null) }
    var pickingDate by remember { mutableStateOf(false) }

    D5SectionHeader(stringResource(R.string.hold_section_title), red = true)
    D5Group {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.hold_section_hint), style = t.Detail, color = c.d5sub)
            D5Field(value = product, onValueChange = onProduct, label = stringResource(R.string.hold_product))
            D5Field(value = reason, onValueChange = onReason, label = stringResource(R.string.hold_reason))
            Box {
                D5Row(
                    title = stringResource(R.string.hold_output),
                    value = holdOutputLabel(output),
                    chevron = true,
                    onClick = { outputMenu = true }
                )
                DropdownMenu(expanded = outputMenu, onDismissRequest = { outputMenu = false }) {
                    HoldRules.OUTPUT_TYPES.forEach { code ->
                        DropdownMenuItem(
                            text = { Text(holdOutputLabel(code)) },
                            onClick = {
                                onOutput(code)
                                outputMenu = false
                            }
                        )
                    }
                }
            }
            D5Field(
                value = days,
                onValueChange = onDays,
                label = stringResource(R.string.hold_days)
            )
            val releasePreview = HoldRules.releaseDateFromDays(treatedOnIso, days).first
            Text(
                text = if (releasePreview == null) {
                    stringResource(R.string.hold_date_unknown_yet)
                } else {
                    stringResource(R.string.hold_release_preview, formatDay(releasePreview))
                },
                style = t.Detail,
                color = if (releasePreview == null) c.d5red else c.d5ink
            )
            D5Field(value = source, onValueChange = onSource, label = stringResource(R.string.hold_source))
            D5Field(value = note, onValueChange = onNote, label = stringResource(R.string.hold_note))
            if (errorRes != null) {
                Text(stringResource(errorRes), style = t.Detail, color = c.d5red)
            }
        }
    }

    if (existing.isNotEmpty()) {
        D5SectionHeader(stringResource(R.string.hold_current))
        D5Group {
            existing.forEach { hold ->
                Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    D5Row(
                        title = hold.productName,
                        subtitle = holdStatusLine(hold),
                        value = formatDay(hold.releaseDate).ifBlank { null },
                        divider = true
                    )
                    if (hold.status != HoldStatus.RELEASED) {
                        TextButton(onClick = { extending = hold }) {
                            Text(stringResource(R.string.hold_extend))
                        }
                    } else {
                        Text(
                            stringResource(R.string.hold_status_released),
                            style = t.Detail,
                            color = c.d5sub
                        )
                    }
                }
            }
        }
    }

    extending?.let { hold ->
        val canChange = hold.status != HoldStatus.RELEASED && hold.releaseDate != null
        AlertDialog(
            onDismissRequest = { extending = null },
            title = { Text(stringResource(R.string.hold_extend_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.hold_extend_hint), style = t.Body, color = c.d5ink)
                    Text(
                        text = formatDay(hold.releaseDate).ifBlank { stringResource(R.string.hold_unknown_date) },
                        style = t.RowName,
                        color = c.d5ink
                    )
                    when {
                        hold.status == HoldStatus.RELEASED ->
                            Text(stringResource(R.string.hold_extend_released), style = t.Detail, color = c.d5sub)
                        hold.releaseDate == null ->
                            Text(stringResource(R.string.hold_extend_unknown), style = t.Detail, color = c.d5sub)
                        else -> TextButton(onClick = { pickingDate = true }) {
                            Text(stringResource(R.string.hold_pick_new_date))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { extending = null }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
        if (pickingDate && canChange) {
            FarmDatePickerDialog(
                initialMillis = hold.releaseDate?.let {
                    runCatching { LocalDate.parse(it) }.getOrNull()
                        ?.atStartOfDay(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
                },
                onDismiss = { pickingDate = false },
                onPick = { millis ->
                    pickingDate = false
                    extending = null
                    val iso = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                    onExtend(hold.id, iso)
                },
                utcDate = false
            )
        }
    }
}

/**
 * G22: the warning shown before a sale, harvest or slaughter while an unreleased hold
 * exists. It needs no signal and no Hub: the holds are on the phone.
 */
@Composable
fun HoldWarningDialog(
    gate: HoldGate?,
    workLabel: String,
    onCancel: () -> Unit,
    onRecordAnyway: () -> Unit
) {
    if (gate == null) return
    val products = gate.products.joinToString(", ")
    val body = if (gate.kind == HoldGateKind.UNKNOWN_DATE) {
        stringResource(R.string.hold_blocking_body_unknown, products)
    } else {
        stringResource(R.string.hold_blocking_body, products, formatDay(gate.releaseDate))
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.hold_blocking_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(body)
                Text(stringResource(R.string.hold_blocking_question, workLabel))
            }
        },
        confirmButton = {
            TextButton(onClick = onRecordAnyway) {
                Text(stringResource(R.string.hold_record_anyway))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
