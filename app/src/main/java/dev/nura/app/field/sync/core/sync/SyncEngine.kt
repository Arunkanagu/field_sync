package dev.nura.app.field.sync.core.sync

import dev.nura.app.field.sync.core.security.HandshakeResult
import dev.nura.app.field.sync.core.security.LocalIdentity
import dev.nura.app.field.sync.core.transport.MessageChannel
import dev.nura.app.field.sync.core.transport.ProtocolViolationException
import dev.nura.app.field.sync.core.transport.RemoteAbortException
import dev.nura.app.field.sync.data.dto.MessageType
import dev.nura.app.field.sync.data.dto.SyncRequestPayload
import dev.nura.app.field.sync.data.dto.TransferCompletePayload
import dev.nura.app.field.sync.domain.model.Role
import dev.nura.app.field.sync.domain.model.SyncEntityType
import dev.nura.app.field.sync.domain.model.SyncPolicy
import javax.inject.Inject
import javax.inject.Singleton

data class TransferStats(
    val sent: Int = 0,
    val received: Int = 0,
    val rejected: Int = 0,
    val rejectedReasons: List<String> = emptyList(),
) {
    operator fun plus(other: TransferStats) = TransferStats(
        sent = sent + other.sent,
        received = received + other.received,
        rejected = rejected + other.rejected,
        rejectedReasons = (rejectedReasons + other.rejectedReasons).takeLast(10),
    )
}

/**
 * Exchanges data over an authenticated, encrypted [MessageChannel]. Both directions run in one
 * connection: the client sends first, then the server. Each direction is stop-and-wait:
 *
 * ```
 * sender: SYNC_REQUEST(types) → receiver: SYNC_ACCEPT(types it accepts)
 * sender: DATA_BATCH → receiver commits → BATCH_ACK → sender advances its cursor … repeat
 * sender: TRANSFER_COMPLETE
 * ```
 * Finally the client sends SESSION_CLOSE so the server knows every byte arrived.
 * What each side offers and accepts follows [SyncPolicy] and the two phones' roles.
 */
@Singleton
class SyncEngine @Inject constructor(
    private val batchBuilder: BatchBuilder,
    private val batchProcessor: BatchProcessor,
) {

    suspend fun exchange(
        channel: MessageChannel,
        handshake: HandshakeResult,
        local: LocalIdentity,
        isClient: Boolean,
    ): TransferStats {
        var stats = TransferStats()
        if (isClient) {
            stats += sendPhase(channel, handshake, local)
            stats += receivePhase(channel, handshake, local)
            channel.send(channel.message(MessageType.SESSION_CLOSE))
        } else {
            stats += receivePhase(channel, handshake, local)
            stats += sendPhase(channel, handshake, local)
            channel.expect(MessageType.SESSION_CLOSE)
        }
        return stats
    }

    private suspend fun sendPhase(channel: MessageChannel, handshake: HandshakeResult, local: LocalIdentity): TransferStats {
        var stats = TransferStats()
        val peerId = handshake.peer.deviceId
        val offered = SyncEntityType.entries.filter { SyncPolicy.canSend(local.role, handshake.peer.role, it) }
        channel.send(channel.message(MessageType.SYNC_REQUEST).copy(sync = SyncRequestPayload(offered.map { it.name })))
        val acceptedNames = channel.expect(MessageType.SYNC_ACCEPT).sync?.entityTypes.orEmpty()
        val accepted = offered.filter { it.name in acceptedNames }

        var batches = 0
        var records = 0
        for (type in accepted) {
            batchBuilder.markStarted(peerId, type)
            var success = false
            try {
                while (true) {
                    val batch = batchBuilder.nextBatch(local.deviceId, peerId, type) ?: break
                    channel.send(channel.message(MessageType.DATA_BATCH).copy(batch = batch.payload))
                    val ack = channel.expect(MessageType.BATCH_ACK).ack
                    if (ack == null || ack.batchId != batch.payload.batchId) {
                        throw ProtocolViolationException("acknowledgement for the wrong batch")
                    }
                    // Only now, after the receiver committed, are these records considered delivered.
                    batchBuilder.acknowledge(peerId, type, batch.lastSeq)
                    if (type == SyncEntityType.ORDER && handshake.peer.role == Role.ADMIN) {
                        batchProcessor.recordHeldByAdmin(batch.orderVersions)
                    }
                    batches++
                    records += batch.recordCount
                    stats += TransferStats(
                        sent = ack.accepted ?: 0,
                        rejected = ack.rejected ?: 0,
                        rejectedReasons = ack.rejectedReasons.orEmpty().map { "Sent ${type.displayName}: $it" },
                    )
                }
                success = true
            } finally {
                batchBuilder.markFinished(peerId, type, success)
            }
        }
        channel.send(channel.message(MessageType.TRANSFER_COMPLETE).copy(complete = TransferCompletePayload(batches, records)))
        return stats
    }

    private suspend fun receivePhase(channel: MessageChannel, handshake: HandshakeResult, local: LocalIdentity): TransferStats {
        var stats = TransferStats()
        val offered = channel.expect(MessageType.SYNC_REQUEST).sync?.entityTypes.orEmpty()
            .mapNotNull { name -> SyncEntityType.entries.firstOrNull { it.name == name } }
        val accepted = offered.filter { SyncPolicy.canReceive(local.role, it) }
        channel.send(channel.message(MessageType.SYNC_ACCEPT).copy(sync = SyncRequestPayload(accepted.map { it.name })))

        while (true) {
            val message = channel.receive()
            when (message.messageType) {
                MessageType.DATA_BATCH -> {
                    val batch = message.batch ?: throw ProtocolViolationException("DATA_BATCH without payload")
                    if (accepted.none { it.name == batch.entityType }) {
                        throw ProtocolViolationException("batch of a type that was not accepted")
                    }
                    val ack = batchProcessor.process(handshake.peer, handshake.transferId, batch)
                    channel.send(channel.message(MessageType.BATCH_ACK).copy(ack = ack))
                    stats += TransferStats(
                        received = ack.accepted ?: 0,
                        rejected = ack.rejected ?: 0,
                        rejectedReasons = ack.rejectedReasons.orEmpty().map { "Received: $it" },
                    )
                }
                MessageType.TRANSFER_COMPLETE -> return stats
                MessageType.CANCEL -> throw RemoteAbortException("The other device cancelled the transfer.")
                MessageType.TRANSFER_ERROR -> throw RemoteAbortException(
                    "The other device reported an error: ${message.error?.message ?: "unknown error"}",
                )
                else -> throw ProtocolViolationException("unexpected ${message.messageType} while receiving")
            }
        }
    }
}
