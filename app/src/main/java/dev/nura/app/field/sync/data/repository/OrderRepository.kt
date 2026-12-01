package dev.nura.app.field.sync.data.repository

import dev.nura.app.field.sync.core.database.TransactionRunner
import dev.nura.app.field.sync.core.database.dao.OrderDao
import dev.nura.app.field.sync.core.database.entity.OrderEntity
import dev.nura.app.field.sync.core.database.entity.OrderLineEntity
import dev.nura.app.field.sync.core.device.DeviceSettingsRepository
import dev.nura.app.field.sync.core.sync.LocalChanges
import dev.nura.app.field.sync.core.sync.RecordMappers
import dev.nura.app.field.sync.core.util.today
import dev.nura.app.field.sync.data.local.RecordStamper
import dev.nura.app.field.sync.domain.model.Order
import dev.nura.app.field.sync.domain.model.OrderLine
import dev.nura.app.field.sync.domain.model.OrderStatus
import dev.nura.app.field.sync.domain.model.Role
import dev.nura.app.field.sync.domain.model.TableBill
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Orders. Waiters keep one draft per table on their phone and send drafts to the kitchen; the
 * kitchen cooks them; the waiter picks them up and, when the guests leave, closes the table
 * (billing its orders). The Admin only reads.
 */
