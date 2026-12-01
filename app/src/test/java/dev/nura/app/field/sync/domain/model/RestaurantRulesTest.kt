package dev.nura.app.field.sync.domain.model

import dev.nura.app.field.sync.core.sync.InvalidRecordException
import dev.nura.app.field.sync.core.sync.RecordMappers.toDto
import dev.nura.app.field.sync.core.sync.RecordMappers.toEntity
import dev.nura.app.field.sync.core.database.entity.OrderEntity
import dev.nura.app.field.sync.core.database.entity.OrderLineEntity
import dev.nura.app.field.sync.core.database.entity.RecordMeta
import dev.nura.app.field.sync.core.device.DeviceSettingsRepository
import dev.nura.app.field.sync.core.util.minorToInput
import dev.nura.app.field.sync.core.util.parseMoney
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class RestaurantRulesTest {

    private fun meta() = RecordMeta(1, 2, "Priya", "Priya", UUID.randomUUID().toString(), 3, 0, false, changeSeq = 42)

    private fun order(status: OrderStatus = OrderStatus.WAITING, lines: List<OrderLineEntity> = listOf(line(2, 15000))) = OrderEntity(
        id = UUID.randomUUID().toString(),
        tableNumber = 4,
        waiterName = "Priya",
        waiterDeviceId = UUID.randomUUID().toString(),
        lines = lines,
        note = "less spicy",
        status = status,
        businessDay = 20_000,
        sentAt = 10,
        statusChangedAt = 10,
        meta = meta(),
    )

    private fun line(qty: Int, price: Long) = OrderLineEntity(UUID.randomUUID().toString(), "Paneer Tikka", price, qty)

    @Test
    fun `order survives the wire round trip except the device-local change sequence`() {
        val original = order()
        val received = original.toDto().toEntity()
        assertEquals(original.copy(meta = original.meta.copy(changeSeq = 0)), received)
    }

    @Test(expected = InvalidRecordException::class)
    fun `drafts are never accepted from another phone`() {
        order(status = OrderStatus.DRAFT).toDto().toEntity()
    }

    @Test(expected = InvalidRecordException::class)
    fun `an order without dishes is rejected`() {
        order(lines = emptyList()).toDto().toEntity()
    }

    @Test(expected = InvalidRecordException::class)
    fun `absurd quantities are rejected`() {
        order(lines = listOf(line(500, 100))).toDto().toEntity()
    }

    @Test
    fun `admin is the only source of the menu and only collects orders`() {
        assertFalse(SyncPolicy.canReceive(Role.ADMIN, SyncEntityType.MENU))
        assertTrue(SyncPolicy.canReceive(Role.ADMIN, SyncEntityType.ORDER))
        assertFalse(SyncPolicy.canSend(Role.ADMIN, Role.KITCHEN, SyncEntityType.ORDER))
        // The kitchen relays the menu on to waiters, but never back to the Admin.
        assertTrue(SyncPolicy.canSend(Role.KITCHEN, Role.WAITER, SyncEntityType.MENU))
        assertFalse(SyncPolicy.canSend(Role.KITCHEN, Role.ADMIN, SyncEntityType.MENU))
        assertTrue(SyncPolicy.canSend(Role.WAITER, Role.KITCHEN, SyncEntityType.ORDER))
        assertTrue(SyncPolicy.canSend(Role.KITCHEN, Role.WAITER, SyncEntityType.ORDER))
    }

    @Test
    fun `offer is applied to the price and capped`() {
        assertEquals(9000L, MenuItem.priceAfterOffer(10000, 10))
        assertEquals(1000L, MenuItem.priceAfterOffer(10000, 95))
        assertEquals(10000L, MenuItem.priceAfterOffer(10000, 0))
    }

    @Test
    fun `steps move forward only, kitchen cooks and the waiter serves and bills`() {
        assertEquals(OrderStatus.PREPARING, OrderStatus.WAITING.next)
        assertEquals(OrderStatus.READY, OrderStatus.PREPARING.next)
        assertEquals(OrderStatus.DELIVERED, OrderStatus.READY.next)
        assertEquals(OrderStatus.BILLED, OrderStatus.DELIVERED.next)
        assertNull(OrderStatus.BILLED.next)
        assertEquals(Role.KITCHEN, OrderStatus.WAITING.movedOnBy)
        assertEquals(Role.KITCHEN, OrderStatus.PREPARING.movedOnBy)
        assertEquals(Role.WAITER, OrderStatus.READY.movedOnBy)
        assertEquals(Role.WAITER, OrderStatus.DELIVERED.movedOnBy)
        assertFalse(OrderStatus.READY.canCancel)
        assertTrue(OrderStatus.PREPARING.rank > OrderStatus.WAITING.rank)
        // A billed order is never reopened by a stale "served" copy from another phone.
        assertTrue(OrderStatus.BILLED.rank > OrderStatus.DELIVERED.rank)
    }

    @Test
    fun `a table stays occupied until it is billed`() {
        assertTrue(OrderStatus.READY.occupiesTable)
        assertTrue(OrderStatus.DELIVERED.occupiesTable)
        assertFalse(OrderStatus.BILLED.occupiesTable)
        assertFalse(OrderStatus.CANCELLED.occupiesTable)
        assertFalse(OrderStatus.DRAFT.occupiesTable)
    }

    @Test
    fun `table bill sums the same dish across orders and skips cancelled ones`() {
        val dish = line(2, 15000)
        val first = order(OrderStatus.DELIVERED, listOf(dish)).toDomain()
        val second = order(OrderStatus.DELIVERED, listOf(dish.copy(quantity = 1), line(1, 5000))).toDomain()
        val cancelled = order(OrderStatus.CANCELLED, listOf(line(4, 9900))).toDomain()
        val bill = TableBill.of(4, listOf(first, second, cancelled))
        assertEquals(2, bill.orderCount)
        assertEquals(2, bill.lines.size)
        assertEquals(3, bill.lines.first().quantity)
        assertEquals(45000L + 5000L, bill.totalMinor)
        assertEquals(4, bill.itemCount)
    }

    @Test
    fun `billed orders count as served takings in the day summary`() {
        val summary = DaySummary.of(listOf(order(OrderStatus.BILLED).toDomain(), order(OrderStatus.DELIVERED).toDomain()))
        assertEquals(2, summary.delivered)
        assertEquals(60000L, summary.revenueMinor)
        assertEquals(0, summary.open)
    }

    @Test
    fun `billed status survives the wire`() {
        val billed = order(OrderStatus.BILLED)
        assertEquals(OrderStatus.BILLED, billed.toDto().toEntity().status)
    }

    @Test
    fun `money input is parsed into minor units`() {
        assertEquals(12050L, parseMoney("120.5"))
        assertEquals(12050L, parseMoney("120,50"))
        assertEquals(12000L, parseMoney(" 120 "))
        assertNull(parseMoney("abc"))
        assertNull(parseMoney("-5"))
        assertEquals("120.5", minorToInput(12050))
        assertEquals("120", minorToInput(12000))
    }

    @Test
    fun `day summary ignores cancelled orders for takings`() {
        val delivered = order(OrderStatus.DELIVERED).toDomain()
        val cancelled = order(OrderStatus.CANCELLED).toDomain()
        val open = order(OrderStatus.PREPARING, listOf(line(1, 5000))).toDomain()
        val summary = DaySummary.of(listOf(delivered, cancelled, open))
        assertEquals(3, summary.orders)
        assertEquals(30000L + 5000L, summary.revenueMinor)
        assertEquals(1, summary.cancelled)
        assertEquals(1, summary.open)
        assertEquals(3, summary.itemsSold)
        assertEquals(35000L / 2, summary.averageOrderMinor)
    }

    @Test
    fun `average order rounds to the nearest paisa`() {
        // ₹676.50 + ₹50 + ₹90 = ₹816.50 over three orders: ₹272.1666… shows as ₹272.17.
        val orders = listOf(
            order(OrderStatus.BILLED, listOf(line(1, 67650))).toDomain(),
            order(OrderStatus.BILLED, listOf(line(1, 5000))).toDomain(),
            order(OrderStatus.WAITING, listOf(line(1, 9000))).toDomain(),
        )
        assertEquals(27217L, DaySummary.of(orders).averageOrderMinor)
        // Exact halves round up; no orders means no average.
        assertEquals(2L, DaySummary.of(listOf(order(lines = listOf(line(1, 1))).toDomain(), order(lines = listOf(line(1, 2))).toDomain())).averageOrderMinor)
        assertEquals(0L, DaySummary.of(emptyList()).averageOrderMinor)
    }

    @Test
    fun `device code is short, stable and derived from the device ID`() {
        val id = "7f3a9c12-0000-4000-8000-000000000000"
        assertEquals("TS-7F3A9C", DeviceSettingsRepository.deviceCodeFor(id))
        assertEquals(DeviceSettingsRepository.deviceCodeFor(id), DeviceSettingsRepository.deviceCodeFor(id))
    }
}
