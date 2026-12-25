package com.farmos.mobile.feature.activities

import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetType

// G14: the pure record-flow rules (what a work type measures, and which asset families fit
// it) live in the shared core-model, with the ActivityType/AssetType enums. The rules that
// need the Room AssetEntity (compatibleAssetsFor, defaultAssetIdFor) stay in the app, because
// core-model cannot depend on the app. Same package, so callers do not change.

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
