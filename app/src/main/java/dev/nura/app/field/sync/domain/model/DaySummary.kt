package dev.nura.app.field.sync.domain.model

data class DishSales(val name: String, val quantity: Int, val revenueMinor: Long)

data class WaiterSales(val name: String, val orders: Int, val revenueMinor: Long)

/** End-of-day figures for one business day. Cancelled orders are counted but earn nothing. */
data class DaySummary(
    val orders: Int,
    val revenueMinor: Long,
    val delivered: Int,
    val cancelled: Int,
    val open: Int,
    val itemsSold: Int,
    val topDishes: List<DishSales>,
    val byWaiter: List<WaiterSales>,
) {
    /** Rounded to the nearest minor unit (₹816.50 / 3 = ₹272.17, not ₹272.16). */
    val averageOrderMinor: Long get() {
        val billable = orders - cancelled
        return if (billable > 0) (revenueMinor + billable / 2) / billable else 0
    }

    companion object {
        fun of(orders: List<Order>): DaySummary {
            val sent = orders.filter { it.status != OrderStatus.DRAFT }
            val billable = sent.filter { it.isBillable }
            val dishes = billable.flatMap { it.lines }
                .groupBy { it.name }
                .map { (name, lines) -> DishSales(name, lines.sumOf { it.quantity }, lines.sumOf { it.totalMinor }) }
                .sortedWith(compareByDescending<DishSales> { it.quantity }.thenByDescending { it.revenueMinor })
            val waiters = sent.groupBy { it.waiterName }
                .map { (name, list) -> WaiterSales(name, list.size, list.filter { it.isBillable }.sumOf { it.totalMinor }) }
                .sortedByDescending { it.revenueMinor }
            return DaySummary(
                orders = sent.size,
                revenueMinor = billable.sumOf { it.totalMinor },
                delivered = sent.count { it.status == OrderStatus.DELIVERED || it.status == OrderStatus.BILLED },
                cancelled = sent.count { it.status == OrderStatus.CANCELLED },
                open = sent.count { it.status.isOpen },
                itemsSold = billable.sumOf { it.itemCount },
                topDishes = dishes,
                byWaiter = waiters,
            )
        }
    }
}
