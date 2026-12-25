package com.farmos.mobile.data.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.SyncOutboxEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * G26 proof: a failed outbox op with lastError "code: detail" is surfaced in the failed
 * list with the parsed refusal code (never the raw error), and "Try again"
 * (retryFailed) puts that op back to PENDING with lastError cleared.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncStatusRepositoryRetryTest {

    private lateinit var db: FarmDatabase
    private lateinit var repo: SyncStatusRepository
    private lateinit var opId: String

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FarmDatabase::class.java)
            .allowMainThreadQueries().build()
        val tokens = object : TokenStore {
            override suspend fun saveToken(token: String) {}
            override suspend fun loadToken(): String? = null
            override suspend fun clearToken() {}
        }
        repo = SyncStatusRepository(db, PairingRepository(db, tokens))
        db.syncOutboxDao().insert(
            SyncOutboxEntity(
                opId = "op-1", entity = "log", entityId = "3f2a1b9c-1111",
                action = "upsert", payloadJson = "[]", lastError = "invalid_data: invalid id required",
                state = "FAILED", createdAt = 1L
            )
        )
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun failedOpSurfacesTheRefusalCode() = runBlocking {
        val ops = repo.failedOps.first()
        assertEquals(1, ops.size)
        assertEquals("invalid_data", ops[0].code)
        assertEquals("op-1", ops[0].opId)
        assertEquals("log", ops[0].entity)
    }

    @Test
    fun retryFailedPutsTheOpBackToPendingAndClearsLastError() = runBlocking {
        val op = repo.failedOps.first().first()
        repo.retryFailed(op.opId)
        val after = db.syncOutboxDao().getById(op.opId)
        assertEquals("PENDING", after?.state)
        assertNull(after?.lastError)
        assertTrue(db.syncOutboxDao().byState("FAILED").isEmpty())
    }
}