@Singleton
class OrderRepository @Inject constructor(
    private val orderDao: OrderDao,
    private val transaction: TransactionRunner,
    private val stamper: RecordStamper,
    private val deviceSettings: DeviceSettingsRepository,
    private val localChanges: LocalChanges,
    private val clock: Clock,
) {

    fun today(): Long = clock.today().toEpochDay()

    /** Sent orders of one business day, newest first. */
    fun observeSentOn(day: Long): Flow<List<Order>> = orderDao.observeSentOn(day).map { list -> list.map { it.toDomain() } }

    /** Sent orders whose table has not been closed yet (any day), oldest first. */
    fun observeAtTables(): Flow<List<Order>> = orderDao.observeAtTables().map { list -> list.map { it.toDomain() } }

    suspend fun ordersAtTable(table: Int): List<Order> = orderDao.atTable(table).map { it.toDomain() }

    /** Orders cancelled since [since] (epoch millis), oldest first. */
    fun observeCancelledSince(since: Long): Flow<List<Order>> = orderDao.observeCancelledSince(since).map { list -> list.map { it.toDomain() } }

    fun observeDrafts(): Flow<List<Order>> = orderDao.observeDrafts().map { list -> list.map { it.toDomain() } }

    fun observeBusinessDays(): Flow<List<Long>> = orderDao.observeBusinessDays()

    /** IDs of sent orders the phones with [role] have not confirmed yet. */
    fun observeUnconfirmedBy(role: Role): Flow<Set<String>> = orderDao.observeUnconfirmedBy(role).map { it.toSet() }

    fun observeNotWithAdmin(): Flow<Set<String>> = orderDao.observeNotWithAdmin().map { it.toSet() }

    suspend fun draftForTable(table: Int): Order? = orderDao.findDraftForTable(table)?.toDomain()

    /**
     * Replaces the draft for [table] with [lines]. An empty list removes the draft.
     * Drafts never leave this phone until [sendToKitchen].
     */
    suspend fun saveDraft(table: Int, lines: List<OrderLine>, note: String) {
        val profile = requireRole(Role.WAITER)
        require(table in 1..RecordMappers.MAX_TABLE) { "Pick a table." }
        require(lines.size <= RecordMappers.MAX_LINES) { "An order can have at most ${RecordMappers.MAX_LINES} dishes." }
        val cleanLines = lines.filter { it.quantity > 0 }.map {
            OrderLineEntity(it.menuItemId, it.name, it.unitPriceMinor, it.quantity.coerceAtMost(RecordMappers.MAX_QUANTITY))
        }
        transaction.run {
            val existing = orderDao.findDraftForTable(table)
            if (cleanLines.isEmpty()) {
                existing?.let { orderDao.deleteDraft(it.id) }
                return@run
            }
            val meta = if (existing == null) stamper.created(profile.userName) else stamper.edited(existing.meta, profile.userName)
            orderDao.upsert(
                OrderEntity(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    tableNumber = table,
                    waiterName = profile.userName,
                    waiterDeviceId = profile.deviceId,
                    lines = cleanLines,
                    note = note.trim().take(RecordMappers.MAX_NOTE),
                    status = OrderStatus.DRAFT,
                    businessDay = today(),
                    sentAt = null,
                    statusChangedAt = null,
                    meta = meta,
                ),
            )
        }
    }

    suspend fun discardDraft(id: String) {
        requireRole(Role.WAITER)
        orderDao.deleteDraft(id)
    }

    /** Sends the given drafts (all drafts when [ids] is null). Returns how many were sent. */
    suspend fun sendToKitchen(ids: Set<String>? = null): Int {
        val profile = requireRole(Role.WAITER)
        val now = clock.millis()
        val sent = transaction.run {
            var count = 0
            orderDao.allDrafts().filter { ids == null || it.id in ids }.forEach { draft ->
                orderDao.upsert(
                    draft.copy(
                        status = OrderStatus.WAITING,
                        businessDay = today(),
                        sentAt = now,
                        statusChangedAt = now,
                        meta = stamper.edited(draft.meta, profile.userName),
                    ),
                )
                count++
            }
            count
        }
        if (sent > 0) localChanges.notifyChanged()
        return sent
    }

    /**
     * Moves an order to [status]. Each step belongs to one role ([OrderStatus.movedOnBy]): the
     * kitchen starts and finishes cooking (and may cancel), the waiter picks up ready orders.
     */
    suspend fun updateStatus(id: String, status: OrderStatus) {
        val profile = deviceSettings.requireProfile()
        require(status != OrderStatus.DRAFT && status != OrderStatus.BILLED) { "Use Leave on the table to bill it." }
        transaction.run {
            val order = orderDao.findById(id) ?: throw IllegalArgumentException("This order no longer exists.")
            val cancelling = status == OrderStatus.CANCELLED && order.status.canCancel
            require(status == order.status.next || cancelling) { "This order is already ${order.status.label.lowercase()}." }
            val actor = if (cancelling) Role.KITCHEN else order.status.movedOnBy
            if (profile.role != actor) throw SecurityException("Only a ${actor?.displayName ?: "kitchen"} phone can do this.")
            orderDao.upsert(
                order.copy(
                    status = status,
                    statusChangedAt = clock.millis(),
                    meta = stamper.edited(order.meta, profile.userName),
                ),
            )
        }
        localChanges.notifyChanged()
    }

    /** Waiter: the dishes have been collected from the kitchen and taken to the table. */
    suspend fun pickUp(id: String) = updateStatus(id, OrderStatus.DELIVERED)

    /**
     * Waiter: the guests at [table] are leaving. Bills every served order there, drops any unsent
     * draft and frees the table. Refused while an order is still with the kitchen.
     */
    suspend fun closeTable(table: Int): TableBill {
        val profile = requireRole(Role.WAITER)
        val now = clock.millis()
        val bill = transaction.run {
            val atTable = orderDao.atTable(table)
            val open = atTable.count { it.status.isOpen }
            if (open > 0) {
                throw IllegalStateException(
                    "Table $table still has $open order${if (open == 1) "" else "s"} with the kitchen. Pick ${if (open == 1) "it" else "them"} up first.",
                )
            }
            val bill = TableBill.of(table, atTable.map { it.toDomain() })
            atTable.forEach { order ->
                orderDao.upsert(
                    order.copy(
                        status = OrderStatus.BILLED,
                        statusChangedAt = now,
                        meta = stamper.edited(order.meta, profile.userName),
                    ),
                )
            }
            orderDao.findDraftForTable(table)?.let { orderDao.deleteDraft(it.id) }
            bill
        }
        if (bill.orderCount > 0) localChanges.notifyChanged()
        return bill
    }

    private suspend fun requireRole(role: Role) = deviceSettings.requireProfile().also {
        if (it.role != role) throw SecurityException("Only a ${role.displayName} phone can do this.")
    }
}
