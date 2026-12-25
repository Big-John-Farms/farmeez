package com.farmos.mobile.utils

import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.feature.activities.preferredAssetTypesFor
import com.farmos.mobile.feature.activities.recordAmountSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G38: tests for RecordAmountRules, a core-model record-flow helper without a test.
 * One physical unit per work type; types that don't measure anything return null.
 */
class RecordAmountRulesTest {

    // FEED -> kg / AMOUNT
    @Test
    fun feedSpecIsKgAmount() {
        val spec = recordAmountSpec(ActivityType.FEED)!!
        assertEquals("kg", spec.unit)
        assertEquals("AMOUNT", spec.measure)
    }

    // WATER -> L / AMOUNT
    @Test
    fun waterSpecIsLAmount() {
        val spec = recordAmountSpec(ActivityType.WATER)!!
        assertEquals("L", spec.unit)
        assertEquals("AMOUNT", spec.measure)
    }

    // HARVEST -> kg / WEIGHT
    @Test
    fun harvestSpecIsKgWeight() {
        val spec = recordAmountSpec(ActivityType.HARVEST)!!
        assertEquals("kg", spec.unit)
        assertEquals("WEIGHT", spec.measure)
    }

    // VACCINATE / HEALTH_CHECK -> ml / AMOUNT
    @Test
    fun vaccinateAndHealthCheckSpecIsMlAmount() {
        for (t in listOf(ActivityType.VACCINATE, ActivityType.HEALTH_CHECK)) {
            val spec = recordAmountSpec(t)!!
            assertEquals("ml", spec.unit)
            assertEquals("AMOUNT", spec.measure)
        }
    }

    // Types that don't measure anything return null (sale, spoilage, purchase, etc.)
    @Test
    fun nonMeasuringTypesReturnNull() {
        for (t in listOf(
                ActivityType.SALE, ActivityType.SPOILAGE, ActivityType.PURCHASE,
                ActivityType.BREEDING, ActivityType.BIRTH, ActivityType.NOTE
            )) {
            assertNull("$t should not have a record amount spec", recordAmountSpec(t))
        }
    }

    // FEED defaults to ANIMAL
    @Test
    fun feedPrefersAnimal() {
        assertEquals(listOf(AssetType.ANIMAL), preferredAssetTypesFor(ActivityType.FEED))
    }

    // Water/harvest/plant prefer PLANT then FIELD
    @Test
    fun waterHarvestPlantPreferPlantThenField() {
        assertEquals(
            listOf(AssetType.PLANT, AssetType.FIELD),
            preferredAssetTypesFor(ActivityType.HARVEST)
        )
    }

    // Purchase prefers INVENTORY_ITEM
    @Test
    fun purchasePrefersInventoryItem() {
        assertEquals(listOf(AssetType.INVENTORY_ITEM), preferredAssetTypesFor(ActivityType.PURCHASE))
    }

    // Unknown type -> empty list
    @Test
    fun unknownTypePrefersNothing() {
        assertTrue(preferredAssetTypesFor(null).isEmpty())
    }
}
