plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    // Extension hook interfaces declare @Composable methods; the Compose compiler
    // plugin is required so the interface signatures carry the Composer parameters.
    alias(libs.plugins.kotlin.compose)
}

// Pure Kotlin/JVM module: capabilities, sync DTOs, enum mappings, UI extension
// hook interfaces. No android.* imports — this module becomes KMP commonMain later.
kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    // Compose runtime only (for @Composable hook interfaces); JVM variant, no Android types.
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.runtime)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
}
