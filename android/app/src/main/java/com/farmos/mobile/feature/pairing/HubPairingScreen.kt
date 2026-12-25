package com.farmos.mobile.feature.pairing

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.farmeez.model.PairLoginField
import com.farmos.mobile.R
import com.farmos.mobile.data.sync.PairingError
import com.farmos.mobile.ui.theme.TextSecondary

@Composable
fun HubPairingScreen(
    viewModel: HubPairingViewModel,
    onBack: () -> Unit,
    onDone: () -> Unit,
    pairLoginFields: List<PairLoginField> = emptyList()
) {
    val state by viewModel.uiState.collectAsState()
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = if (state is HubPairingUiState.Success) onDone else onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            Image(
                painter = painterResource(R.drawable.farmeez_wordmark),
                contentDescription = stringResource(R.string.hub_pairing_title),
                modifier = Modifier.height(28.dp)  // R5 fixed presentational size
            )
        }
        when (val s = state) {
            is HubPairingUiState.Scan -> ScanStep(
                state = s,
                onManual = viewModel::goManual,
                onQrCode = viewModel::onQrCode,
                onRetry = viewModel::resetScan
            )
            is HubPairingUiState.Manual -> ManualStep(
                state = s,
                onAddress = viewModel::updateManualAddress,
                onCode = viewModel::updateManualCode,
                onContinue = viewModel::submitManual
            )
            is HubPairingUiState.ConfirmFingerprint -> ConfirmStep(
                state = s,
                onConfirm = viewModel::confirmManual,
                onCancel = viewModel::cancelConfirm
            )
            is HubPairingUiState.SignIn -> SignInStep(
                state = s,
                fields = pairLoginFields,
                onUsername = viewModel::updateUsername,
                onPassword = viewModel::updatePassword,
                onSubmit = viewModel::submitSignIn
            )
            is HubPairingUiState.Success -> SuccessStep(state = s, onDone = onDone)
            is HubPairingUiState.ConfirmHubSwitch -> HubSwitchStep(
                state = s,
                onBack = viewModel::goBackFromSwitch,
                onSwitch = viewModel::confirmHubSwitch
            )
        }
    }
}

@Composable
private fun ScanStep(
    state: HubPairingUiState.Scan,
    onManual: () -> Unit,
    onQrCode: (String) -> Unit,
    onRetry: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            key(state.epoch) {
                PairQrScanner(onCode = onQrCode, modifier = Modifier.fillMaxSize())
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (state.loading) {
                CircularProgressIndicator(Modifier.size(24.dp))
                Text(
                    text = stringResource(R.string.hub_pair_scanning),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
            state.error?.let { error ->
                ErrorText(error)
                OutlinedButton(onClick = onRetry) {
                    Text(stringResource(R.string.hub_pair_try_again))
                }
            }
            OutlinedButton(onClick = onManual, enabled = !state.loading) {
                Text(stringResource(R.string.hub_pair_manual))
            }
        }
    }
}

@Composable
private fun ManualStep(
    state: HubPairingUiState.Manual,
    onAddress: (String) -> Unit,
    onCode: (String) -> Unit,
    onContinue: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.hub_pair_manual_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        OutlinedTextField(
            value = state.hubUrl,
            onValueChange = onAddress,
            label = { Text(stringResource(R.string.hub_pair_hub_address)) },
            singleLine = true,
            enabled = !state.loading,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = state.code,
            onValueChange = onCode,
            label = { Text(stringResource(R.string.hub_pair_code)) },
            singleLine = true,
            enabled = !state.loading,
            modifier = Modifier.fillMaxWidth()
        )
        state.error?.let { ErrorText(it) }
        if (state.loading) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.hub_pair_scanning), color = TextSecondary)
            }
        }
        Button(onClick = onContinue, enabled = !state.loading, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.hub_pair_continue))
        }
    }
}

