package dev.nura.app.field.sync.core.sync

import com.google.gson.Gson
import dev.nura.app.field.sync.core.database.TransactionRunner
import dev.nura.app.field.sync.core.database.dao.MenuDao
import dev.nura.app.field.sync.core.database.dao.OrderDao
import dev.nura.app.field.sync.core.database.dao.SyncDao
import dev.nura.app.field.sync.core.database.entity.MenuItemEntity
import dev.nura.app.field.sync.core.database.entity.OrderEntity
import dev.nura.app.field.sync.core.database.entity.ProcessedBatchEntity
import dev.nura.app.field.sync.core.database.entity.RecordMeta
import dev.nura.app.field.sync.core.security.PeerIdentity
import dev.nura.app.field.sync.core.sync.RecordMappers.toEntity
import dev.nura.app.field.sync.core.transport.ProtocolViolationException
import dev.nura.app.field.sync.data.dto.BatchAckPayload
import dev.nura.app.field.sync.data.dto.DataBatchPayload
import dev.nura.app.field.sync.data.local.RecordStamper
import dev.nura.app.field.sync.domain.model.SyncEntityType
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Validates and applies one received batch in a single Room transaction, then returns the
 * acknowledgement. The ack is produced only after the commit, and is stored so a re-delivered
 * batch is acknowledged again without being re-applied.
 *
 * Relaying: whenever a received record changes local content it gets a fresh local change
 * sequence, so it is passed on to the next phone this one links with. That lets the kitchen act
 * as the hub (admin → kitchen → waiters for the menu; waiters → kitchen → admin for orders). The
 * echo back to the sender converges without changing anything, so relaying always settles.
 *
 * Concurrent edits (rare: only the admin edits the menu and only the kitchen moves orders on):
 * - Menu: the later edit wins.
 * - Orders: the revision whose status is further along wins (a delivered order is never
 *   reopened by a stale copy).
 */
