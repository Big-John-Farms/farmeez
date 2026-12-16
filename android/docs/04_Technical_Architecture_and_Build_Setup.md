# Document 04 — Technical Architecture & Build Setup (Resolved)

## 1. Tech Stack

| Component | Choice | Note |
|---|---|---|
| Language | Kotlin | |
| UI | Jetpack Compose + Material 3 | |
| Min SDK | **26** (Android 8.0) | Resolved conflict #4 — budget rural-device coverage over ChatGPT's API 29 |
| Target/Compile SDK | 35 | Verify against current stable at implementation time |
| Database | Room (SQLite) | Schema in `01_Database_Schema.md` |
| Maps | Google Maps SDK | |
| QR Scanner | Google ML Kit Barcode Scanning | Corrected analyzer below |
| Camera | CameraX | |
| Background/Notifications | WorkManager | |
| Preferences | DataStore | Language/theme/units/AI-enabled/paddyTangToKg etc. |
| Images | Internal app-private storage | Never external/shared storage |
| DI | Hilt | |
| Reports | Custom CSV writer + PDF generator | Share via Android Share Sheet |

## 2. Package Structure

```
app/src/main/java/com/farmeez/mobile/
  core/
  data/
    local/
      entity/        (Document 01 entities)
      dao/
      database/      (FarmDatabase, Converters, Migrations)
    repository/      (Document 01 §10)
  domain/
    model/
    usecase/          (business rules from Document 02, e.g. RecordHarvestUseCase)
  feature/
    dashboard/ plants/ animals/ equipment/ inventory/ fields/ tasks/
    activities/ reports/ settings/ search/ scan/ camera/ map/ workers/
  ui/
    components/       (Document 03 §6)
    theme/            (Color.kt, Theme.kt, Typography.kt, Shape.kt)
    navigation/        (Document 03 §5)
  services/
    backup/ export/ notification/ gps/ qr/ weather/
  utils/
    ThaiFarmUnitConverter.kt
```

## 3. Permissions (`AndroidManifest.xml`)

```
CAMERA
ACCESS_FINE_LOCATION
ACCESS_COARSE_LOCATION
POST_NOTIFICATIONS
INTERNET               (weather fetch, optional map tiles — NOT for telemetry)
ACCESS_NETWORK_STATE
```
No account/login permissions. No `BLUETOOTH*` in v1 (deferred — Document 06).

## 4. `build.gradle.kts` (app module)

```kotlin
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.farmeez.go"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.farmeez.go"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" } // verify latest compatible with the Kotlin/Compose BOM in use
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)

    implementation("androidx.navigation:navigation-compose:2.8.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")

    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    val cameraxVersion = "1.3.4"
    implementation("androidx.camera:camera-core:$cameraxVersion")
    implementation("androidx.camera:camera-camera2:$cameraxVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraxVersion")
    implementation("androidx.camera:camera-view:$cameraxVersion")

    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")

    implementation("com.google.dagger:hilt-android:2.51")
    ksp("com.google.dagger:hilt-compiler:2.51")

    implementation("io.coil-kt:coil-compose:2.6.0")
}
```

**Instruction to the coding agent:** re-check every version pin above against the current stable release before first build — these were current as of the source specification and may have moved on.

## 5. Hardware Integration — QR Scanner (bug-fixed)

Gemini's original `QrCodeAnalyzer` never stopped analyzing after a successful match: it kept calling `onQrCodeDetected` for every subsequent camera frame and never released the ML Kit scanner client. Corrected version:

```kotlin
class QrCodeAnalyzer(
    private val onQrCodeDetected: (String) -> Unit
) : ImageAnalysis.Analyzer {

    private val scanner = BarcodeScanning.getClient()
    @Volatile private var hasMatched = false

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        if (hasMatched) { imageProxy.close(); return }   // stop processing after first hit

        val mediaImage = imageProxy.image
        if (mediaImage == null) { imageProxy.close(); return }

        val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        scanner.process(image)
            .addOnSuccessListener { barcodes ->
                val code = barcodes.firstOrNull()?.rawValue
                if (code != null && !hasMatched) {
                    hasMatched = true
                    onQrCodeDetected(code)
                }
            }
            .addOnCompleteListener { imageProxy.close() }
    }

    /** Call from the screen's DisposableEffect/onDispose to release the ML Kit client. */
    fun close() = scanner.close()
}
```
Caller (`QrScannerScreen`) must unbind the CameraX use case and call `analyzer.close()` in `onDispose` once `onQrCodeDetected` fires — a matched scan should stop the camera, not just stop analyzing frames.

## 6. Hardware Integration — GPS (kept as-is, correct)

```kotlin
data class GpsLocationResult(val latitude: Double, val longitude: Double, val accuracyMeters: Float)

class FarmLocationManager(context: Context) {
    private val fusedLocationClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)

    @SuppressLint("MissingPermission") // caller MUST have already requested ACCESS_FINE_LOCATION via Accompanist Permissions
    suspend fun getCurrentLocation(): GpsLocationResult? = try {
        val cancellationToken = CancellationTokenSource()
        val location = fusedLocationClient.getCurrentLocation(
            Priority.PRIORITY_HIGH_ACCURACY, cancellationToken.token
        ).await()
        location?.let { GpsLocationResult(it.latitude, it.longitude, it.accuracy) }
    } catch (e: Exception) {
        null   // caller must show "GPS unavailable — retry / enter manually", not fail silently
    }
}
```

## 7. Thai Localization

```kotlin
object ThaiFarmUnitConverter {
    fun raiNganSqWaToSqm(rai: Double, ngan: Double = 0.0, sqWa: Double = 0.0): Double =
        (rai * 1600.0) + (ngan * 400.0) + (sqWa * 4.0)

    fun sqmToThaiLandText(sqm: Double): String {
        var remaining = sqm
        val rai = (remaining / 1600.0).toInt(); remaining %= 1600.0
        val ngan = (remaining / 400.0).toInt(); remaining %= 400.0
        val sqWa = remaining / 4.0
        return "$rai ไร่ $ngan งาน ${"%.1f".format(sqWa)} ตร.วา"
    }

    // Default only — user-editable in Settings, real weight varies with moisture/variety/region.
    fun paddyRiceTangToKg(tang: Double, kgPerTang: Double = 15.0): Double = tang * kgPerTang
    fun kgToPaddyRiceTang(kg: Double, kgPerTang: Double = 15.0): Double = kg / kgPerTang
}
```

`res/values/strings.xml` and `res/values-th/strings.xml`: every UI string as a resource key, no hardcoded text in layouts or code (unchanged rule from both source specs, correctly strict).

## 8. Performance Targets (unchanged, kept)

App launch < 2s · QR scan → record < 1s · Search results < 300ms · Dashboard load < 500ms · 100,000+ records supported · 100% offline operation.

## 9. Security

Local SQLite only · app-private media storage · optional biometric app lock · automatic daily backups · no account · **no telemetry in v1**.

## 10. Sync Engine (off by default — future module, see Document 06)

Reserved hooks already in the schema (`isSynced` flags) so this can be added later without a schema rewrite: UUID-based records, last-write-wins on simple fields, Wi-Fi-only photo upload (configurable), soft-deletes sync as soft-deletes, manual or scheduled trigger, full local functionality with sync completely disabled.