@Composable
private fun ConfirmStep(
    state: HubPairingUiState.ConfirmFingerprint,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.hub_pair_confirm_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = stringResource(R.string.hub_pair_confirm_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
        Text(
            text = state.fingerprint,
            style = MaterialTheme.typography.headlineSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            textAlign = TextAlign.Center
        )
        state.error?.let { ErrorText(it) }
        if (state.loading) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.hub_pair_scanning), color = TextSecondary)
            }
        }
        Button(onClick = onConfirm, enabled = !state.loading, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.hub_pair_confirm_button))
        }
        TextButton(onClick = onCancel, enabled = !state.loading, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.hub_pair_cancel))
        }
    }
}

@Composable
private fun SignInStep(
    state: HubPairingUiState.SignIn,
    fields: List<PairLoginField>,
    onUsername: (String) -> Unit,
    onPassword: (String) -> Unit,
    onSubmit: (Map<String, String>) -> Unit
) {
    // SRP A3.3: contributed sign-in fields survive turning the device.
    var extra by rememberSaveable(
        state.hubUrl,
        stateSaver = listSaver<Map<String, String>, String>(
            save = { map -> map.entries.flatMap { listOf(it.key, it.value) } },
            restore = { flat ->
                flat.chunked(2).filter { it.size == 2 }.associate { it[0] to it[1] }
            }
        )
    ) { mutableStateOf(mapOf<String, String>()) }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.hub_pair_signin_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = stringResource(R.string.hub_pair_success_hub, state.hubName),
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
        OutlinedTextField(
            value = state.username,
            onValueChange = onUsername,
            label = { Text(stringResource(R.string.hub_pair_username)) },
            singleLine = true,
            enabled = !state.loading,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = state.password,
            onValueChange = onPassword,
            label = { Text(stringResource(R.string.hub_pair_password)) },
            supportingText = { Text(stringResource(R.string.hub_pair_password_hint)) },
            singleLine = true,
            enabled = !state.loading,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
        fields.forEach { field ->
            field.Content(extra[field.key].orEmpty()) { value ->
                extra = extra + (field.key to value)
            }
        }
        state.error?.let { ErrorText(it) }
        if (state.loading) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.hub_pair_saving), color = TextSecondary)
            }
        }
        Button(
            onClick = { onSubmit(extra) },
            enabled = !state.loading,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.hub_pair_signin_button))
        }
    }
}

@Composable
private fun SuccessStep(state: HubPairingUiState.Success, onDone: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.hub_pair_success_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.hub_pair_success_hub, state.hubName),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(R.string.hub_pair_success_user, state.displayName ?: state.username),
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.hub_pair_done))
        }
    }
}

@Composable
private fun ErrorText(error: PairingError) {
    Text(
        text = stringResource(
            when (error) {
                PairingError.INVALID_QR -> R.string.hub_pair_invalid_qr
                PairingError.INVALID_ADDRESS -> R.string.hub_pair_invalid_address
                PairingError.CODE_REQUIRED -> R.string.hub_pair_code_required
                PairingError.MISMATCH -> R.string.hub_pair_mismatch
                PairingError.UNREACHABLE -> R.string.hub_pair_unreachable
                PairingError.UNAUTHORIZED -> R.string.hub_pair_signin_failed
                PairingError.FORBIDDEN -> R.string.hub_pair_forbidden
                PairingError.RATE_LIMITED -> R.string.hub_pair_rate_limited
                PairingError.DEMO_ACTIVE -> R.string.hub_pair_demo_active
                PairingError.GENERIC -> R.string.hub_pair_failed
            }
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error
    )
}

/** Pairing to another Hub would drop unsent records: say how many and ask. */
@Composable
private fun HubSwitchStep(
    state: HubPairingUiState.ConfirmHubSwitch,
    onBack: () -> Unit,
    onSwitch: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.hub_pair_switch_title),
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            text = stringResource(R.string.hub_pair_switch_unsent, state.count),
            style = MaterialTheme.typography.bodyMedium
        )
        if (state.loading) {
            CircularProgressIndicator(Modifier.size(24.dp))
        }
        state.error?.let { ErrorText(it) }
        // Go back is the default: it comes first and is the filled button.
        Button(onClick = onBack, enabled = !state.loading, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.hub_pair_switch_back))
        }
        OutlinedButton(onClick = onSwitch, enabled = !state.loading, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.hub_pair_switch_anyway, state.hubName))
        }
    }
}
