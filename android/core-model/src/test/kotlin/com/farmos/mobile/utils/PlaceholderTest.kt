package com.farmos.mobile.utils

import java.util.UUID
import app.farmeez.model.uuid5
import app.farmeez.model.wholeFarmAssetId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * G40: hand-worked tests for Placeholder.kt — uuid5 (RFC 4122 UUIDv5 / Python uuid.uuid5)
 * and wholeFarmAssetId. Every expected value is computed by hand in the comment.
 */
class PlaceholderTest {

    // uuid5(NAMESPACE_URL, "farmeez:abc:whole-farm")
    // NAMESPACE_URL = 6ba7b811-9dad-11d1-80b4-00c04fd430c8
    // Computed with Python: uuid.uuid5(UUID("6ba7b811-9dad-11d1-80b4-00c04fd430c8"), "farmeez:abc:whole-farm")
    //   -> 2ccafbb4-2f53-5093-b216-3b644a6aba27
    @Test
    fun uuid5_abc_wholeFarm() {
        val ns = UUID.fromString("6ba7b811-9dad-11d1-80b4-00c04fd430c8")
        val result = uuid5(ns, "farmeez:abc:whole-farm")
        assertEquals("2ccafbb4-2f53-5093-b216-3b644a6aba27", result.toString())
    }

    // uuid5(NAMESPACE_URL, "farmeez:hub-123:whole-farm")
    // Computed with Python: uuid.uuid5(UUID("6ba7b811-9dad-11d1-80b4-00c04fd430c8"), "farmeez:hub-123:whole-farm")
    //   -> c9e37140-c69e-5b1e-a2b1-f2ed74ce2d85
    @Test
    fun uuid5_hub123_wholeFarm() {
        val ns = UUID.fromString("6ba7b811-9dad-11d1-80b4-00c04fd430c8")
        val result = uuid5(ns, "farmeez:hub-123:whole-farm")
        assertEquals("c9e37140-c69e-5b1e-a2b1-f2ed74ce2d85", result.toString())
    }

    // uuid5 is deterministic: same inputs give same output
    @Test
    fun uuid5_isDeterministic() {
        val ns = UUID.fromString("6ba7b811-9dad-11d1-80b4-00c04fd430c8")
        val a = uuid5(ns, "farmeez:test:whole-farm")
        val b = uuid5(ns, "farmeez:test:whole-farm")
        assertEquals(a, b)
    }

    // uuid5 is not nil UUID
    @Test
    fun uuid5_isNotNil() {
        val ns = UUID.fromString("6ba7b811-9dad-11d1-80b4-00c04fd430c8")
        val result = uuid5(ns, "anything")
        assertNotEquals(UUID.fromString("00000000-0000-0000-0000-000000000000"), result)
    }

    // wholeFarmAssetId: uuid5(NAMESPACE_URL, "farmeez:{hubId}:whole-farm").toString()
    // hubId "abc" -> 2ccafbb4-2f53-5093-b216-3b644a6aba27
    @Test
    fun wholeFarmAssetId_abc() {
        assertEquals("2ccafbb4-2f53-5093-b216-3b644a6aba27", wholeFarmAssetId("abc"))
    }

    // hubId "hub-123" -> c9e37140-c69e-5b1e-a2b1-f2ed74ce2d85
    @Test
    fun wholeFarmAssetId_hub123() {
        assertEquals("c9e37140-c69e-5b1e-a2b1-f2ed74ce2d85", wholeFarmAssetId("hub-123"))
    }

    // empty hubId still produces a valid UUID
    @Test
    fun wholeFarmAssetId_emptyHubId() {
        val ns = UUID.fromString("6ba7b811-9dad-11d1-80b4-00c04fd430c8")
        val expected = uuid5(ns, "farmeez::whole-farm").toString()
        assertEquals(expected, wholeFarmAssetId(""))
    }

    // different hubIds give different asset ids
    @Test
    fun wholeFarmAssetId_differentHubIdsDiffer() {
        assertNotEquals(wholeFarmAssetId("hub-a"), wholeFarmAssetId("hub-b"))
    }
}
