package dev.nura.app.field.sync.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import dev.nura.app.field.sync.domain.model.Role
import dev.nura.app.field.sync.domain.model.SyncEntityType
import dev.nura.app.field.sync.domain.model.SyncStatus
import dev.nura.app.field.sync.domain.model.TrustStatus
import dev.nura.app.field.sync.domain.model.TrustedDevice

/**
 * A paired peer. [wrappedSecret] is the pairing secret encrypted with a non-exportable
 * Android Keystore key; the plain secret never touches the database.
 */
@Entity(tableName = "devices")
data class TrustedDeviceEntity(
    @PrimaryKey val deviceId: String,
    val displayName: String,
    val role: Role,
    val status: TrustStatus,
    val wrappedSecret: String,
    val pairedAt: Long,
    val lastSyncAt: Long?,
)

fun TrustedDeviceEntity.toDomain() = TrustedDevice(
    deviceId = deviceId,
    displayName = displayName,
    role = role,
    status = status,
    pairedAt = pairedAt,
    lastSyncAt = lastSyncAt,
)

/** Per-peer, per-stream cursor: every local change with `changeSeq <= lastAckedSeq` was committed by the peer. */
@Entity(tableName = "sync_state", primaryKeys = ["peerDeviceId", "entityType"])
data class SyncStateEntity(
    val peerDeviceId: String,
    val entityType: SyncEntityType,
    val lastAckedSeq: Long,
    val status: SyncStatus,
    val updatedAt: Long,
)

/** Batches already committed, so a re-delivered batch is acknowledged without being applied twice. */
@Entity(tableName = "processed_batches")
data class ProcessedBatchEntity(
    @PrimaryKey val batchId: String,
    val transferId: String,
    val senderDeviceId: String,
    val entityType: SyncEntityType,
    val recordCount: Int,
    val ackJson: String,
    val processedAt: Long,
)

/** Single-row counter backing [RecordMeta.changeSeq]. */
@Entity(tableName = "change_sequence")
data class ChangeSequenceEntity(
    @PrimaryKey val id: Int = 0,
    val value: Long,
)
