package dev.nura.app.field.sync.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import dev.nura.app.field.sync.core.database.entity.ChangeSequenceEntity
import dev.nura.app.field.sync.core.database.entity.ProcessedBatchEntity
import dev.nura.app.field.sync.core.database.entity.SyncStateEntity
import dev.nura.app.field.sync.core.database.entity.TrustedDeviceEntity
import dev.nura.app.field.sync.domain.model.SyncEntityType
import kotlinx.coroutines.flow.Flow

/** Trusted devices, sync cursors and idempotency records. */
@Dao
abstract class SyncDao {

    // region Change sequence

    @Query("SELECT value FROM change_sequence WHERE id = 0")
    abstract suspend fun currentChangeSeq(): Long?

    @Upsert
    protected abstract suspend fun upsertChangeSeq(sequence: ChangeSequenceEntity)

    /** Allocates the next change sequence. Call inside the transaction that writes the record. */
    @Transaction
    open suspend fun nextChangeSeq(): Long {
        val next = (currentChangeSeq() ?: 0L) + 1
        upsertChangeSeq(ChangeSequenceEntity(value = next))
        return next
    }

    // endregion

    // region Trusted devices

    @Query("SELECT * FROM devices ORDER BY displayName COLLATE NOCASE")
    abstract fun observeDevices(): Flow<List<TrustedDeviceEntity>>

    @Query("SELECT * FROM devices WHERE deviceId = :deviceId")
    abstract suspend fun findDevice(deviceId: String): TrustedDeviceEntity?

    @Upsert
    abstract suspend fun upsertDevice(device: TrustedDeviceEntity)

    @Query("DELETE FROM devices WHERE deviceId = :deviceId")
    abstract suspend fun deleteDevice(deviceId: String)

    @Query("DELETE FROM sync_state WHERE peerDeviceId = :deviceId")
    abstract suspend fun deleteSyncStates(deviceId: String)

    @Query("UPDATE devices SET lastSyncAt = :at WHERE deviceId = :deviceId")
    abstract suspend fun markDeviceSynced(deviceId: String, at: Long)

    // endregion

    // region Sync cursors

    @Query("SELECT lastAckedSeq FROM sync_state WHERE peerDeviceId = :peerDeviceId AND entityType = :type")
    abstract suspend fun cursor(peerDeviceId: String, type: SyncEntityType): Long?

    @Upsert
    abstract suspend fun upsertSyncState(state: SyncStateEntity)

    // endregion

    // region Idempotency

    @Query("SELECT * FROM processed_batches WHERE batchId = :batchId")
    abstract suspend fun findProcessedBatch(batchId: String): ProcessedBatchEntity?

    @Insert
    abstract suspend fun insertProcessedBatch(batch: ProcessedBatchEntity)

    // endregion
}
