package com.farmos.mobile.feature.assets
import com.farmos.mobile.ui.theme.LocalFarmeezColors

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.ui.components.AssetTypeEmoji
import com.farmos.mobile.ui.components.assetTypeAccent

// docs/03 §4 — asset category hub. BUILDING/INFRASTRUCTURE/LOCATION use the base table
// alone (docs/01 §1 line 99) and are managed through the generic simple-asset screens.
@Composable
fun AssetHubScreen(
    onOpenType: (AssetType) -> Unit,
    extraContent: @Composable () -> Unit = {}
) {
    val categories = listOf(
        HubCategory(AssetType.PLANT, R.string.asset_type_plant),
        HubCategory(AssetType.ANIMAL, R.string.asset_type_animal),
        HubCategory(AssetType.EQUIPMENT, R.string.asset_type_equipment),
        HubCategory(AssetType.INVENTORY_ITEM, R.string.asset_type_inventory),
        HubCategory(AssetType.FIELD, R.string.asset_type_field),
        HubCategory(AssetType.BUILDING, R.string.asset_type_building),
        HubCategory(AssetType.INFRASTRUCTURE, R.string.asset_type_infrastructure),
        HubCategory(AssetType.LOCATION, R.string.asset_type_location)
    )
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = stringResource(R.string.nav_assets),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.hub_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item { extraContent() }
        items(categories) { category ->
            HubCard(category, onClick = { onOpenType(category.type) })
        }
    }
}

private data class HubCategory(val type: AssetType, val labelRes: Int)

@Composable
private fun HubCard(category: HubCategory, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(assetTypeAccent(category.type).copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                AssetTypeEmoji(category.type, size = 26.dp)
            }
            Spacer(Modifier.width(16.dp))
            Text(
                text = stringResource(category.labelRes),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
