package com.farmos.mobile.feature.plants

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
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
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.species.SpeciesCareCatalog
import com.farmos.mobile.ui.components.AssetTypeEmoji
import com.farmos.mobile.ui.components.SpeciesCareCard
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import com.farmos.mobile.utils.AppDateFormats
import com.farmos.mobile.ui.design5.FarmDatePickerDialog

// docs/02 §4 — Add Plant form (Field → Species → Variety → Plant Date → Save). QR auto-generated.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddPlantScreen(
    viewModel: AddPlantViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    val saved by viewModel.saved.collectAsState()
    LaunchedEffect(saved) { if (saved) onSaved() }

    val name by viewModel.name.collectAsState()
    val species by viewModel.species.collectAsState()
    val variety by viewModel.variety.collectAsState()
    val fieldId by viewModel.fieldId.collectAsState()
    val plantDate by viewModel.plantDate.collectAsState()
    val expectedHarvestDate by viewModel.expectedHarvestDate.collectAsState()
    val care by viewModel.care.collectAsState()
    val fields by viewModel.fields.collectAsState()

    var showDatePicker by remember { mutableStateOf(false) }
    var showHarvestPicker by remember { mutableStateOf(false) }
    val speciesSuggestions = remember(species) { SpeciesCareCatalog.pickerSuggestions(species, com.farmos.mobile.data.local.entity.AssetType.PLANT) }

    Column(Modifier.fillMaxSize()) {
        com.farmos.mobile.ui.design5.D5ScreenHeader(
            title = stringResource(R.string.plant_add),
            backLabel = stringResource(R.string.d5_farm),
            onBack = onBack
        )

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
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                label = { Text(stringResource(R.string.field_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            // build61 — species autocomplete against the offline care catalog.
            SpeciesField(
                value = species,
                onValueChange = viewModel::setSpecies,
                suggestions = speciesSuggestions,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences
                )
            )
            OutlinedTextField(
                value = variety,
                onValueChange = viewModel::setVariety,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                label = { Text(stringResource(R.string.field_variety)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            FieldDropdown(fields, fieldId, viewModel::setFieldId)

            OutlinedTextField(
                value = plantDate?.let { dateFormatter.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) } ?: "",
                onValueChange = {},
                label = { Text(stringResource(R.string.field_plant_date)) },
                readOnly = true,
                trailingIcon = {
                    IconButton(onClick = { showDatePicker = true }) {
                        Icon(Icons.Rounded.CalendarMonth, contentDescription = stringResource(R.string.field_plant_date))
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            // build61 — expected harvest auto-set from the species (editable).
            OutlinedTextField(
                value = expectedHarvestDate?.let { dateFormatter.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) } ?: "",
                onValueChange = {},
                label = { Text(stringResource(R.string.field_expected_harvest)) },
                readOnly = true,
                trailingIcon = {
                    IconButton(onClick = { showHarvestPicker = true }) {
                        Icon(Icons.Rounded.CalendarMonth, contentDescription = stringResource(R.string.field_expected_harvest))
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            care?.let { matched ->
                SpeciesCareCard(care = matched)
                Text(
                    text = stringResource(R.string.species_care_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(8.dp))

            Button(
                onClick = viewModel::save,
                enabled = viewModel.canSave(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
            ) {
                AssetTypeEmoji(AssetType.PLANT, size = 18.dp)
                Text(stringResource(R.string.action_save), modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showDatePicker) {
        FarmDatePickerDialog(
            initialMillis = plantDate,
            onDismiss = { showDatePicker = false },
            onPick = { viewModel.setPlantDate(it); showDatePicker = false },
            utcDate = true
        )
    }

    if (showHarvestPicker) {
        FarmDatePickerDialog(
            initialMillis = expectedHarvestDate,
            onDismiss = { showHarvestPicker = false },
            onPick = { viewModel.setExpectedHarvestDate(it); showHarvestPicker = false },
            utcDate = true
        )
    }
}

// build61 — species text field with catalog suggestions (EN/TH), shared plant/animal.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeciesField(
    value: String,
    onValueChange: (String) -> Unit,
    suggestions: List<com.farmos.mobile.data.species.SpeciesCare>,
    keyboardOptions: androidx.compose.foundation.text.KeyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded && suggestions.isNotEmpty(),
        onExpandedChange = { expanded = it }
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = { onValueChange(it); expanded = true },
            label = { Text(stringResource(R.string.field_species)) },
            singleLine = true,
            keyboardOptions = keyboardOptions,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor()
        )
        ExposedDropdownMenu(
            expanded = expanded && suggestions.isNotEmpty(),
            onDismissRequest = { expanded = false }
        ) {
            suggestions.forEach { entry ->
                DropdownMenuItem(
                    text = {
                        Text(
                            "${entry.speciesEn} · ${entry.speciesTh}",
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    },
                    onClick = {
                        onValueChange(entry.speciesTh)
                        expanded = false
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FieldDropdown(
    fields: List<com.farmos.mobile.data.local.relation.AssetWithFieldDetails>,
    selectedId: String?,
    onSelect: (String?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedName = fields.firstOrNull { it.asset.id == selectedId }?.asset?.name
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selectedName ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.field_field)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (fields.isEmpty()) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.field_field_none), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = { expanded = false }
                )
            }
            fields.forEach { field ->
                DropdownMenuItem(
                    text = { Text(field.asset.name) },
                    onClick = {
                        onSelect(field.asset.id)
                        expanded = false
                    }
                )
            }
        }
    }
}

private val dateFormatter: DateTimeFormatter = AppDateFormats.of("d MMM yyyy")

// DatePicker works in UTC-midnight millis; default the picker to today for blank dates.
private fun startOfTodayUtcMillis(): Long =
    Instant.now().atZone(ZoneId.systemDefault()).toLocalDate()
        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
