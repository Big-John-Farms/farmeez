package app.farmeez.go.feature.animals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import app.farmeez.go.R
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.data.species.SpeciesCareCatalog
import app.farmeez.go.ui.components.AssetTypeEmoji
import app.farmeez.go.ui.components.SpeciesCareCard
import app.farmeez.go.data.local.relation.AssetWithFieldDetails
import app.farmeez.go.ui.theme.FarmGreenPrimary
import app.farmeez.go.ui.theme.TextSecondary
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import app.farmeez.go.utils.AppDateFormats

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
    val speciesSuggestions = remember(species) { SpeciesCareCatalog.suggestions(species) }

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
                text = stringResource(R.string.animal_add),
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
                suggestions = speciesSuggestions
            )
            OutlinedTextField(
                value = breed,
                onValueChange = viewModel::setBreed,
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
                    color = TextSecondary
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
                AssetTypeEmoji(AssetType.ANIMAL, fontSize = 18.sp)
                Text(stringResource(R.string.action_save), modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showBirthPicker) {
        val birthPickerState = rememberDatePickerState(initialSelectedDateMillis = birthDate ?: startOfTodayUtcMillis())
        DatePickerDialog(
            onDismissRequest = { showBirthPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.setBirthDate(birthPickerState.selectedDateMillis)
                    showBirthPicker = false
                }) { Text(stringResource(R.string.date_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showBirthPicker = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        ) {
            DatePicker(state = birthPickerState)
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

    if (showButcherPicker) {
        val butcherPickerState = rememberDatePickerState(
            initialSelectedDateMillis = expectedButcherDate ?: startOfTodayUtcMillis()
        )
        DatePickerDialog(
            onDismissRequest = { showButcherPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.setExpectedButcherDate(butcherPickerState.selectedDateMillis)
                    showButcherPicker = false
                }) { Text(stringResource(R.string.date_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showButcherPicker = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        ) {
            DatePicker(state = butcherPickerState)
        }
    }
}

// build61 — species text field with catalog suggestions (EN/TH), shared with Add Plant.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeciesField(
    value: String,
    onValueChange: (String) -> Unit,
    suggestions: List<app.farmeez.go.data.species.SpeciesCare>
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
                    text = { Text(stringResource(R.string.field_field_none), color = TextSecondary) },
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
