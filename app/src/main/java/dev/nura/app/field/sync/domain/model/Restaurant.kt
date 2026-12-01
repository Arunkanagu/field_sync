package dev.nura.app.field.sync.domain.model

/** A dish on the menu. Prices are in minor units (paise / cents) so totals never drift. */
data class MenuItem(
    val id: String,
    val name: String,
    val category: String,
    val priceMinor: Long,
    /** Discount applied to [priceMinor], 0–90 %. */
    val offerPercent: Int,
    val isAvailable: Boolean,
) {
    val hasOffer: Boolean get() = offerPercent > 0

    /** What the guest pays for one portion after the offer. */
    val finalPriceMinor: Long get() = priceAfterOffer(priceMinor, offerPercent)

    companion object {
        const val MAX_OFFER_PERCENT = 90

        fun priceAfterOffer(priceMinor: Long, offerPercent: Int): Long =
            priceMinor * (100 - offerPercent.coerceIn(0, MAX_OFFER_PERCENT)) / 100
    }
}

/**
 * Lifecycle of an order. A waiter builds a [DRAFT] that stays on the phone; sending it to the
 * kitchen makes it [WAITING]. The kitchen moves it to [PREPARING] and [READY]; the waiter then
 * picks it up ([DELIVERED]) and, when the guests leave, closes the table ([BILLED]).
 *
 * [rank] orders the states: when two phones changed the same order independently, the
 * revision that is further along wins.
 */
enum class OrderStatus(val label: String, val rank: Int) {
    DRAFT("Not sent", -1),
    WAITING("Waiting", 0),
    PREPARING("Preparing", 1),
    READY("Ready to pick up", 2),
    DELIVERED("Served", 3),
    CANCELLED("Cancelled", 3),
    BILLED("Billed", 4),
    ;

    /** Still with the kitchen, or cooked and waiting for the waiter to pick it up. */
    val isOpen: Boolean get() = this == WAITING || this == PREPARING || this == READY

    /** Keeps its table occupied: sent, not cancelled, and the guests have not left yet. */
    val occupiesTable: Boolean get() = isOpen || this == DELIVERED

    /** The next step, if any. */
    val next: OrderStatus?
        get() = when (this) {
            WAITING -> PREPARING
            PREPARING -> READY
            READY -> DELIVERED
            DELIVERED -> BILLED
            else -> null
        }

    /** Which phone takes the order to [next]: the kitchen cooks, the waiter serves and bills. */
    val movedOnBy: Role?
        get() = when (this) {
            WAITING, PREPARING -> Role.KITCHEN
            READY, DELIVERED -> Role.WAITER
            else -> null
        }

    val canCancel: Boolean get() = this == WAITING || this == PREPARING
}

data class OrderLine(
    val menuItemId: String,
    val name: String,
    /** Unit price after the offer, frozen when the order is taken. */
    val unitPriceMinor: Long,
    val quantity: Int,
) {
    val totalMinor: Long get() = unitPriceMinor * quantity
}

data class Order(
    val id: String,
    val tableNumber: Int,
    val waiterName: String,
    val waiterDeviceId: String,
    val lines: List<OrderLine>,
    val note: String,
    val status: OrderStatus,
    /** Local calendar day (epoch day) the order was sent; reports group by it. */
    val businessDay: Long,
    val createdAt: Long,
    val sentAt: Long?,
    val statusChangedAt: Long?,
    val updatedBy: String,
) {
    val totalMinor: Long get() = lines.sumOf { it.totalMinor }
    val itemCount: Int get() = lines.sumOf { it.quantity }

    /** Counts toward revenue: sent and not cancelled. */
    val isBillable: Boolean get() = status != OrderStatus.DRAFT && status != OrderStatus.CANCELLED
}

/** One line of a table's bill: the same dish at the same price, summed over the table's orders. */
data class BillLine(val name: String, val unitPriceMinor: Long, val quantity: Int) {
    val totalMinor: Long get() = unitPriceMinor * quantity
}

/** What a table owes for everything served since the guests sat down. */
data class TableBill(val table: Int, val lines: List<BillLine>, val orderCount: Int) {
    val totalMinor: Long get() = lines.sumOf { it.totalMinor }
    val itemCount: Int get() = lines.sumOf { it.quantity }

    companion object {
        /** Bills [orders] (cancelled and unsent ones are skipped), dishes in the order first taken. */
        fun of(table: Int, orders: List<Order>): TableBill {
            val billed = orders.filter { it.status.occupiesTable || it.status == OrderStatus.BILLED }
            val lines = LinkedHashMap<Pair<String, Long>, Int>()
            billed.sortedBy { it.sentAt ?: it.createdAt }.flatMap { it.lines }.forEach { line ->
                val key = line.name to line.unitPriceMinor
                lines[key] = (lines[key] ?: 0) + line.quantity
            }
            return TableBill(table, lines.map { (k, qty) -> BillLine(k.first, k.second, qty) }, billed.size)
        }
    }
}
