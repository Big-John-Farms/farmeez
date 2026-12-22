package com.farmos.mobile.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

// Farmeez design 5: ten farm themes (Farmeez green default), each in dark
// (default) and light. Token values live in the generated FarmeezTokens.kt;
// this file maps them onto Material 3 and exposes the full token set for
// band/status colors that Material 3 has no slot for.
val LocalFarmeezColors = androidx.compose.runtime.staticCompositionLocalOf<FarmeezColors> {
    FarmeezFarmeezDark
}

/** Design 5 named text styles, already scaled by the Text size setting. */
val LocalFarmText = androidx.compose.runtime.staticCompositionLocalOf { FarmText }

// Compatibility names still referenced by older call sites; values come from tokens.
val TextSecondary: Color
    @androidx.compose.runtime.Composable
    @androidx.compose.runtime.ReadOnlyComposable
    get() = LocalFarmeezColors.current.muted

val ArchivedGrey: Color
    @androidx.compose.runtime.Composable
    @androidx.compose.runtime.ReadOnlyComposable
    get() = LocalFarmeezColors.current.muted

private fun Typography.scaledBy(factor: Float): Typography {
    if (factor == 1f) return this
    fun androidx.compose.ui.text.TextStyle.by(f: Float) = copy(fontSize = fontSize * f, lineHeight = lineHeight * f)
    return copy(
        displayLarge = displayLarge.by(factor),
        displayMedium = displayMedium.by(factor),
        displaySmall = displaySmall.by(factor),
        headlineLarge = headlineLarge.by(factor),
        headlineMedium = headlineMedium.by(factor),
        headlineSmall = headlineSmall.by(factor),
        titleLarge = titleLarge.by(factor),
        titleMedium = titleMedium.by(factor),
        titleSmall = titleSmall.by(factor),
        bodyLarge = bodyLarge.by(factor),
        bodyMedium = bodyMedium.by(factor),
        bodySmall = bodySmall.by(factor),
        labelLarge = labelLarge.by(factor),
        labelMedium = labelMedium.by(factor),
        labelSmall = labelSmall.by(factor),
    )
}

/** Swatch colors shown in the Settings theme picker (primary, accent, band, background). */
fun themePreview(name: FarmeezThemeName, dark: Boolean): List<Color> {
    val colors = farmeezColors(name, dark)
    return listOf(colors.primary, colors.accent, colors.band, colors.bg)
}

@Composable
fun FarmTheme(
    theme: FarmeezThemeName = FarmeezThemeName.FARMEZZ,
    uiMode: UiMode = UiMode.DARK,
    textScale: Float = 1f,
    content: @Composable () -> Unit
) {
    val dark = when (uiMode) {
        UiMode.DARK -> true
        UiMode.LIGHT -> false
        UiMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colors = farmeezColors(theme, dark)
    val scheme = if (dark) {
        darkColorScheme()
    } else {
        lightColorScheme()
    }.let {
        it.copy(
            primary = colors.primary,
            onPrimary = colors.onPrimary,
            primaryContainer = colors.raised,
            onPrimaryContainer = colors.ink,
            secondary = colors.accent,
            onSecondary = colors.onPrimary,
            secondaryContainer = colors.band,
            onSecondaryContainer = colors.onBand,
            tertiary = colors.statusWater,
            onTertiary = colors.onPrimary,
            background = colors.bg,
            onBackground = colors.ink,
            surface = colors.surface,
            onSurface = colors.ink,
            surfaceVariant = colors.raised,
            onSurfaceVariant = colors.muted,
            surfaceContainerLowest = colors.bg,
            surfaceContainerLow = colors.bg,
            surfaceContainer = colors.surface,
            surfaceContainerHigh = colors.raised,
            surfaceContainerHighest = colors.raised,
            outline = colors.line,
            error = colors.statusOverdue,
            onError = colors.bg,
            errorContainer = colors.statusOverdueSoft,
            onErrorContainer = colors.ink,
        )
    }
    val text = if (textScale == 1f) FarmText else {
        fun androidx.compose.ui.text.TextStyle.by(f: Float) = copy(fontSize = fontSize * f, lineHeight = lineHeight * f)
        FarmTextStyles(
            LargeTitle = FarmText.LargeTitle.by(textScale),
            SectionHeader = FarmText.SectionHeader.by(textScale),
            Body = FarmText.Body.by(textScale),
            RowName = FarmText.RowName.by(textScale),
            Detail = FarmText.Detail.by(textScale),
            Tab = FarmText.Tab.by(textScale),
            Amount = FarmText.Amount.by(textScale),
            NavButton = FarmText.NavButton.by(textScale),
            Button = FarmText.Button.by(textScale)
        )
    }
    CompositionLocalProvider(LocalFarmeezColors provides colors, LocalFarmText provides text) {
        MaterialTheme(
            colorScheme = scheme,
            typography = FarmTypography.scaledBy(textScale),
            shapes = FarmShapes,
            content = content
        )
    }
}
