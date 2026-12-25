package com.farmos.mobile.feature.pairing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.sync.HubStatus
import com.farmos.mobile.data.sync.ManualFingerprint
import com.farmos.mobile.data.sync.PairingError
import com.farmos.mobile.data.sync.PairingFailure
import com.farmos.mobile.data.sync.PairingRepository
import com.farmos.mobile.data.sync.PairingResult
import com.farmos.mobile.data.sync.PreparedPairing
import com.farmos.mobile.utils.personDisplayName
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class HubPairingViewModel @Inject constructor(
    private val repository: PairingRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow<HubPairingUiState>(HubPairingUiState.Scan())
    val uiState: StateFlow<HubPairingUiState> = _uiState.asStateFlow()

    val hubStatus: StateFlow<HubStatus> = repository.observeStatus()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HubStatus())

    private var manualFingerprint: ManualFingerprint? = null
    private var prepared: PreparedPairing? = null
    // Held while the user decides whether to leave unsent records behind.
    private var pendingPair: (suspend () -> PairingResult)? = null
    private var pendingBack: HubPairingUiState? = null

    /** True when pairing must wait: unsent records would be dropped by a Hub switch. */
    private suspend fun askBeforeSwitch(prep: PreparedPairing, back: HubPairingUiState): Boolean {
        val unsent = repository.unsentCountForSwitch(prep.hubId)
        if (unsent <= 0) return false
        pendingBack = back
        _uiState.value = HubPairingUiState.ConfirmHubSwitch(hubName = prep.hubName, count = unsent)
        return true
    }

    /** "Go back" is the default: nothing is switched, the code stays valid on screen. */
    fun goBackFromSwitch() {
        val back = pendingBack ?: HubPairingUiState.Scan()
        pendingPair = null
        pendingBack = null
        _uiState.value = back
    }

    fun confirmHubSwitch() {
        val current = _uiState.value as? HubPairingUiState.ConfirmHubSwitch ?: return
        if (current.loading) return
        val work = pendingPair ?: return
        _uiState.value = current.copy(loading = true, error = null)
        viewModelScope.launch {
            try {
                _uiState.value = successState(work())
            } catch (e: Exception) {
                val back = pendingBack ?: HubPairingUiState.Scan()
                _uiState.value = when (back) {
                    is HubPairingUiState.SignIn -> back.copy(loading = false, error = failReason(e))
                    is HubPairingUiState.Scan -> back.copy(loading = false, error = failReason(e))
                    else -> HubPairingUiState.Scan(error = failReason(e))
                }
            } finally {
                pendingPair = null
                pendingBack = null
            }
        }
    }

    private fun failReason(e: Throwable): PairingError =
        (e as? PairingFailure)?.reason ?: PairingError.GENERIC

    private fun successState(result: PairingResult): HubPairingUiState.Success {
        val name = result.displayName?.takeIf { it.isNotBlank() } ?: result.username
        return HubPairingUiState.Success(
            hubName = result.hubName,
            username = result.username,
            role = result.role,
            displayName = personDisplayName(name)
        )
    }

    fun onQrCode(uri: String) {
        val current = _uiState.value as? HubPairingUiState.Scan ?: return
        if (current.loading) return
        _uiState.value = current.copy(loading = true, error = null)
        viewModelScope.launch {
            try {
                val result = repository.prepareFromQr(uri)
                prepared = result
                manualFingerprint = null
                if (result.singleScan) {
                    // Code was created for a specific Hub user: pair straight away,
                    // no username/password step.
                    if (askBeforeSwitch(result, HubPairingUiState.Scan(epoch = current.epoch + 1))) {
                        pendingPair = { repository.pair(result, username = "", password = null) }
                        return@launch
                    }
                    val paired = repository.pair(result, username = "", password = null)
                    _uiState.value = successState(paired)
                } else {
                    _uiState.value = HubPairingUiState.SignIn(
                        hubName = result.hubName,
                        hubUrl = result.hubUrl
                    )
                }
            } catch (e: Exception) {
                val scan = _uiState.value as? HubPairingUiState.Scan ?: current
                _uiState.value = scan.copy(loading = false, error = failReason(e))
            }
        }
    }

    fun resetScan() {
        val current = _uiState.value as? HubPairingUiState.Scan ?: return
        _uiState.value = HubPairingUiState.Scan(epoch = current.epoch + 1)
    }

    fun goManual() {
        _uiState.value = HubPairingUiState.Manual()
    }

    fun updateManualAddress(value: String) {
        val current = _uiState.value as? HubPairingUiState.Manual ?: return
        _uiState.value = current.copy(hubUrl = value, error = null)
    }

    fun updateManualCode(value: String) {
        val current = _uiState.value as? HubPairingUiState.Manual ?: return
        _uiState.value = current.copy(code = value, error = null)
    }

    fun submitManual() {
        val current = _uiState.value as? HubPairingUiState.Manual ?: return
        if (current.loading) return
        if (current.code.isBlank()) {
            _uiState.value = current.copy(error = PairingError.CODE_REQUIRED)
            return
        }
        _uiState.value = current.copy(loading = true, error = null)
        viewModelScope.launch {
            try {
                val fp = repository.prepareManual(current.hubUrl)
                manualFingerprint = fp
                prepared = null
                _uiState.value = HubPairingUiState.ConfirmFingerprint(
                    hubUrl = fp.hubUrl,
                    code = current.code.trim(),
                    fingerprint = fp.fingerprint
                )
            } catch (e: Exception) {
                val state = _uiState.value as? HubPairingUiState.Manual ?: current
                _uiState.value = state.copy(loading = false, error = failReason(e))
            }
        }
    }

    fun cancelConfirm() {
        val current = _uiState.value as? HubPairingUiState.ConfirmFingerprint ?: return
        _uiState.value = HubPairingUiState.Manual(hubUrl = current.hubUrl, code = current.code)
    }

    fun confirmManual() {
        val current = _uiState.value as? HubPairingUiState.ConfirmFingerprint ?: return
        if (current.loading) return
        val fp = manualFingerprint ?: run {
            _uiState.value = HubPairingUiState.Manual(hubUrl = current.hubUrl, code = current.code)
            return
        }
        _uiState.value = current.copy(loading = true, error = null)
        viewModelScope.launch {
            try {
                val result = repository.confirmManual(fp, current.code)
                prepared = result
                _uiState.value = HubPairingUiState.SignIn(
                    hubName = result.hubName,
                    hubUrl = result.hubUrl
                )
            } catch (e: Exception) {
                val state = _uiState.value as? HubPairingUiState.ConfirmFingerprint ?: current
                _uiState.value = state.copy(loading = false, error = failReason(e))
            }
        }
    }

    fun updateUsername(value: String) {
        val current = _uiState.value as? HubPairingUiState.SignIn ?: return
        _uiState.value = current.copy(username = value, error = null)
    }

    fun updatePassword(value: String) {
        val current = _uiState.value as? HubPairingUiState.SignIn ?: return
        _uiState.value = current.copy(password = value, error = null)
    }

    fun submitSignIn(extra: Map<String, String> = emptyMap()) {
        val current = _uiState.value as? HubPairingUiState.SignIn ?: return
        if (current.loading) return
        val prep = prepared ?: return
        _uiState.value = current.copy(loading = true, error = null)
        viewModelScope.launch {
            try {
                if (askBeforeSwitch(prep, current)) {
                    pendingPair = { repository.pair(prep, current.username, current.password, extra) }
                    return@launch
                }
                val result = repository.pair(prep, current.username, current.password, extra)
                _uiState.value = successState(result)
            } catch (e: Exception) {
                val state = _uiState.value as? HubPairingUiState.SignIn ?: current
                _uiState.value = state.copy(loading = false, error = failReason(e))
            }
        }
    }
}

sealed interface HubPairingUiState {
    data class Scan(val loading: Boolean = false, val error: PairingError? = null, val epoch: Int = 0) : HubPairingUiState
    data class Manual(
        val hubUrl: String = "",
        val code: String = "",
        val loading: Boolean = false,
        val error: PairingError? = null
    ) : HubPairingUiState
    data class ConfirmFingerprint(
        val hubUrl: String,
        val code: String,
        val fingerprint: String,
        val loading: Boolean = false,
        val error: PairingError? = null
    ) : HubPairingUiState
    data class SignIn(
        val hubName: String,
        val hubUrl: String,
        val username: String = "",
        val password: String = "",
        val loading: Boolean = false,
        val error: PairingError? = null
    ) : HubPairingUiState
    data class Success(
        val hubName: String,
        val username: String,
        val role: String?,
        val displayName: String? = null
    ) : HubPairingUiState

    /** Pairing would switch Hub and the outbox still holds unsent records. */
    data class ConfirmHubSwitch(
        val hubName: String,
        val count: Int,
        val loading: Boolean = false,
        val error: PairingError? = null
    ) : HubPairingUiState
}
