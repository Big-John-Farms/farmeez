package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.farmos.mobile.data.local.entity.SyncOutboxEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncOutboxDao {
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(op: SyncOutboxEntity)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertAll(ops: List<SyncOutboxEntity>)
    @Update suspend fun update(op: SyncOutboxEntity)
    @Query("SELECT * FROM sync_outbox WHERE opId = :opId LIMIT 1") suspend fun getById(opId: String): SyncOutboxEntity?
    @Query("SELECT * FROM sync_outbox WHERE state = :state ORDER BY rowid ASC") suspend fun byState(state: String = "PENDING"): List<SyncOutboxEntity>
    @Query("SELECT * FROM sync_outbox ORDER BY rowid ASC") suspend fun getAll(): List<SyncOutboxEntity>
    @Query("SELECT * FROM sync_outbox WHERE state = 'PENDING' ORDER BY rowid ASC") fun pendingFlow(): Flow<List<SyncOutboxEntity>>
    @Query("SELECT * FROM sync_outbox WHERE entity = :entity AND entityId = :entityId AND state = 'PENDING' ORDER BY rowid ASC") suspend fun pendingFor(entity: String, entityId: String): List<SyncOutboxEntity>
    @Query("SELECT COUNT(*) FROM sync_outbox WHERE state = :state") suspend fun count(state: String = "PENDING"): Int
    @Query("UPDATE sync_outbox SET state = :state, attempts = attempts + 1, lastError = :lastError WHERE opId = :opId") suspend fun mark(opId: String, state: String, lastError: String? = null)
    @Query("UPDATE sync_outbox SET state = :state, lastError = :lastError WHERE opId = :opId") suspend fun setState(opId: String, state: String, lastError: String? = null)
    @Query("UPDATE sync_outbox SET attempts = attempts + 1, lastTriedAt = :now WHERE opId IN (:opIds)") suspend fun markTried(opIds: List<String>, now: Long)
    @Query("UPDATE sync_outbox SET payloadJson = :payloadJson, changedJson = :changedJson WHERE opId = :opId") suspend fun updatePayload(opId: String, payloadJson: String, changedJson: String)
    @Query("DELETE FROM sync_outbox WHERE opId = :opId") suspend fun delete(opId: String)
    @Query("DELETE FROM sync_outbox WHERE state = 'SENT' AND createdAt < :before") suspend fun pruneSent(before: Long)
    @Query("SELECT * FROM sync_outbox WHERE state = 'FAILED' ORDER BY createdAt DESC") suspend fun failed(): List<SyncOutboxEntity>
    @Query("SELECT * FROM sync_outbox WHERE state = 'FAILED' ORDER BY createdAt DESC") fun failedFlow(): Flow<List<SyncOutboxEntity>>
    @Query("SELECT COUNT(*) FROM sync_outbox WHERE state = 'PENDING'") fun pendingCountFlow(): Flow<Int>
    @Query("SELECT COUNT(*) FROM sync_outbox WHERE state = 'FAILED'") fun failedCountFlow(): Flow<Int>
    @Query("UPDATE sync_outbox SET baseRev = :rev WHERE entity = :entity AND entityId = :entityId AND state = 'PENDING'") suspend fun refreshBaseRevs(entity: String, entityId: String, rev: Long)
    @Query("UPDATE sync_outbox SET state = 'PENDING' WHERE state = 'SENT'") suspend fun reopenSent()
    @Query("UPDATE sync_outbox SET baseRev = NULL WHERE state = 'PENDING'") suspend fun clearPendingBaseRevs()
    @Query("DELETE FROM sync_outbox") suspend fun clear()
    @Query("DELETE FROM sync_outbox WHERE state = 'PENDING' AND entity = :entity AND entityId = :entityId") suspend fun deletePendingFor(entity: String, entityId: String)
}
