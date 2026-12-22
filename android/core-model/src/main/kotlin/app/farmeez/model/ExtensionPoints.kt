package app.farmeez.model

import androidx.compose.runtime.Composable

/**
 * Extension hook interfaces for UI contributions. They live in this pure-JVM
 * module (route strings, no Android types) so extension library modules can
 * implement them without depending on the app module.
 *
 * Core contributes elements of each set; extensions add more via Hilt
 * multibindings. Missing extensions simply contribute nothing.
 */

/** A navigation destination contributed by core or an extension. */
interface NavEntry {
    /** Destination route string (also the navigation target). */
    val route: String

    @Composable
    fun Content(onNavigate: (String) -> Unit, onBack: () -> Unit)
}

/** A card contributed to the dashboard. */
interface DashboardCard {
    @Composable
    fun Content(onNavigate: (String) -> Unit)
}

/** A section contributed to Settings. */
interface SettingsEntry {
    @Composable
    fun Content(onNavigate: (String) -> Unit)
}


/** One extra sign-in field contributed to Hub pairing by an extension. */
interface PairLoginField {
    /** Top-level JSON field name sent in the pairing request. */
    val key: String

    @Composable
    fun Content(value: String, onValueChange: (String) -> Unit)
}
