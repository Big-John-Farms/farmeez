package com.farmos.mobile.feature.scan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.repository.AssetRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber

// docs/02 §3 — Scan → ML Kit reads qrCodeId → AssetDao.getByQrCode() → open AssetDetail.
@HiltViewModel
class QrScannerViewModel @Inject constructor(
    private val assetRepository: AssetRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow<QrScanUiState>(QrScanUiState.Scanning)
    val uiState: StateFlow<QrScanUiState> = _uiState.asStateFlow()

    fun onCodeDetected(code: String) {
        val current = _uiState.value
        if (current is QrScanUiState.Found || current is QrScanUiState.NotFound) return
        viewModelScope.launch {
            _uiState.value = try {
                val asset = assetRepository.getByQrCode(code)
                if (asset != null) QrScanUiState.Found(asset) else QrScanUiState.NotFound
            } catch (e: Exception) {
                Timber.e(e, "QR lookup failed for %s", code)
                QrScanUiState.NotFound
            }
        }
    }

    /** Return to live scanning after a not-found result (paired with analyzer.reset()). */
    fun reArm() { _uiState.value = QrScanUiState.Scanning }
}

sealed interface QrScanUiState {
    data object Scanning : QrScanUiState
    data object NotFound : QrScanUiState
    data class Found(val asset: AssetEntity) : QrScanUiState
}
