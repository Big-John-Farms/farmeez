package com.farmos.mobile.ui.components
import com.farmos.mobile.ui.theme.LocalFarmeezColors

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.ui.design5.assetTypeIcon
import com.farmos.mobile.ui.design5.assetWorkColor

// Design 5 (2026-12-17): no emoji. Each asset family shows its own line
// pictogram in the shared work-tile color; the composable keeps the old
// name so existing call sites compile unchanged.

/** Legacy name kept for call sites; emoji are gone (design 5). */
fun assetTypeEmoji(type: AssetType): String = ""

@Composable
fun assetTypeAccent(type: AssetType): Color = assetWorkColor(type)

@Composable
fun AssetTypeEmoji(
    type: AssetType,
    size: Dp = 20.dp,
    modifier: Modifier = Modifier
) {
    Icon(
        imageVector = assetTypeIcon(type),
        contentDescription = null,
        tint = LocalFarmeezColors.current.muted,
        modifier = modifier.size(size)
    )
}
