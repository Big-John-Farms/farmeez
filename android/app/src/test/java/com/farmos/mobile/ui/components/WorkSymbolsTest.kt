package com.farmos.mobile.ui.components

import com.farmos.mobile.data.local.entity.ActivityType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** H2: phone work symbols are the same 14 shapes/kinds as the Hub console. */
class WorkSymbolsTest {

    @Test
    fun everyActivityTypeMapsOntoTheFourteenSharedWorkKinds() {
        val used = ActivityType.entries.map { workKindOf(it) }.toSet()
        assertEquals(WorkKind.entries.toSet(), used)
    }

    @Test
    fun keyWorkMappingsMatchTheHubSymbols() {
        assertEquals(WorkKind.FEEDING, workKindOf(ActivityType.FEED))
        assertEquals(WorkKind.PLANTING, workKindOf(ActivityType.PLANT))
        assertEquals(WorkKind.WATERING, workKindOf(ActivityType.WATER))
        assertEquals(WorkKind.WATERING, workKindOf(ActivityType.WATER_CHANGE))
        assertEquals(WorkKind.FERTILIZER, workKindOf(ActivityType.FERTILIZE))
        assertEquals(WorkKind.TREATMENT, workKindOf(ActivityType.VACCINATE))
        assertEquals(WorkKind.HARVEST, workKindOf(ActivityType.HARVEST))
        assertEquals(WorkKind.BIRTH, workKindOf(ActivityType.BIRTH))
        assertEquals(WorkKind.DEATH, workKindOf(ActivityType.DEATH))
        assertEquals(WorkKind.BUTCHERING, workKindOf(ActivityType.BUTCHER))
        assertEquals(WorkKind.SALE, workKindOf(ActivityType.SALE))
        assertEquals(WorkKind.MAINTENANCE, workKindOf(ActivityType.MAINTENANCE))
        assertEquals(WorkKind.MOVEMENT, workKindOf(ActivityType.MOVEMENT))
        assertEquals(WorkKind.CHECK, workKindOf(ActivityType.HEALTH_CHECK))
        assertEquals(WorkKind.GENERAL, workKindOf(ActivityType.NOTE))
    }

    @Test
    fun everyWorkKindHasItsOwn24GridSymbol() {
        val names = WorkKind.entries.map { kind ->
            val icon = workKindIcon(kind)
            assertEquals(24f, icon.viewportWidth, 0f)
            assertEquals(24f, icon.viewportHeight, 0f)
            assertTrue(icon.name.isNotBlank())
            icon.name
        }
        assertEquals(WorkKind.entries.size, names.toSet().size)
    }
}
