package com.farmos.mobile.feature.activities

import com.farmos.mobile.data.activitiesForType
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetType

/** Physical quantity recorded by the Record work flow for an activity type. */
data class RecordAmountSpec(val unit: String, val measure: String)

/**
 * B1: one physical unit per work type (money stays THB elsewhere). Types that do not
 * consume/measure anything (check, fix, note, plant, lifecycle events, sale/spoilage/
 * purchase which use their own amount field) return null and hide the stepper.
 */
fun recordAmountSpec(type: ActivityType?): RecordAmountSpec? = when (type) {
    ActivityType.FEED -> RecordAmountSpec("kg", "AMOUNT")
    ActivityType.WATER -> RecordAmountSpec("L", "AMOUNT")
    ActivityType.HARVEST -> RecordAmountSpec("kg", "WEIGHT")
    ActivityType.VACCINATE, ActivityType.HEALTH_CHECK -> RecordAmountSpec("ml", "AMOUNT")
    ActivityType.FERTILIZE -> RecordAmountSpec("kg", "AMOUNT")
    ActivityType.SPRAY -> RecordAmountSpec("L", "AMOUNT")
    ActivityType.FUEL -> RecordAmountSpec("L", "AMOUNT")
    ActivityType.WEIGHT -> RecordAmountSpec("kg", "WEIGHT")
    else -> null
}

/** Asset families that fit each activity for the default "Where" choice. */
fun preferredAssetTypesFor(type: ActivityType?): List<AssetType> = when (type) {
    ActivityType.FEED, ActivityType.VACCINATE, ActivityType.HEALTH_CHECK,
    ActivityType.WEIGHT, ActivityType.BREEDING, ActivityType.BIRTH,
    ActivityType.HATCH, ActivityType.BUTCHER -> listOf(AssetType.ANIMAL)
    ActivityType.WATER, ActivityType.HARVEST, ActivityType.PLANT,
    ActivityType.FERTILIZE, ActivityType.SPRAY, ActivityType.PRUNE -> listOf(AssetType.PLANT, AssetType.FIELD)
    ActivityType.FUEL, ActivityType.MAINTENANCE, ActivityType.CLEAN -> listOf(AssetType.EQUIPMENT)
    ActivityType.PURCHASE, ActivityType.SPOILAGE, ActivityType.INVENTORY_ADJUSTMENT -> listOf(AssetType.INVENTORY_ITEM)
    else -> emptyList()
}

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
