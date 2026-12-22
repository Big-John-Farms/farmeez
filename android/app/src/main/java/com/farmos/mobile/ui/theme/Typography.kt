package com.farmos.mobile.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.farmos.mobile.R

// Farmeez design 5 type (approved 2026-12-17): Inter (OFL) for Latin,
// Noto Sans Thai Looped for Thai. Standard iOS metrics, all scaled by the
// Text size setting (Normal x1, Large x1.15, Larger x1.3) in FarmTheme.
// Nothing under 12 sp. This is the only file that may set fontSize.
private val InterFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
    // Thai fallback: looped glyphs for Thai text inside the same family.
    Font(R.font.noto_sans_thai_looped_regular, FontWeight.Normal),
    Font(R.font.noto_sans_thai_looped_bold, FontWeight.Bold),
)

/** Design 5 named text styles (scaled by Text size in FarmTheme via LocalFarmText). */
data class FarmTextStyles(
    val LargeTitle: TextStyle,
    val SectionHeader: TextStyle,
    val Body: TextStyle,
    val RowName: TextStyle,
    val Detail: TextStyle,
    val Tab: TextStyle,
    val Amount: TextStyle,
    val NavButton: TextStyle,
    val Button: TextStyle
)

val FarmText = FarmTextStyles(
    LargeTitle = TextStyle(fontFamily = InterFamily, fontSize = 34.sp, lineHeight = 41.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    SectionHeader = TextStyle(fontFamily = InterFamily, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    Body = TextStyle(fontFamily = InterFamily, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal),
    RowName = TextStyle(fontFamily = InterFamily, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    Detail = TextStyle(fontFamily = InterFamily, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    Tab = TextStyle(fontFamily = InterFamily, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    Amount = TextStyle(fontFamily = InterFamily, fontSize = 64.sp, lineHeight = 70.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1.5).sp),
    NavButton = TextStyle(fontFamily = InterFamily, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    Button = TextStyle(fontFamily = InterFamily, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
)

val FarmTypography = Typography(
    displayLarge = FarmText.LargeTitle,
    displayMedium = FarmText.LargeTitle,
    displaySmall = FarmText.LargeTitle,
    headlineLarge = FarmText.LargeTitle,
    headlineMedium = FarmText.LargeTitle,
    headlineSmall = FarmText.SectionHeader,
    titleLarge = FarmText.LargeTitle,
    titleMedium = FarmText.RowName,
    titleSmall = FarmText.RowName,
    bodyLarge = FarmText.Body,
    bodyMedium = FarmText.Body,
    bodySmall = FarmText.Detail,
    labelLarge = FarmText.Button,
    labelMedium = FarmText.Detail,
    labelSmall = FarmText.Tab,
)
