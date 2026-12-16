package app.farmeez.go.feature.simpleassets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import app.farmeez.go.R
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.ui.theme.FarmSandPrimary
import app.farmeez.go.ui.theme.FarmSandOnPrimary
import app.farmeez.go.ui.theme.TextSecondary

// docs/03 — add form for BUILDING/INFRASTRUCTURE/LOCATION (docs/01 §1 line 99):
// Name → Notes → Save; QR label auto-generated on insert (docs/02 §3).
@Composable
fun AddSimpleAssetScreen(
    type: AssetType,
    viewModel: AddSimpleAssetViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    val name by viewModel.name.collectAsState()
    val notes by viewModel.notes.collectAsState()
    val saved by viewModel.saved.collectAsState()

    LaunchedEffect(saved) {
        if (saved) onSaved()
    }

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
                text = stringResource(addTitleRes(type)),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp)
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = viewModel::setName,
                label = { Text(stringResource(R.string.field_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = notes,
                onValueChange = viewModel::setNotes,
                label = { Text(stringResource(R.string.section_notes)) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = viewModel::save,
                enabled = viewModel.canSave(),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = FarmSandPrimary,
                    contentColor = FarmSandOnPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Text(stringResource(R.string.action_save))
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.simple_asset_qr_hint),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }
}

private fun addTitleRes(type: AssetType): Int = when (type) {
    AssetType.BUILDING -> R.string.building_add
    AssetType.INFRASTRUCTURE -> R.string.infrastructure_add
    AssetType.LOCATION -> R.string.location_add
    else -> R.string.building_add
}