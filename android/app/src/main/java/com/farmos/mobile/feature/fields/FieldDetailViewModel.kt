package com.farmos.mobile.feature.fields

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.lifecycle.SavedStateHandle
import androidx.room.withTransaction
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.gps.FarmLocationManager
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.dao.PhotoDao
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.FieldDetailsEntity
import com.farmos.mobile.data.local.entity.PhotoEntity
import com.farmos.mobile.data.local.relation.ActivityWithDetails
import com.farmos.mobile.data.local.relation.AssetWithFieldDetails
import com.farmos.mobile.data.media.CapturedPhotoRef
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.repository.FieldRepository
import com.farmos.mobile.data.sync.SyncRecorder
import com.farmos.mobile.utils.GeoJsonCodec
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

// Field detail — field (with area details) + activity timeline + asset photos (docs/02 §2).
// Also hosts the location editor (owner feedback 2026-08-07): capture/update GPS + boundary
// for an EXISTING field via FarmLocationManager + the shared BoundaryCanvas; saves through
// FieldRepository.update (asset lat/lng/accuracy + field_details polygonJson).
@HiltViewModel
class FieldDetailViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fieldRepository: FieldRepository,
    activityRepository: ActivityRepository,
    private val photoDao: PhotoDao,
    private val database: FarmDatabase,
    private val syncRecorder: SyncRecorder,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val assetId: String = checkNotNull(savedStateHandle["assetId"])

    private val _uiState = MutableStateFlow<FieldDetailUiState>(FieldDetailUiState.Loading)
    val uiState: StateFlow<FieldDetailUiState> = _uiState.asStateFlow()

    private val _locationEditorOpen = MutableStateFlow(false)
    val locationEditorOpen: StateFlow<Boolean> = _locationEditorOpen.asStateFlow()

    private val _editLatitude = MutableStateFlow<Double?>(null)
    val editLatitude: StateFlow<Double?> = _editLatitude.asStateFlow()
    private val _editLongitude = MutableStateFlow<Double?>(null)
    val editLongitude: StateFlow<Double?> = _editLongitude.asStateFlow()
    private val _editGpsAccuracy = MutableStateFlow<Float?>(null)
    val editGpsAccuracy: StateFlow<Float?> = _editGpsAccuracy.asStateFlow()
    private val _editPolygonPoints = MutableStateFlow<List<Pair<Float, Float>>>(emptyList())
    val editPolygonPoints: StateFlow<List<Pair<Float, Float>>> = _editPolygonPoints.asStateFlow()
    private val _locationBusy = MutableStateFlow(false)
    val locationBusy: StateFlow<Boolean> = _locationBusy.asStateFlow()
    private val _locationUnavailable = MutableStateFlow(false)
    val locationUnavailable: StateFlow<Boolean> = _locationUnavailable.asStateFlow()
    private val _permissionDenied = MutableStateFlow(false)
    val permissionDenied: StateFlow<Boolean> = _permissionDenied.asStateFlow()

    private val locationManager = FarmLocationManager(context)

    init {
        viewModelScope.launch {
            combine(
                fieldRepository.get(assetId),
                activityRepository.getForAsset(assetId),
                photoDao.getByAsset(assetId)
            ) { field, activities, photos ->
                FieldDetailUiState.Success(field, activities, photos)
            }
                .onStart { _uiState.value = FieldDetailUiState.Loading }
                .catch { e -> _uiState.value = FieldDetailUiState.Error(e.message ?: "Unknown error") }
                .collect { _uiState.value = it }
        }
    }

    fun addPhotos(photos: List<CapturedPhotoRef>) {
        viewModelScope.launch {
            database.withTransaction {
                photos.forEach { ref ->
                    val photo = PhotoEntity(
                        assetId = assetId,
                        localUri = ref.localUri,
                        thumbnailUri = ref.thumbnailUri,
                        takenAt = System.currentTimeMillis()
                    )
                    photoDao.insert(photo)
                    syncRecorder.photo(photo)
                }
            }
        }
    }

    // ---- Location editor (owner feedback 2026-08-07) ----

    fun openLocationEditor() {
        val state = _uiState.value
        if (state !is FieldDetailUiState.Success) return
        val field = state.field
        _editLatitude.value = field.asset.latitude
        _editLongitude.value = field.asset.longitude
        _editGpsAccuracy.value = field.asset.gpsAccuracyMeters
        _editPolygonPoints.value = field.details?.polygonJson
            ?.let { decodePolygonToPoints(it, field.asset.latitude, field.asset.longitude) }
            .orEmpty()
        _permissionDenied.value = false
        _locationUnavailable.value = false
        _locationEditorOpen.value = true
    }

    fun closeLocationEditor() {
        _locationEditorOpen.value = false
    }

    fun addEditPolygonPoint(x: Float, y: Float) {
        if (_editPolygonPoints.value.size >= MAX_POLYGON_POINTS) return
        _editPolygonPoints.value = _editPolygonPoints.value + (x.coerceIn(0f, 1f) to y.coerceIn(0f, 1f))
    }

    fun undoEditPolygonPoint() {
        _editPolygonPoints.value = _editPolygonPoints.value.dropLast(1)
    }

    fun clearEditPolygon() {
        _editPolygonPoints.value = emptyList()
    }

    // Manual coordinate entry (same canonical path as AddField): values clamp to valid
    // ranges, blanks clear the pin, and typing resets the GPS accuracy shown alongside.
    fun setEditLatitude(value: String) {
        _editLatitude.value = value.toDoubleOrNull()?.coerceIn(-90.0, 90.0)
        _editGpsAccuracy.value = null
    }

    fun setEditLongitude(value: String) {
        _editLongitude.value = value.toDoubleOrNull()?.coerceIn(-180.0, 180.0)
        _editGpsAccuracy.value = null
    }

    fun captureLocation() {
        if (_locationBusy.value) return
        viewModelScope.launch {
            _locationBusy.value = true
            _locationUnavailable.value = false
            try {
                val granted = ActivityCompat.checkSelfPermission(
                    context, Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                val location = if (granted) locationManager.getCurrentLocation() else null
                if (location != null) {
                    _editLatitude.value = location.latitude
                    _editLongitude.value = location.longitude
                    _editGpsAccuracy.value = location.accuracyMeters
                    _permissionDenied.value = false
                } else {
                    _locationUnavailable.value = true
                }
            } catch (_: Exception) {
                _locationUnavailable.value = true
            } finally {
                _locationBusy.value = false
            }
        }
    }

    fun onLocationPermissionDenied() {
        _permissionDenied.value = true
        _locationUnavailable.value = false
    }

    fun saveLocation() {
        val state = _uiState.value
        if (state !is FieldDetailUiState.Success) return
        val current = state.field
        val lat = _editLatitude.value
        val lng = _editLongitude.value
        val details = current.details
        if (details == null) return
        viewModelScope.launch {
            fieldRepository.update(
                current.asset.copy(
                    latitude = lat,
                    longitude = lng,
                    gpsAccuracyMeters = _editGpsAccuracy.value,
                    updatedAt = System.currentTimeMillis()
                ),
                details.copy(
                    polygonJson = buildPolygonJson(
                        _editPolygonPoints.value,
                        lat,
                        lng
                    ) ?: details.polygonJson
                )
            )
            _locationEditorOpen.value = false
        }
    }

    // Rebuilds the normalized canvas points (0..1, top-left origin) from a stored GeoJSON
    // polygon, so an existing boundary opens pre-drawn in the editor. Mirror of
    // AddFieldViewModel.buildPolygonJson (POLYGON_SPAN_DEG ≈ 220 m across the canvas).
    private fun decodePolygonToPoints(
        polygonJson: String,
        centerLat: Double?,
        centerLng: Double?
    ): List<Pair<Float, Float>> {
        if (centerLat == null || centerLng == null) return emptyList()
        return GeoJsonCodec.decodePolygonRing(polygonJson).mapNotNull { pt ->
            if (pt.size < 2) return@mapNotNull null
            val lng = pt[0]
            val lat = pt[1]
            val x = ((lng - centerLng) / POLYGON_SPAN_DEG + 0.5).toFloat()
            val y = (0.5 - (lat - centerLat) / POLYGON_SPAN_DEG).toFloat()
            if (x in 0f..1f && y in 0f..1f) x to y else null
        }
    }

    private fun buildPolygonJson(
        points: List<Pair<Float, Float>>,
        centerLat: Double?,
        centerLng: Double?
    ): String? {
        if (points.size < 3 || centerLat == null || centerLng == null) return null
        val ring = points.map { (x, y) ->
            listOf(
                centerLng + (x.toDouble() - 0.5) * POLYGON_SPAN_DEG,
                centerLat + (0.5 - y.toDouble()) * POLYGON_SPAN_DEG
            )
        }
        val closedRing = ring + listOf(ring.first())
        return GeoJsonCodec.encodePolygon(closedRing)
    }

    companion object {
        private const val MAX_POLYGON_POINTS = 24
        private const val POLYGON_SPAN_DEG = 0.002
    }
}

sealed interface FieldDetailUiState {
    data object Loading : FieldDetailUiState
    data class Success(
        val field: AssetWithFieldDetails,
        val activities: List<ActivityWithDetails>,
        val photos: List<PhotoEntity>
    ) : FieldDetailUiState
    data class Error(val message: String) : FieldDetailUiState
}
