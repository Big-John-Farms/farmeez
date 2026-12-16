package app.farmeez.go.ui.theme

import androidx.compose.ui.graphics.Color

// High-visibility outdoor palette — docs/03 §2 color tokens, re-tuned 2026-08-06 to the
// Thai rice-paddy nature theme (owner directive), then 2026-08-06 v2 (owner feedback: "too
// much green, too monochrome — buttons sand/brown, more natural colors"): warm espresso
// earth surfaces instead of green-black, sand-brown action buttons, leaf green demoted to
// a semantic accent (healthy/plants). Status semantics: never rely on color alone, always
// pair with an icon.
val PureBlack = Color(0xFF161210)          // Deep espresso-brown black (background)
val DarkSurface = Color(0xFF1E1915)        // Warm dark earth surface (surfaceVariant)
val DarkCardSurface = Color(0xFF262016)    // Card surface — warm walnut brown
val FarmGreenPrimary = Color(0xFF5EA84A)   // Rice-leaf green / healthy / plant accent
val FarmGreenOnPrimary = Color(0xFF0A1A0E)
val FarmSandPrimary = Color(0xFFC2A878)    // Warm sand-brown / primary action buttons
val FarmSandOnPrimary = Color(0xFF171006)  // Near-black espresso text on sand
val HarvestAmber = Color(0xFFE0B43C)       // Rice-husk gold / reminder / attention
val AlertRed = Color(0xFFD96C5A)           // Terracotta-leaning red / critical / overdue
val InfoBlue = Color(0xFF6FA8C9)           // Muted sky blue / informational
val ArchivedGrey = Color(0xFF8A8578)       // Warm stone / archived / retired
val FarmViolet = Color(0xFFA87B45)         // Soil brown / inventory accent
val FarmTeal = Color(0xFF4C9E8F)           // Paddy-water teal / field accent
val FarmOrange = Color(0xFFC4703E)         // Clay terracotta / building accent
val FarmCyan = Color(0xFFC9A961)           // Rice-straw gold / infrastructure accent
val TextHighContrast = Color(0xFFF2EFE6)   // Rice-paper off-white
val TextSecondary = Color(0xFFA9A291)      // Warm stone-grey secondary text
