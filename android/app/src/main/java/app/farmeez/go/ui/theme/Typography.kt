package app.farmeez.go.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Field-legible type scale — docs/03 §2. 14sp is the absolute floor.
val FarmTypography = Typography(
    displaySmall = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold),      // key metric values
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold),        // titles
    titleMedium = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),   // sections
    bodyLarge = TextStyle(fontSize = 18.sp),                                       // primary body
    bodyMedium = TextStyle(fontSize = 16.sp),
    labelLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Medium),      // button labels
    labelSmall = TextStyle(fontSize = 14.sp)                                       // caption floor
)
