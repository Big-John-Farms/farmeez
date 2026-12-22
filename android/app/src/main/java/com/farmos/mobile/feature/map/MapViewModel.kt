package com.farmos.mobile.feature.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.prefs.UserPrefs
import com.farmos.mobile.data.prefs.UserPrefsRepository
import com.farmos.mobile.data.repository.FieldRepository
import com.farmos.mobile.utils.GeoJsonCodec
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

// docs/02 §17 — map: every field with saved GPS coordinates becomes a pin (tap → field detail);
// an optional drawn boundary (polygonJson) is decoded to a lat/lng ring for canvas rendering.
// Pre-projected FieldPin keeps the canvas free of nullable lat/lng handling.
@HiltViewModel
class MapViewModel @Inject constructor(
    fieldRepository: FieldRepository,
    prefsRepository: UserPrefsRepository
) : ViewModel() {
    val prefs: StateFlow<UserPrefs> = prefsRepository.prefs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPrefs())

    val uiState: StateFlow<MapUiState> = fieldRepository.getAll()
        .map { fields ->
            MapUiState(
                fields.mapNotNull { withDetails ->
                    val asset = withDetails.asset
                    val lat = asset.latitude
                    val lng = asset.longitude
                    if (lat != null && lng != null) {
                        FieldPin(
                            assetId = asset.id,
                            name = asset.name,
                            latitude = lat,
                            longitude = lng,
                            polygon = withDetails.details?.polygonJson
                                ?.let { raw ->
                                    GeoJsonCodec.decodePolygonRing(raw).mapNotNull { pt ->
                                        if (pt.size >= 2) Pair(pt[1], pt[0]) else null
                                    }
                                }
                                .orEmpty()
                        )
                    } else null
                }
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MapUiState(emptyList()))
}

data class FieldPin(
    val assetId: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val polygon: List<Pair<Double, Double>> = emptyList()
)

data class MapUiState(val locatedFields: List<FieldPin>)
