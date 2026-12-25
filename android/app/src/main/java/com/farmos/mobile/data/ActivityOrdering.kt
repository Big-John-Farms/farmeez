package com.farmos.mobile.data

import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetType

// Shared activity-ranking core, used by BOTH the Add-tab activity picker (QuickLog) and the
// asset-detail quick-action bars (owner feedback 2026-08-05): both surfaces must agree on
// order so the asset screens reflect the user's favorites and real usage immediately.

// Which activities make sense per asset family — the Add-tab picker groups them by asset
// type (owner feedback 2026-08-05) instead of one flat grid of every activity.
// build61: BREEDING/BIRTH for animals, SALE for sellable assets, SPOILAGE for stock.
val activitiesForType: Map<AssetType, List<ActivityType>> = mapOf(
    AssetType.PLANT to listOf(
        ActivityType.PLANT, ActivityType.WATER, ActivityType.FERTILIZE,
        ActivityType.SPRAY, ActivityType.PRUNE, ActivityType.HARVEST,
        ActivityType.SALE, ActivityType.NOTE, ActivityType.INSPECTION
    ),
    AssetType.ANIMAL to listOf(
        ActivityType.FEED, ActivityType.WATER, ActivityType.VACCINATE,
        ActivityType.HEALTH_CHECK, ActivityType.WEIGHT, ActivityType.BREEDING,
        ActivityType.BIRTH, ActivityType.HATCH, ActivityType.BUTCHER, ActivityType.SALE,
        ActivityType.CLEAN, ActivityType.NOTE, ActivityType.INSPECTION
    ),
    AssetType.EQUIPMENT to listOf(
        ActivityType.MAINTENANCE, ActivityType.FUEL, ActivityType.CLEAN,
        ActivityType.SALE, ActivityType.NOTE, ActivityType.INSPECTION
    ),
    AssetType.INVENTORY_ITEM to listOf(
        ActivityType.PURCHASE, ActivityType.INVENTORY_ADJUSTMENT, ActivityType.SPOILAGE,
        ActivityType.SALE, ActivityType.NOTE
    ),
    AssetType.FIELD to listOf(
        ActivityType.PLANT, ActivityType.WATER, ActivityType.FERTILIZE,
        ActivityType.SPRAY, ActivityType.HARVEST, ActivityType.NOTE, ActivityType.INSPECTION
    ),
    AssetType.BUILDING to listOf(
        ActivityType.MAINTENANCE, ActivityType.CLEAN, ActivityType.NOTE, ActivityType.INSPECTION
    ),
    AssetType.INFRASTRUCTURE to listOf(
        ActivityType.MAINTENANCE, ActivityType.CLEAN, ActivityType.NOTE, ActivityType.INSPECTION
    ),
    AssetType.LOCATION to listOf(
        ActivityType.CLEAN, ActivityType.NOTE, ActivityType.INSPECTION
    )
)

// Chores a farmer actually reaches for daily: watering/feeding/harvesting lead the ranking,
// rare one-offs (butcher, hatch, water-change) trail. Tiebreaker when favorites + usage
// counts are equal (owner feedback 2026-08-05 "think about most common farm activities").
val commonalityRank: Map<ActivityType, Int> = listOf(
    ActivityType.WATER, ActivityType.FEED, ActivityType.HARVEST, ActivityType.FERTILIZE,
    ActivityType.SPRAY, ActivityType.PLANT, ActivityType.CLEAN, ActivityType.PRUNE,
    ActivityType.MAINTENANCE, ActivityType.HEALTH_CHECK, ActivityType.WEIGHT,
    ActivityType.VACCINATE, ActivityType.BREEDING, ActivityType.BIRTH,
    ActivityType.SALE, ActivityType.SPOILAGE, ActivityType.INSPECTION,
    ActivityType.PURCHASE, ActivityType.INVENTORY_ADJUSTMENT, ActivityType.FUEL,
    ActivityType.NOTE, ActivityType.HATCH, ActivityType.BUTCHER, ActivityType.WATER_CHANGE
).withIndex().associate { (index, type) -> type to index }

// Starred favorites first, then most-used, then commonality as the tiebreaker.
fun orderActivities(
    activities: List<ActivityType>,
    favorites: Set<ActivityType>,
    usageCounts: Map<ActivityType, Int>
): List<ActivityType> = activities.sortedWith(
    compareBy<ActivityType>(
        { it !in favorites },
        { -(usageCounts[it] ?: 0) },
        { commonalityRank[it] ?: Int.MAX_VALUE }
    )
)

fun rankedActivitiesForType(
    type: AssetType,
    favorites: Set<ActivityType>,
    usageCounts: Map<ActivityType, Int>
): List<ActivityType> = orderActivities(activitiesForType[type].orEmpty(), favorites, usageCounts)
