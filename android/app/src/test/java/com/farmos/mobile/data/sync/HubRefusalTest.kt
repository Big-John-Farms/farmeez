package com.farmos.mobile.data.sync

import com.farmos.mobile.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * G26 proof: the refusal catalog covers EVERY code the Hub sync service sends, every code
 * has its own plain-word sentence, and an unknown code falls back to one generic sentence.
 * The codes were read from the Hub's services/sync.py on 2026-12-23 (SyncReject(...) codes
 * plus the {"code": ...} error payloads: code_reassigned, conflict, error).
 */
class HubRefusalTest {

    @Test
    fun codesMatchTheHubSyncService() {
        assertEquals(
            listOf(
                "already_done", "already_resolved", "cancelled", "deleted", "forbidden",
                "invalid_data", "invalid_op", "not_found", "unknown_action", "unknown_entity",
                "unknown_ref", "code_reassigned", "conflict", "error",
                "hold_shorter", "hold_released", "asset_mismatch", "day_mismatch", "period_closed"
            ),
            HubRefusal.CODES
        )
    }

    @Test
    fun parseCodeReadsTheCodeBeforeTheColon() {
        assertEquals("invalid_data", HubRefusal.parseCode("invalid_data: invalid id required"))
        assertEquals("unknown_ref", HubRefusal.parseCode("unknown_ref: unknown asset 12"))
        assertEquals("error", HubRefusal.parseCode("error"))
        // Every catalog code round-trips through its own lastError form.
        HubRefusal.CODES.forEach { code ->
            assertEquals(code, HubRefusal.parseCode("$code: some detail from the Hub"))
        }
    }

    @Test
    fun parseCodeReturnsNullForUnknownOrMissingErrors() {
        assertEquals(null, HubRefusal.parseCode(null))
        assertEquals(null, HubRefusal.parseCode(""))
        assertEquals(null, HubRefusal.parseCode("rejected"))
        assertEquals(null, HubRefusal.parseCode("brand_new_code: some future Hub refusal"))
        assertEquals("period_closed", HubRefusal.parseCode("period_closed: pay period is closed"))
        assertEquals("hold_shorter", HubRefusal.parseCode("hold_shorter: a phone cannot shorten a hold"))
    }

    @Test
    fun everyCodeHasItsOwnSentenceAndUnknownCodesShareTheFallback() {
        val fallback = HubRefusal.sentenceRes(null)
        assertEquals(R.string.refusal_unknown, fallback)
        HubRefusal.CODES.forEach { code ->
            val res = HubRefusal.sentenceRes(code)
            assertNotEquals("code $code needs its own sentence", fallback, res)
        }
        // New Hub codes fall back to one generic sentence, never a raw code.
        assertEquals(fallback, HubRefusal.sentenceRes("brand_new_code"))
    }
}