@Singleton
class BatchProcessor @Inject constructor(
    private val transaction: TransactionRunner,
    private val menuDao: MenuDao,
    private val orderDao: OrderDao,
    private val syncDao: SyncDao,
    private val stamper: RecordStamper,
    private val gson: Gson,
) {

    suspend fun process(peer: PeerIdentity, transferId: String, batch: DataBatchPayload): BatchAckPayload {
        val batchId = batch.batchId?.takeIf { it.length in 1..64 } ?: throw ProtocolViolationException("missing batch ID")
        val type = SyncEntityType.entries.firstOrNull { it.name == batch.entityType }
            ?: throw ProtocolViolationException("unknown entity type")
        val menuCount = batch.menuItems?.size ?: 0
        val orderCount = batch.orders?.size ?: 0
        val declared = when (type) {
            SyncEntityType.MENU -> menuCount
            SyncEntityType.ORDER -> orderCount
        }
        if (declared == 0 || declared > MAX_BATCH_RECORDS || menuCount + orderCount != declared) {
            throw ProtocolViolationException("batch contents do not match its type or size limit")
        }

        return transaction.run {
            syncDao.findProcessedBatch(batchId)?.let { done ->
                return@run gson.fromJson(done.ackJson, BatchAckPayload::class.java)
            }
            val counter = Counter()
            when (type) {
                SyncEntityType.MENU -> batch.menuItems.orEmpty().forEach { dto ->
                    counter.apply(dto.id) { mergeMenuItem(dto.toEntity()) }
                }
                SyncEntityType.ORDER -> batch.orders.orEmpty().forEach { dto ->
                    counter.apply(dto.id) { mergeOrder(dto.toEntity()) }
                }
            }
            val ack = counter.toAck(batchId)
            syncDao.insertProcessedBatch(
                ProcessedBatchEntity(
                    batchId = batchId,
                    transferId = transferId,
                    senderDeviceId = peer.deviceId,
                    entityType = type,
                    recordCount = declared,
                    ackJson = gson.toJson(ack),
                    processedAt = stamper.now(),
                ),
            )
            ack
        }
    }

    private suspend fun mergeMenuItem(remote: MenuItemEntity): Boolean = merge(
        local = menuDao.findById(remote.id),
        remote = remote,
        meta = { it.meta },
        withMeta = { item, meta -> item.copy(meta = meta) },
        sameContent = { a, b -> a.sameContentAs(b) },
        winner = { local, incoming -> if (local.meta.updatedAt > incoming.meta.updatedAt) local else incoming },
        write = { menuDao.upsert(it) },
    )

    /**
     * The revision merge decides the order's content. Separately, [OrderEntity.adminVersion] is
     * a fact about the Admin phone rather than part of either revision, so the highest value
     * known on either side is kept, and an increase is passed on like any other change.
     */
    private suspend fun mergeOrder(remote: OrderEntity): Boolean {
        val local = orderDao.findById(remote.id)
        val changed = mergeOrderRevision(local, remote)
        val adminHas = maxOf(local?.adminVersion ?: 0, remote.adminVersion)
        val stored = orderDao.findById(remote.id) ?: return changed
        if (stored.adminVersion >= adminHas) return changed
        val meta = if (changed) stored.meta else stored.meta.copy(changeSeq = stamper.nextChangeSeq())
        orderDao.upsert(stored.copy(adminVersion = adminHas, meta = meta))
        return true
    }

    /**
     * Called after an Admin phone acknowledged a batch of orders: it now holds at least these
     * [versions] (order id → version). Orders whose known Admin version rises get a new change
     * sequence, so phones that never link with the Admin learn it too.
     */
    suspend fun recordHeldByAdmin(versions: Map<String, Long>) {
        if (versions.isEmpty()) return
        transaction.run {
            versions.forEach { (id, version) ->
                val order = orderDao.findById(id) ?: return@forEach
                if (order.adminVersion < version) {
                    orderDao.upsert(order.copy(adminVersion = version, meta = order.meta.copy(changeSeq = stamper.nextChangeSeq())))
                }
            }
        }
    }

    private suspend fun mergeOrderRevision(local: OrderEntity?, remote: OrderEntity): Boolean = merge(
        local = local,
        remote = remote,
        meta = { it.meta },
        withMeta = { order, meta -> order.copy(meta = meta) },
        sameContent = { a, b -> a.sameContentAs(b) },
        winner = { local, incoming ->
            when {
                local.status.rank != incoming.status.rank -> if (local.status.rank > incoming.status.rank) local else incoming
                local.meta.updatedAt > incoming.meta.updatedAt -> local
                else -> incoming
            }
        },
        write = { orderDao.upsert(it) },
    )

    /**
     * Applies [remote] using version counters ([RevisionMerge]). Returns true when local content
     * changed (and the record will be relayed), false when it was already known.
     */
    private suspend fun <T> merge(
        local: T?,
        remote: T,
        meta: (T) -> RecordMeta,
        withMeta: (T, RecordMeta) -> T,
        sameContent: (T, T) -> Boolean,
        winner: (local: T, remote: T) -> T,
        write: suspend (T) -> Unit,
    ): Boolean {
        val remoteMeta = meta(remote)
        val localMeta = local?.let(meta)
        return when (RevisionMerge.decide(localMeta?.version, localMeta?.baseVersion ?: 0, remoteMeta.version, remoteMeta.baseVersion)) {
            MergeDecision.INSERT -> {
                write(withMeta(remote, remoteMeta.copy(baseVersion = remoteMeta.version, changeSeq = stamper.nextChangeSeq())))
                true
            }
            MergeDecision.IGNORE -> false
            MergeDecision.ACCEPT -> {
                local!!
                if (sameContent(remote, local)) {
                    write(withMeta(local, converged(localMeta!!, remoteMeta)))
                    false
                } else {
                    write(withMeta(remote, remoteMeta.copy(baseVersion = remoteMeta.version, changeSeq = stamper.nextChangeSeq())))
                    true
                }
            }
            MergeDecision.CONFLICT -> {
                local!!
                if (sameContent(remote, local)) {
                    write(withMeta(local, converged(localMeta!!, remoteMeta)))
                    false
                } else {
                    val chosen = winner(local, remote)
                    val max = maxOf(localMeta!!.version, remoteMeta.version)
                    // A new revision that includes both sides, so every phone converges on it.
                    write(
                        withMeta(
                            chosen,
                            meta(chosen).copy(
                                version = max + 1,
                                baseVersion = max,
                                deviceId = stamper.deviceId(),
                                changeSeq = stamper.nextChangeSeq(),
                            ),
                        ),
                    )
                    true
                }
            }
        }
    }

    /** Same content on both sides: record that both revisions are integrated. Nothing to relay. */
    private fun converged(local: RecordMeta, remote: RecordMeta): RecordMeta {
        val max = maxOf(local.version, remote.version)
        return local.copy(version = max, baseVersion = max)
    }

    private class Counter {
        private var accepted = 0
        private var ignored = 0
        private val rejected = mutableListOf<String>()

        suspend fun apply(recordId: String?, merge: suspend () -> Boolean) {
            try {
                if (merge()) accepted++ else ignored++
            } catch (e: InvalidRecordException) {
                rejected += "${recordId?.take(8) ?: "?"}: ${e.message}"
            }
        }

        fun toAck(batchId: String) = BatchAckPayload(
            batchId = batchId,
            accepted = accepted,
            ignored = ignored,
            conflicts = 0,
            rejected = rejected.size,
            rejectedReasons = rejected.take(MAX_REASONS),
        )
    }

    companion object {
        const val MAX_BATCH_RECORDS = 500
        private const val MAX_REASONS = 20
    }
}
