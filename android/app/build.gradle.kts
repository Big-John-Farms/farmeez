import java.util.Properties

val releaseKeystore = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.farmos.mobile"
    compileSdk = 36

    // HC1: a side-by-side test build of the core app ("Farmeez Go Basic",
    // app.farmeez.go.basic) so one phone can hold two builds at the same time.
    // Release IDs are unchanged: this only applies with -PfarmeezBasic=true.
    val basicTestBuild = providers.gradleProperty("farmeezBasic").orNull == "true"

    defaultConfig {
        // Farmeez Go. Kotlin package stays com.farmos.mobile.
        // This installs beside the old Smart Farm app; data moves via backup ZIP.
        applicationId = "app.farmeez.go"
        minSdk = 26
        targetSdk = 36
        versionCode = 65
        versionName = "1.0.1"
        buildConfigField("int", "BUILD_NUMBER", versionCode.toString())

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
        manifestPlaceholders["appLabel"] = "@string/app_name"
        manifestPlaceholders["appIcon"] = "@mipmap/ic_launcher"
        if (basicTestBuild) {
            applicationIdSuffix = ".basic"
            manifestPlaceholders["appLabel"] = "Farmeez Go Basic"
            manifestPlaceholders["appIcon"] = "@mipmap/ic_launcher_basic"
        }
    }

    signingConfigs {
        if (releaseKeystore.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(releaseKeystore.getProperty("storeFile"))
                storePassword = releaseKeystore.getProperty("storePassword")
                keyAlias = releaseKeystore.getProperty("keyAlias")
                keyPassword = releaseKeystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Upload key comes from an untracked keystore.properties (see docs/STORE_READINESS).
            signingConfig = signingConfigs.findByName("release")
            // Simple-first: minify off for v1; revisit at Release Candidate (docs/04 had true).
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    sourceSets {
        // Room exported schemas are test/asset inputs for MigrationTestHelper; debug only, not release.
        getByName("debug").assets.srcDir("$projectDir/schemas")
        getByName("test").assets.srcDir("$projectDir/schemas")
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // Farmeez core modules: model/mapping + sync hooks (pure Kotlin/JVM).
    implementation(project(":core-model"))
    implementation(project(":sync-core"))
    implementation(libs.okhttp)

    // Core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    // Compose BOM & Material 3
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    debugImplementation(libs.androidx.ui.tooling)

    // Type-safe navigation + serialization (docs/03 §5)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)

    // Room — offline-first (docs/01)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Hilt DI (docs/04 §4)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    // WorkManager — Step 20 notifications (docs/02 §12)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.hilt.work)
    // @HiltWorker codegen — registers workers in the HiltWorkerFactory entry-point map
    ksp(libs.androidx.hilt.compiler)

    // DataStore preferences — Settings (language/theme/units/paddyTangToKg)
    implementation(libs.androidx.datastore.preferences)

    // CameraX + ML Kit QR (docs/04 §5)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode.scanning)

    // GPS (docs/04 §6)
    implementation(libs.play.services.location)
    implementation(libs.kotlinx.coroutines.play.services)

    // Images
    implementation(libs.coil.compose)

    // Logging (docs/05 §1 — Timber)
    implementation(libs.timber)

    // QR bitmap generation for labels (Step 19)
    implementation(libs.zxing.core)

    // Testing (docs/05 §8)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.okhttp.tls)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.ui.test.junit4)

    // Instrumented tests (Step 19 E2E: ML Kit QR decode proof on-device)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
