package app.farmeez.sync

import org.junit.Assert.assertEquals
import org.junit.Test

class SyncCoalescerTest {
    private fun op(
        id: String, entity: String = "asset", entityId: String = "a1",
        action: String = "upsert", payload: String = "{}", changed: List<String> = emptyList(),
        baseRev: Long? = null, createdAt: Long = 0, attempts: Int = 0
    ) = PendingSyncOp(id, entity, entityId, action, payload, changed, baseRev, createdAt, attempts)

    @Test
    fun `merges upsert ops for same record keeping oldest id and baseRev`() {
        val out = coalescePendingOps(
            listOf(
                op("op1", payload = "{\"v\":1}", changed = listOf("name"), baseRev = 3, createdAt = 10),
                op("op2", payload = "{\"v\":2}", changed = listOf("name", "notes"), baseRev = 4, createdAt = 20),
                op("op3", entityId = "a2", payload = "{\"v\":9}", changed = listOf("name"))
            )
        )
        assertEquals(2, out.size)
        assertEquals("op1", out[0].opId)
        assertEquals("{\"v\":2}", out[0].payloadJson)
        assertEquals(listOf("name", "notes"), out[0].changed)
        assertEquals(3L, out[0].baseRev)
        assertEquals("op3", out[1].opId)
    }

    @Test
    fun `never merges across complete cancel archive or log_supersede`() {
        val actions = listOf("complete", "cancel", "archive")
        for (barrier in actions) {
            val out = coalescePendingOps(
                listOf(
                    op("op1", entity = "task", action = "upsert", payload = "{\"v\":1}"),
                    op("op2", entity = "task", action = barrier, payload = "{\"v\":2}"),
                    op("op3", entity = "task", action = "upsert", payload = "{\"v\":3}")
                )
            )
            assertEquals("barrier $barrier must keep 3 ops", 3, out.size)
            assertEquals(listOf("op1", "op2", "op3"), out.map { it.opId })
        }
        val supersede = coalescePendingOps(
            listOf(
                op("l1", entity = "log", action = "upsert"),
                op("l2", entity = "log_supersede", action = "upsert"),
                op("l3", entity = "log", action = "upsert")
            )
        )
        assertEquals(listOf("l1", "l2", "l3"), supersede.map { it.opId })
    }

    @Test
    fun `never merges a new edit into a tried op`() {
        val out = coalescePendingOps(
            listOf(
                op("op1", payload = "{\"v\":1}", changed = listOf("name"), attempts = 1),
                op("op2", payload = "{\"v\":2}", changed = listOf("name"), attempts = 0),
                op("op3", payload = "{\"v\":3}", changed = listOf("notes"), attempts = 0)
            )
        )
        assertEquals(2, out.size)
        assertEquals("op1", out[0].opId)
        assertEquals("op2", out[1].opId)
        assertEquals(listOf("op2", "op3"), out[1].sourceOpIds)
        assertEquals("{\"v\":3}", out[1].payloadJson)
        assertEquals(listOf("name", "notes"), out[1].changed)
    }

    @Test
    fun `changedJson encodes list`() {
        assertEquals("[\"name\",\"notes\"]", changedJson(listOf("name", "notes")))
    }
}
