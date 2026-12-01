package dev.nura.app.field.sync.core.notify

import android.content.Context
import androidx.annotation.DrawableRes
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.nura.app.field.sync.R
import dev.nura.app.field.sync.core.device.DeviceSettingsRepository
import dev.nura.app.field.sync.data.repository.OrderRepository
import dev.nura.app.field.sync.domain.model.Order
import dev.nura.app.field.sync.domain.model.OrderStatus
import dev.nura.app.field.sync.domain.model.Role
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.Clock
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Heads-up notifications (sound + vibration) for what needs a person's attention now:
 * - waiter: the kitchen marked one of this waiter's orders ready (removed once picked up);
 * - waiter: the kitchen cancelled one of this waiter's orders;
 * - kitchen: a new order arrived (removed once the kitchen starts it or it is cancelled).
 *
 * They work while the screen is off because the device link keeps the process in the foreground.
 * Orders already present when the app starts never alert.
 */
@Singleton
class OrderAlerts @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val orders: OrderRepository,
    private val deviceSettings: DeviceSettingsRepository,
    private val clock: Clock,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch { watchOpenOrders() }
        scope.launch { watchCancellations() }
    }

    /** Alerts that last while an order waits for someone: ready (waiter) and new (kitchen). */
    private suspend fun watchOpenOrders() {
        // Notification ID → what it shows. Null until the first load, which never alerts.
        var known: Map<Int, Alert>? = null
        combine(deviceSettings.profile, orders.observeAtTables()) { profile, all ->
            when (profile?.role) {
                Role.WAITER -> readyAlerts(all.filter { it.status == OrderStatus.READY && it.waiterDeviceId == profile.deviceId })
                Role.KITCHEN -> newOrderAlerts(all.filter { it.status == OrderStatus.WAITING })
                else -> emptyMap()
            }
        }.collect { alerts ->
            val previous = known
            known = alerts
            if (previous == null) return@collect
            alerts.forEach { (id, alert) ->
                if (!alert.orderIds.all { it in previous[id]?.orderIds.orEmpty() }) post(id, alert)
            }
            (previous.keys - alerts.keys).forEach { id -> HeadsUpNotifier.cancel(context, TAG, id) }
        }
    }

    /** Waiter: one alert per order the kitchen cancels; the order has already left its table. */
    private suspend fun watchCancellations() {
        var seen: Set<String>? = null
        combine(deviceSettings.profile, orders.observeCancelledSince(clock.millis() - CANCEL_WINDOW_MS)) { profile, cancelled ->
            if (profile?.role == Role.WAITER) cancelled.filter { it.waiterDeviceId == profile.deviceId } else emptyList()
        }.collect { cancelled ->
            val previous = seen
            seen = cancelled.mapTo(HashSet()) { it.id }
            if (previous == null) return@collect
            cancelled.filter { it.id !in previous }.forEach { order ->
                post(
                    CANCELLED_BASE + (order.id.hashCode() and 0xFFFFF),
                    Alert(
                        orderIds = setOf(order.id),
                        channel = AlertChannel.CANCELLED,
                        title = "Table ${order.tableNumber}: order cancelled",
                        text = "The kitchen cancelled ${dishes(order)}. Let the guests know.",
                        icon = R.drawable.ic_cancel,
                    ),
                )
            }
        }
    }

    /** One notification per table, so several ready orders for a table don't pile up. */
    private fun readyAlerts(ready: List<Order>): Map<Int, Alert> =
        ready.groupBy { it.tableNumber }.mapKeys { (table, _) -> READY_BASE + table }.mapValues { (_, list) ->
            val table = list.first().tableNumber
            Alert(
                orderIds = list.mapTo(HashSet()) { it.id },
                channel = AlertChannel.READY,
                title = "Table $table is ready",
                text = if (list.size == 1) "Pick it up from the kitchen." else "${list.size} orders to pick up from the kitchen.",
                icon = R.drawable.ic_room_service,
            )
        }

    /** One notification per order: each is a separate ticket for the kitchen. */
    private fun newOrderAlerts(waiting: List<Order>): Map<Int, Alert> =
        waiting.associate { order ->
            (NEW_ORDER_BASE + (order.id.hashCode() and 0xFFFFF)) to Alert(
                orderIds = setOf(order.id),
                channel = AlertChannel.NEW_ORDER,
                title = "New order · Table ${order.tableNumber}",
                text = "${order.waiterName}: ${dishes(order)}" + if (order.note.isNotBlank()) " · Note: ${order.note}" else "",
                icon = R.drawable.ic_kitchen,
            )
        }

    private fun dishes(order: Order) = order.lines.joinToString(", ") { "${it.quantity}× ${it.name}" }

    private fun post(id: Int, alert: Alert) =
        HeadsUpNotifier.post(context, alert.channel, TAG, id, alert.title, alert.text, alert.icon)

    private data class Alert(
        val orderIds: Set<String>,
        val channel: AlertChannel,
        val title: String,
        val text: String,
        @param:DrawableRes val icon: Int,
    )

    private companion object {
        const val TAG = "orders"
        const val READY_BASE = 0
        const val NEW_ORDER_BASE = 0x100000
        const val CANCELLED_BASE = 0x200000

        /** Cancellations older than this when the app starts are history, not news. */
        const val CANCEL_WINDOW_MS = 12 * 60 * 60 * 1000L
    }
}
