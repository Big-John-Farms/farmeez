package app.farmeez.go.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.ui.theme.FarmCyan
import app.farmeez.go.ui.theme.FarmGreenPrimary
import app.farmeez.go.ui.theme.FarmOrange
import app.farmeez.go.ui.theme.FarmTeal
import app.farmeez.go.ui.theme.FarmViolet
import app.farmeez.go.ui.theme.HarvestAmber
import app.farmeez.go.ui.theme.InfoBlue

// Whimsical, colorful per-type representations (owner feedback 2026-08-05):
// emoji render in full color and read as playful on every Android version.
fun assetTypeEmoji(type: AssetType): String = when (type) {
    AssetType.PLANT -> "\uD83C\uDF31"            // 🌱 seedling
    AssetType.ANIMAL -> "\uD83D\uDC04"           // 🐄 cow
    AssetType.EQUIPMENT -> "\uD83D\uDE9C"        // 🚜 tractor
    AssetType.INVENTORY_ITEM -> "\uD83D\uDCE6"   // 📦 package
    AssetType.FIELD -> "\uD83C\uDF3E"            // 🌾 rice sheaf
    AssetType.BUILDING -> "\uD83C\uDFE0"         // 🏠 house
    AssetType.INFRASTRUCTURE -> "\u2699\uFE0F"   // ⚙️ gear
    AssetType.LOCATION -> "\uD83D\uDCCD"         // 📍 pin
}

// Per-type accent color — one hue per asset family so lists/cards/chips carry color without
// relying on color alone (always paired with the emoji, per docs/03 §2).
fun assetTypeAccent(type: AssetType): Color = when (type) {
    AssetType.PLANT -> FarmGreenPrimary
    AssetType.ANIMAL -> HarvestAmber
    AssetType.EQUIPMENT -> InfoBlue
    AssetType.INVENTORY_ITEM -> FarmViolet
    AssetType.FIELD -> FarmTeal
    AssetType.BUILDING -> FarmOrange
    AssetType.INFRASTRUCTURE -> FarmCyan
    AssetType.LOCATION -> FarmGreenPrimary
}

@Composable
fun AssetTypeEmoji(type: AssetType, fontSize: TextUnit = 20.sp, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    Text(
        text = assetTypeEmoji(type),
        fontSize = fontSize,
        fontWeight = FontWeight.Medium,
        modifier = modifier
    )
}
