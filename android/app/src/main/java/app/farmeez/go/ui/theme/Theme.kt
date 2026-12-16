package app.farmeez.go.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// docs/03 §2 — theme system. Forest = warm earth (owner feedback 2026-08-06 v2:
// "too much green, too monochrome"; sand-brown buttons). Ocean + Sky are
// additional nature themes (owner request: "several dark and light variations
// with nature names"). Dark is default (outdoor glare + battery).
enum class FarmThemeName { FOREST, OCEAN, SKY }

private val ForestDarkColorScheme = darkColorScheme(
    primary = FarmSandPrimary,
    onPrimary = FarmSandOnPrimary,
    secondary = HarvestAmber,
    onSecondary = PureBlack,
    tertiary = FarmTeal,
    background = PureBlack,
    onBackground = TextHighContrast,
    surface = PureBlack,
    onSurface = TextHighContrast,
    surfaceVariant = DarkSurface,
    onSurfaceVariant = TextSecondary,
    error = AlertRed,
    outline = ArchivedGrey
)

private val ForestLightColorScheme = lightColorScheme(
    primary = Color(0xFF7A5C30),
    onPrimary = Color(0xFFFBF4E4),
    secondary = HarvestAmber,
    onSecondary = PureBlack,
    tertiary = FarmTeal,
    background = Color(0xFFF5F1E6),
    onBackground = Color(0xFF241D14),
    surface = Color(0xFFFCFAF3),
    onSurface = Color(0xFF241D14),
    surfaceVariant = Color(0xFFE7E2D4),
    onSurfaceVariant = Color(0xFF615A4C),
    error = AlertRed,
    outline = ArchivedGrey
)

private val OceanDarkColorScheme = darkColorScheme(
    primary = Color(0xFF54C2B4),
    onPrimary = Color(0xFF06201C),
    secondary = Color(0xFFE8B54A),
    onSecondary = Color(0xFF231800),
    tertiary = Color(0xFF6FA8C9),
    background = Color(0xFF0B1517),
    onBackground = Color(0xFFE7F4F1),
    surface = Color(0xFF0B1517),
    onSurface = Color(0xFFE7F4F1),
    surfaceVariant = Color(0xFF152325),
    onSurfaceVariant = Color(0xFF9DB8B4),
    error = AlertRed,
    outline = Color(0xFF3D4F4C)
)

private val OceanLightColorScheme = lightColorScheme(
    primary = Color(0xFF2E8F82),
    onPrimary = Color(0xFFF2FBF9),
    secondary = Color(0xFFA87A1F),
    onSecondary = Color(0xFFFFF9EC),
    tertiary = Color(0xFF4A7F9E),
    background = Color(0xFFEEF7F5),
    onBackground = Color(0xFF143B36),
    surface = Color(0xFFF8FCFB),
    onSurface = Color(0xFF143B36),
    surfaceVariant = Color(0xFFE2F0ED),
    onSurfaceVariant = Color(0xFF4F6B66),
    error = AlertRed,
    outline = Color(0xFFA9C4BF)
)

private val SkyDarkColorScheme = darkColorScheme(
    primary = Color(0xFF82B4E8),
    onPrimary = Color(0xFF0B1F33),
    secondary = Color(0xFFE8B54A),
    onSecondary = Color(0xFF231800),
    tertiary = Color(0xFF54C2B4),
    background = Color(0xFF0C1522),
    onBackground = Color(0xFFE9F0FA),
    surface = Color(0xFF0C1522),
    onSurface = Color(0xFFE9F0FA),
    surfaceVariant = Color(0xFF16222F),
    onSurfaceVariant = Color(0xFFA5B4C6),
    error = AlertRed,
    outline = Color(0xFF40526B)
)

private val SkyLightColorScheme = lightColorScheme(
    primary = Color(0xFF3D7AB5),
    onPrimary = Color(0xFFF4FAFF),
    secondary = Color(0xFF8F6B1F),
    onSecondary = Color(0xFFFFFBEF),
    tertiary = Color(0xFF2E8F82),
    background = Color(0xFFF0F6FD),
    onBackground = Color(0xFF18344F),
    surface = Color(0xFFFAFCFF),
    onSurface = Color(0xFF18344F),
    surfaceVariant = Color(0xFFE3EDF8),
    onSurfaceVariant = Color(0xFF52687E),
    error = AlertRed,
    outline = Color(0xFFAFC3D8)
)

/** Swatch colors shown in the Settings theme picker (primary, secondary, tertiary, background). */
fun themePreview(name: FarmThemeName, dark: Boolean): List<Color> = when (name to dark) {
    FarmThemeName.FOREST to true -> listOf(FarmSandPrimary, HarvestAmber, FarmTeal, PureBlack)
    FarmThemeName.FOREST to false -> listOf(Color(0xFF7A5C30), HarvestAmber, FarmTeal, Color(0xFFFCFAF3))
    FarmThemeName.OCEAN to true -> listOf(Color(0xFF54C2B4), Color(0xFFE8B54A), Color(0xFF6FA8C9), Color(0xFF0B1517))
    FarmThemeName.OCEAN to false -> listOf(Color(0xFF2E8F82), Color(0xFFA87A1F), Color(0xFF4A7F9E), Color(0xFFF8FCFB))
    FarmThemeName.SKY to true -> listOf(Color(0xFF82B4E8), Color(0xFFE8B54A), Color(0xFF54C2B4), Color(0xFF0C1522))
    else -> listOf(Color(0xFF3D7AB5), Color(0xFF8F6B1F), Color(0xFF2E8F82), Color(0xFFFAFCFF))
}

@Composable
fun FarmTheme(
    name: FarmThemeName = FarmThemeName.FOREST,
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when (name) {
        FarmThemeName.FOREST -> if (darkTheme) ForestDarkColorScheme else ForestLightColorScheme
        FarmThemeName.OCEAN -> if (darkTheme) OceanDarkColorScheme else OceanLightColorScheme
        FarmThemeName.SKY -> if (darkTheme) SkyDarkColorScheme else SkyLightColorScheme
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = FarmTypography,
        shapes = FarmShapes,
        content = content
    )
}
