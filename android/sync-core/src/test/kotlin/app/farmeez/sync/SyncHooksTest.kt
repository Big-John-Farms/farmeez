package app.farmeez.sync

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncHooksTest {

    private class FakeMapper(override val entity: String) : SyncEntityMapper {
        var applied: JsonElement? = null
        override suspend fun toServerPayload(entityId: String): JsonElement = JsonNull
        override suspend fun applyFromServer(data: JsonElement) {
            applied = data
        }
    }

    @Test
    fun `mapper selection by entity`() {
        val mappers = setOf(FakeMapper("asset"), FakeMapper("log"))
        assertEquals("asset", mappers.forEntity("asset")?.entity)
        assertNull(mappers.forEntity("task"))
        assertNull(emptySet<SyncEntityMapper>().forEntity("asset"))
    }

    @Test
    fun `write hook receives events`() = runTest {
        val seen = mutableListOf<WriteEvent>()
        val hook = WriteHook { event -> seen.add(event) }
        hook.onWrite(WriteEvent(entity = "asset", entityId = "id-1", action = "upsert", changed = listOf("name")))
        assertEquals(1, seen.size)
        assertTrue(seen.single().changed == listOf("name"))
    }
}
