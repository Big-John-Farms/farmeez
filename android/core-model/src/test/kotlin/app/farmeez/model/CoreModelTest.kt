package app.farmeez.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreModelTest {

    @Test
    fun `capabilities core set and intersect`() {
        assertTrue(CoreCapabilities.SYNC in Capabilities.CORE)
        assertTrue(CoreCapabilities.SENSORS in Capabilities.CORE)
        assertFalse("board" in Capabilities.CORE)
        assertEquals(
            setOf("sync"),
            Capabilities.CORE.intersect(setOf("sync", "board")).all
        )
        assertEquals(Capabilities.NONE, Capabilities.of())
    }

    @Test
    fun `asset type mapping covers every phone type`() {
        val expected = mapOf(
            "FIELD" to "land", "PLANT" to "plant", "ANIMAL" to "animal",
            "EQUIPMENT" to "equipment", "BUILDING" to "structure",
            "INFRASTRUCTURE" to "structure", "INVENTORY_ITEM" to "inventory",
            "LOCATION" to "location"
        )
        assertEquals(ALL_ASSET_TYPES.toSet(), expected.keys)
        for ((go, hub) in expected) {
            assertEquals("hub value for $go", hub, assetTypeToHub(go))
        }
        assertNull(assetTypeToHub("NOPE"))
    }

    @Test
    fun `asset type reverse mapping defaults and go_type win`() {
        assertEquals("FIELD", assetTypeFromHub("land", null))
        assertEquals("BUILDING", assetTypeFromHub("structure", null))
        assertEquals("INFRASTRUCTURE", assetTypeFromHub("structure", "INFRASTRUCTURE"))
        assertEquals("INFRASTRUCTURE", assetTypeFromHub("water", null))
        assertEquals("ANIMAL", assetTypeFromHub("group", null))
        assertEquals("INVENTORY_ITEM", assetTypeFromHub("inventory", null))
    }

    @Test
    fun `activity type to hub type covers every activity type`() {
        val expected = mapOf(
            "PLANT" to "activity", "HARVEST" to "harvest", "WATER" to "activity",
            "FERTILIZE" to "input", "SPRAY" to "input", "PRUNE" to "activity",
            "FEED" to "feeding", "VACCINATE" to "treatment",
            "HEALTH_CHECK" to "observation", "WEIGHT" to "observation",
            "BREEDING" to "activity", "BIRTH" to "birth", "HATCH" to "birth",
            "BUTCHER" to "slaughter", "SALE" to "sale",
            "WATER_CHANGE" to "maintenance", "CLEAN" to "maintenance",
            "MAINTENANCE" to "maintenance", "FUEL" to "input", "PURCHASE" to "input",
            "INVENTORY_ADJUSTMENT" to "activity", "SPOILAGE" to "activity",
            "NOTE" to "observation", "INSPECTION" to "observation",
            "DEATH" to "death", "MOVEMENT" to "movement"
        )
        assertEquals(ALL_ACTIVITY_TYPES.toSet(), expected.keys)
        for ((go, hub) in expected) {
            assertEquals("hub type for $go", hub, activityTypeToHubType(go))
            assertEquals(
                "hub type $hub must reverse to a known activity type",
                true,
                activityTypeFromHubType(hub) in ALL_ACTIVITY_TYPES
            )
        }
        assertNull(activityTypeToHubType("NOPE"))
    }

    @Test
    fun `hub type to activity type table`() {
        val expected = mapOf(
            "activity" to "NOTE", "observation" to "INSPECTION", "feeding" to "FEED",
            "input" to "FERTILIZE", "treatment" to "HEALTH_CHECK", "harvest" to "HARVEST",
            "birth" to "BIRTH", "death" to "DEATH", "slaughter" to "BUTCHER",
            "sale" to "SALE", "maintenance" to "MAINTENANCE", "movement" to "MOVEMENT"
        )
        for ((hub, go) in expected) assertEquals(go, activityTypeFromHubType(hub))
    }

    @Test
    fun `sync DTOs round-trip with snake_case wire names`() {
        val json = Json { ignoreUnknownKeys = true }
        val op = SyncOp(
            opId = "11111111-1111-1111-1111-111111111111",
            entity = "asset", action = "upsert",
            id = "22222222-2222-2222-2222-222222222222",
            baseRev = 7L, changed = listOf("name"), clientTs = "2026-12-17T10:00:00Z"
        )
        val wire = json.encodeToString(SyncOp.serializer(), op)
        assertTrue(wire.contains("\"op_id\""))
        assertTrue(wire.contains("\"base_rev\""))
        assertTrue(wire.contains("\"client_ts\""))
        assertEquals(op, json.decodeFromString(SyncOp.serializer(), wire))

        val infoJson = """{"hub_id":"abc","name":"Hub","version":"1","api":1,"capabilities":["sync"],"ca_sha256":null,"time":"2026-12-17T10:00:00Z"}"""
        val info = json.decodeFromString(HubInfo.serializer(), infoJson)
        assertEquals("abc", info.hubId)
        assertNull(info.caSha256)
    }
}
