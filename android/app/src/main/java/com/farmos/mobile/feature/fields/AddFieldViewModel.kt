package com.farmos.mobile.feature.fields

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.gps.FarmLocationManager
import com.farmos.mobile.data.prefs.UserPrefs
import com.farmos.mobile.data.prefs.UserPrefsRepository
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.FieldDetailsEntity
import com.farmos.mobile.data.repository.FieldRepository
import com.farmos.mobile.utils.GeoJsonCodec
import com.farmos.mobile.utils.ringAreaSquareMeters
import com.farmos.mobile.utils.QRGenerator
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// docs/02 §2 + docs/04 §7 — Add Field form: Name → Area value + Area unit (rai/ngan/sqwa/sqm)
// → GPS capture → optional drawn boundary (tap-to-add points, normalized 0..1, scaled to a
// lat/lng ring around the GPS point and stored as GeoJSON Polygon, docs/02 §17) → Save.
@HiltViewModel
class AddFieldViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fieldRepository: FieldRepository,
    prefsRepository: UserPrefsRepository
) : ViewModel() {
    val prefs: StateFlow<UserPrefs> = prefsRepository.prefs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPrefs())

    private val _name = MutableStateFlow("")
    val name: StateFlow<String> = _name.asStateFlow()
    private val _areaValue = MutableStateFlow("")
    val areaValue: StateFlow<String> = _areaValue.asStateFlow()
    private val _areaUnit = MutableStateFlow(DEFAULT_AREA_UNIT)
    val areaUnit: StateFlow<String> = _areaUnit.asStateFlow()

    private val _latitude = MutableStateFlow<Double?>(null)
    val latitude: StateFlow<Double?> = _latitude.asStateFlow()
    private val _longitude = MutableStateFlow<Double?>(null)
    val longitude: StateFlow<Double?> = _longitude.asStateFlow()
    private val _gpsAccuracy = MutableStateFlow<Float?>(null)
    val gpsAccuracy: StateFlow<Float?> = _gpsAccuracy.asStateFlow()
    private val _locationUnavailable = MutableStateFlow(false)
    val locationUnavailable: StateFlow<Boolean> = _locationUnavailable.asStateFlow()
    private val _locationBusy = MutableStateFlow(false)
    val locationBusy: StateFlow<Boolean> = _locationBusy.asStateFlow()
    private val _permissionDenied = MutableStateFlow(false)
    val permissionDenied: StateFlow<Boolean> = _permissionDenied.asStateFlow()

    private val _polygonPoints = MutableStateFlow<List<Pair<Float, Float>>>(emptyList())
    val polygonPoints: StateFlow<List<Pair<Float, Float>>> = _polygonPoints.asStateFlow()

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    // docs/04 §6 — live fix request via FarmLocationManager (never a lastLocation cache read).
    private val locationManager = FarmLocationManager(context)

    fun setName(value: String) { _name.value = value }
    fun setAreaValue(value: String) { _areaValue.value = value.filter { it.isDigit() || it == '.' } }
    fun setAreaUnit(value: String) { _areaUnit.value = value }

    // Manual coordinates — the canonical path for placing a field on the map without GPS
    // (BUILD_PLAN step 22). Values are clamped to valid ranges; blanks clear the pin.
    fun setLatitude(value: String) {
        _latitude.value = value.toDoubleOrNull()?.coerceIn(-90.0, 90.0)
        _gpsAccuracy.value = null
        _locationUnavailable.value = false
    }

    fun setLongitude(value: String) {
        _longitude.value = value.toDoubleOrNull()?.coerceIn(-180.0, 180.0)
        _gpsAccuracy.value = null
        _locationUnavailable.value = false
    }

    fun addPolygonPoint(x: Float, y: Float) {
        if (_polygonPoints.value.size >= MAX_POLYGON_POINTS) return
        _polygonPoints.value = _polygonPoints.value + (x.coerceIn(0f, 1f) to y.coerceIn(0f, 1f))
    }

    fun undoPolygonPoint() {
        _polygonPoints.value = _polygonPoints.value.dropLast(1)
    }

    fun clearPolygon() {
        _polygonPoints.value = emptyList()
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
                    _latitude.value = location.latitude
                    _longitude.value = location.longitude
                    _gpsAccuracy.value = location.accuracyMeters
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

    // docs/02 §17 — either a manual lat/lng pair or the point the user tapped on the satellite
    // map is a valid center; polygon drawing only needs the center + ≥3 canvas points.
    fun setCenterFromMap(centerLat: Double, centerLng: Double) {
        _latitude.value = centerLat.coerceIn(-90.0, 90.0)
        _longitude.value = centerLng.coerceIn(-180.0, 180.0)
        _gpsAccuracy.value = null
        _locationUnavailable.value = false
    }

    fun canSave(): Boolean = _name.value.isNotBlank()

    /** Area of the drawn outline in square meters, or null when there is no real ring. */
    fun outlineAreaSqm(): Double? =
        ringOf(_polygonPoints.value, _latitude.value, _longitude.value)?.let(::ringAreaSquareMeters)

    /** The one way the outline's area reaches the typed field: the user taps it. */
    fun useOutlineArea() {
        val sqm = outlineAreaSqm() ?: return
        val inUnit = when (_areaUnit.value) {
            "rai" -> sqm / 1600.0
            "ngan" -> sqm / 400.0
            "sqwa" -> sqm / 4.0
            else -> sqm
        }
        _areaValue.value = String.format(Locale.US, "%.2f", inUnit).trimEnd('0').trimEnd('.')
    }

    fun save() {
        if (!canSave()) return
        val asset = AssetEntity(
            type = AssetType.FIELD,
            name = _name.value.trim(),
            qrCodeId = QRGenerator.newCode(),
            status = AssetStatus.HEALTHY,
            parentAssetId = null,
            latitude = _latitude.value,
            longitude = _longitude.value,
            gpsAccuracyMeters = _gpsAccuracy.value
        )
        val details = FieldDetailsEntity(
            assetId = asset.id,
            areaValue = _areaValue.value.toDoubleOrNull() ?: 0.0,
            areaUnit = _areaUnit.value,
            polygonJson = buildPolygonJson(_polygonPoints.value, _latitude.value, _longitude.value)
        )
        viewModelScope.launch {
            fieldRepository.insert(asset, details)
            _saved.value = true
        }
    }

    // Normalized canvas points (0..1, top-left origin) → GeoJSON exterior ring in lat/lng
    // around the captured GPS point; POLYGON_SPAN_DEG ≈ 220 m across the full canvas.
    // Drawing works before GPS/manual placement: fall back to the farm's default map center.
    private fun ringOf(
        points: List<Pair<Float, Float>>,
        centerLat: Double?,
        centerLng: Double?
    ): List<List<Double>>? {
        if (points.size < 3) return null
        val lat = centerLat ?: DEFAULT_CENTER_LAT
        val lng = centerLng ?: DEFAULT_CENTER_LNG
        return points.map { (x, y) ->
            listOf(
                lng + (x.toDouble() - 0.5) * POLYGON_SPAN_DEG,
                lat + (0.5 - y.toDouble()) * POLYGON_SPAN_DEG
            )
        }
    }

    private fun buildPolygonJson(
        points: List<Pair<Float, Float>>,
        centerLat: Double?,
        centerLng: Double?
    ): String? {
        val ring = ringOf(points, centerLat, centerLng) ?: return null
        return GeoJsonCodec.encodePolygon(ring + listOf(ring.first()))
    }

    companion object {
        const val DEFAULT_AREA_UNIT = "rai"
        val AREA_UNITS = listOf("sqm", "rai", "ngan", "sqwa")
        const val MAX_POLYGON_POINTS = 24
        const val POLYGON_SPAN_DEG = 0.002
        const val DEFAULT_CENTER_LAT = 13.7563
        const val DEFAULT_CENTER_LNG = 100.5018
    }
}
