package com.farmos.mobile.feature.animals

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
import androidx.compose.material3.FilterChip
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
import com.farmos.mobile.data.local.relation.AssetWithFieldDetails
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import com.farmos.mobile.utils.AppDateFormats
import com.farmos.mobile.ui.design5.FarmDatePickerDialog

// docs/02 §6 — Add Animal form (Individual/Group → Species → Breed → Field → dates → weight → Save).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddAnimalScreen(
    viewModel: AddAnimalViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    val saved by viewModel.saved.collectAsState()
    LaunchedEffect(saved) { if (saved) onSaved() }

    val name by viewModel.name.collectAsState()
    val isGroup by viewModel.isGroup.collectAsState()
    val groupCount by viewModel.groupCount.collectAsState()
    val species by viewModel.species.collectAsState()
    val breed by viewModel.breed.collectAsState()
    val fieldId by viewModel.fieldId.collectAsState()
    val birthDate by viewModel.birthDate.collectAsState()
    val purchaseDate by viewModel.purchaseDate.collectAsState()
    val weightKg by viewModel.weightKg.collectAsState()
    val expectedButcherDate by viewModel.expectedButcherDate.collectAsState()
    val care by viewModel.care.collectAsState()
    val fields by viewModel.fields.collectAsState()

    var showBirthPicker by remember { mutableStateOf(false) }
    var showPurchasePicker by remember { mutableStateOf(false) }
    var showButcherPicker by remember { mutableStateOf(false) }
    val speciesSuggestions = remember(species) { SpeciesCareCatalog.pickerSuggestions(species, com.farmos.mobile.data.local.entity.AssetType.ANIMAL) }

    Column(Modifier.fillMaxSize()) {
        com.farmos.mobile.ui.design5.D5ScreenHeader(
            title = stringResource(R.string.animal_add),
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

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !isGroup,
                    onClick = { viewModel.setIsGroup(false) },
                    label = { Text(stringResource(R.string.animal_type_individual)) }
                )
                FilterChip(
                    selected = isGroup,
                    onClick = { viewModel.setIsGroup(true) },
                    label = { Text(stringResource(R.string.animal_type_group)) }
                )
            }

            if (isGroup) {
                OutlinedTextField(
                    value = groupCount,
                    onValueChange = viewModel::setGroupCount,
                    label = { Text(stringResource(R.string.field_group_count)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // build61 — species autocomplete against the offline husbandry catalog.
            SpeciesField(
                value = species,
                onValueChange = viewModel::setSpecies,
                suggestions = speciesSuggestions,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences
                )
            )
            OutlinedTextField(
                value = breed,
                onValueChange = viewModel::setBreed,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                label = { Text(stringResource(R.string.field_breed)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            FieldDropdown(fields, fieldId, viewModel::setFieldId)

            DateField(
                value = birthDate,
                label = stringResource(R.string.field_birth_date),
                onPick = { showBirthPicker = true }
            )
            DateField(
                value = purchaseDate,
                label = stringResource(R.string.field_purchase_date),
                onPick = { showPurchasePicker = true }
            )
            // build61 — expected butcher date auto-set from the species grow-out (editable).
            DateField(
                value = expectedButcherDate,
                label = stringResource(R.string.field_expected_butcher),
                onPick = { showButcherPicker = true }
            )

            OutlinedTextField(
                value = weightKg,
                onValueChange = viewModel::setWeightKg,
                label = { Text(stringResource(R.string.field_weight)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
                AssetTypeEmoji(AssetType.ANIMAL, size = 18.dp)
                Text(stringResource(R.string.action_save), modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showBirthPicker) {
        FarmDatePickerDialog(
            initialMillis = birthDate,
            onDismiss = { showBirthPicker = false },
            onPick = { viewModel.setBirthDate(it); showBirthPicker = false },
            utcDate = true
        )
    }

    if (showPurchasePicker) {
        FarmDatePickerDialog(
            initialMillis = purchaseDate,
            onDismiss = { showPurchasePicker = false },
            onPick = { viewModel.setPurchaseDate(it); showPurchasePicker = false },
            utcDate = true
        )
    }

    if (showButcherPicker) {
        FarmDatePickerDialog(
            initialMillis = expectedButcherDate,
            onDismiss = { showButcherPicker = false },
            onPick = { viewModel.setExpectedButcherDate(it); showButcherPicker = false },
            utcDate = true
        )
    }
}

// build61 — species text field with catalog suggestions (EN/TH), shared with Add Plant.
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FieldDropdown(
    fields: List<AssetWithFieldDetails>,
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
