package app.farmeez.go.feature.workers

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import app.farmeez.go.R
import app.farmeez.go.ui.theme.FarmGreenPrimary
import app.farmeez.go.ui.theme.TextSecondary
import java.io.File

// docs/02 §11 — Add/Edit Worker: Name → Phone → Role → Photo → Personal data → Pay → Active → Save.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddWorkerScreen(
    viewModel: AddWorkerViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    val saved by viewModel.saved.collectAsState()
    LaunchedEffect(saved) { if (saved) onSaved() }

    val name by viewModel.name.collectAsState()
    val phone by viewModel.phone.collectAsState()
    val role by viewModel.role.collectAsState()
    val photo by viewModel.photo.collectAsState()
    val personalData by viewModel.personalData.collectAsState()
    val payType by viewModel.payType.collectAsState()
    val payRate by viewModel.payRate.collectAsState()
    val active by viewModel.active.collectAsState()

    var payTypeExpanded by remember { mutableStateOf(false) }
    val payOptions = remember {
        listOf(
            "DAILY" to R.string.worker_pay_type_daily,
            "HOURLY" to R.string.worker_pay_type_hourly,
            "PER_PIECE" to R.string.worker_pay_type_per_piece,
            "MONTHLY" to R.string.worker_pay_type_monthly
        )
    }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? -> uri?.let(viewModel::importPhoto) }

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
                text = stringResource(R.string.worker_add),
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .clip(CircleShape)
                        .border(1.dp, TextSecondary.copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (photo.isNotBlank() && File(photo).exists()) {
                        AsyncImage(
                            model = File(photo),
                            contentDescription = stringResource(R.string.worker_photo),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(CircleShape)
                        )
                    } else {
                        Icon(
                            Icons.Rounded.PhotoCamera,
                            contentDescription = stringResource(R.string.worker_photo),
                            tint = TextSecondary
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { photoPicker.launch("image/*") }) {
                        Text(stringResource(R.string.worker_photo_pick))
                    }
                    if (photo.isNotBlank()) {
                        TextButton(onClick = viewModel::removePhoto) {
                            Text(stringResource(R.string.worker_photo_remove), color = FarmGreenPrimary)
                        }
                    }
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = viewModel::setName,
                label = { Text(stringResource(R.string.worker_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = phone,
                onValueChange = viewModel::setPhone,
                label = { Text(stringResource(R.string.worker_phone)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = role,
                onValueChange = viewModel::setRole,
                label = { Text(stringResource(R.string.worker_role)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = stringResource(R.string.worker_personal_data),
                style = MaterialTheme.typography.titleSmall
            )
            OutlinedTextField(
                value = personalData,
                onValueChange = viewModel::setPersonalData,
                label = { Text(stringResource(R.string.worker_personal_data_hint)) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = stringResource(R.string.worker_pay),
                style = MaterialTheme.typography.titleSmall
            )
            ExposedDropdownMenuBox(
                expanded = payTypeExpanded,
                onExpandedChange = { payTypeExpanded = it }
            ) {
                OutlinedTextField(
                    value = payOptions.firstOrNull { it.first == payType }?.second
                        ?.let { stringResource(it) }
                        ?: stringResource(R.string.worker_pay_type_none),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.worker_pay_type)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = payTypeExpanded) },
                    modifier = Modifier
                        .menuAnchor()
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = payTypeExpanded,
                    onDismissRequest = { payTypeExpanded = false }
                ) {
                    payOptions.forEach { (code, labelRes) ->
                        DropdownMenuItem(
                            text = { Text(stringResource(labelRes)) },
                            onClick = {
                                viewModel.setPayType(code)
                                payTypeExpanded = false
                            }
                        )
                    }
                }
            }
            OutlinedTextField(
                value = payRate,
                onValueChange = viewModel::setPayRate,
                label = { Text(stringResource(R.string.worker_pay_rate)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.worker_active),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = active,
                    onCheckedChange = viewModel::setActive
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
                Icon(Icons.Rounded.PersonAdd, contentDescription = null)
                Text(stringResource(R.string.action_save), modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
