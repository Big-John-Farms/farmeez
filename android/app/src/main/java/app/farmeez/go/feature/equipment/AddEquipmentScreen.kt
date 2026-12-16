package app.farmeez.go.feature.equipment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import app.farmeez.go.R
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.ui.components.AssetTypeEmoji
import app.farmeez.go.ui.theme.FarmGreenPrimary
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import app.farmeez.go.utils.AppDateFormats

// docs/02 §7 — Add Equipment form (Type → Brand → Model → Serial → Purchase Date →
// Service Interval → Save).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEquipmentScreen(
    viewModel: AddEquipmentViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    val saved by viewModel.saved.collectAsState()
    LaunchedEffect(saved) { if (saved) onSaved() }

    val name by viewModel.name.collectAsState()
    val equipmentType by viewModel.equipmentType.collectAsState()
    val brand by viewModel.brand.collectAsState()
    val model by viewModel.model.collectAsState()
    val serial by viewModel.serial.collectAsState()
    val purchaseDate by viewModel.purchaseDate.collectAsState()
    val serviceIntervalDays by viewModel.serviceIntervalDays.collectAsState()
    val serviceIntervalHours by viewModel.serviceIntervalHours.collectAsState()

    var showPurchasePicker by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
            }
            Text(
                text = stringResource(R.string.equipment_add),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = viewModel::setName,
                label = { Text(stringResource(R.string.field_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = equipmentType,
                onValueChange = viewModel::setEquipmentType,
                label = { Text(stringResource(R.string.field_equipment_type)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = brand,
                onValueChange = viewModel::setBrand,
                label = { Text(stringResource(R.string.field_brand)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = model,
                onValueChange = viewModel::setModel,
                label = { Text(stringResource(R.string.field_model)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = serial,
                onValueChange = viewModel::setSerial,
                label = { Text(stringResource(R.string.field_serial)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            DateField(
                value = purchaseDate,
                label = stringResource(R.string.field_purchase_date),
                onPick = { showPurchasePicker = true }
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = serviceIntervalDays,
                    onValueChange = viewModel::setServiceIntervalDays,
                    label = { Text(stringResource(R.string.field_service_interval_days)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = serviceIntervalHours,
                    onValueChange = viewModel::setServiceIntervalHours,
                    label = { Text(stringResource(R.string.field_service_interval_hours)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(8.dp))

            Button(
                onClick = viewModel::save,
                enabled = viewModel.canSave(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                AssetTypeEmoji(AssetType.EQUIPMENT, fontSize = 18.sp)
                Text(stringResource(R.string.action_save), modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showPurchasePicker) {
        val purchasePickerState = rememberDatePickerState(initialSelectedDateMillis = purchaseDate ?: startOfTodayUtcMillis())
        DatePickerDialog(
            onDismissRequest = { showPurchasePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.setPurchaseDate(purchasePickerState.selectedDateMillis)
                    showPurchasePicker = false
                }) { Text(stringResource(R.string.date_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showPurchasePicker = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        ) {
            DatePicker(state = purchasePickerState)
        }
    }
}

@Composable
private fun DateField(value: Long?, label: String, onPick: () -> Unit) {
    OutlinedTextField(
        value = value?.let { dateFormatter.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) } ?: "",
        onValueChange = {},
        label = { Text(label) },
        readOnly = true,
        trailingIcon = {
            IconButton(onClick = onPick) {
                Icon(Icons.Rounded.CalendarMonth, contentDescription = label)
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
}

private val dateFormatter: DateTimeFormatter = AppDateFormats.of("d MMM yyyy")

// DatePicker works in UTC-midnight millis; default the picker to today for blank dates.
private fun startOfTodayUtcMillis(): Long =
    Instant.now().atZone(ZoneId.systemDefault()).toLocalDate()
        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()