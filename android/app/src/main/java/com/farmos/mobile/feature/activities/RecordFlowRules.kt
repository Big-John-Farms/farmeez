package com.farmos.mobile.feature.activities

import com.farmos.mobile.data.activitiesForType
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetEntity

// G14: the pure record-flow rules (RecordAmountSpec, recordAmountSpec, preferredAssetTypesFor)
// moved to core-model (RecordAmountRules.kt), same package, so callers do not change. What
// stays here needs the Room AssetEntity, and core-model cannot depend on the app.

fun compatibleAssetsFor(type: ActivityType?, assets: List<AssetEntity>): List<AssetEntity> =
    if (type == null) assets else assets.filter { activitiesForType[it.type]?.contains(type) == true }

/**
 * B3: pick a default asset only when it fits the type AND is unambiguous. A preferred
 * family with exactly one candidate wins; if more than one candidate fits, return null so
 * the screen shows the choice instead of guessing.
 */
fun defaultAssetIdFor(type: ActivityType?, assets: List<AssetEntity>): String? {
    if (type == null) return null
    val compatible = compatibleAssetsFor(type, assets)
    if (compatible.isEmpty()) return null
    val preferred = compatible.filter { it.type in preferredAssetTypesFor(type) }
    return when {
        preferred.size == 1 -> preferred.first().id
        preferred.size > 1 -> null
        compatible.size == 1 -> compatible.first().id
        else -> null
    }
}
