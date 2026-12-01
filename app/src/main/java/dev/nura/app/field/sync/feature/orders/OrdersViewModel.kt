package dev.nura.app.field.sync.feature.orders

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.nura.app.field.sync.core.device.DeviceSettingsRepository
import dev.nura.app.field.sync.data.repository.OrderRepository
import dev.nura.app.field.sync.domain.model.Order
import dev.nura.app.field.sync.domain.model.OrderStatus
import dev.nura.app.field.sync.domain.model.Role
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import dev.nura.app.field.sync.core.util.runSuspendCatching
import javax.inject.Inject

enum class OrderFilter(val label: String, val matches: (OrderStatus) -> Boolean) {
    ACTIVE("Active", { it.isOpen }),
    READY("Ready", { it == OrderStatus.READY }),
    WAITING("Waiting", { it == OrderStatus.WAITING }),
    PREPARING("Preparing", { it == OrderStatus.PREPARING }),
    DONE("Done", { !it.isOpen }),
}

data class OrdersUiState(
    val loading: Boolean = true,
    val filter: OrderFilter = OrderFilter.ACTIVE,
    val counts: Map<OrderFilter, Int> = emptyMap(),
    val orders: List<Order> = emptyList(),
    /** Orders sent from this phone that the kitchen has not received yet. */
    val notAtKitchen: Set<String> = emptySet(),
    val totalToday: Int = 0,
    /** Orders whose pick-up is being saved. */
    val busy: Set<String> = emptySet(),
    val message: String? = null,
)

/** Today's sent orders with their live kitchen status. */
@HiltViewModel
class OrdersViewModel @Inject constructor(
    private val orders: OrderRepository,
    deviceSettings: DeviceSettingsRepository,
) : ViewModel() {

    private val filter = MutableStateFlow(OrderFilter.ACTIVE)
    private val busy = MutableStateFlow<Set<String>>(emptySet())
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<OrdersUiState> = combine(
        orders.observeSentOn(orders.today()),
        orders.observeUnconfirmedBy(Role.KITCHEN),
        deviceSettings.profile,
        filter,
        combine(busy, message) { b, m -> b to m },
    ) { all, pending, profile, f, (b, m) ->
        val sorted = all.filter { f.matches(it.status) }.sortedWith(
            compareBy<Order> { if (it.status == OrderStatus.READY) 0 else 1 }
                .thenByDescending { if (it.status.isOpen) 0L else (it.statusChangedAt ?: 0L) }
                .thenBy { it.sentAt ?: 0L },
        )
        OrdersUiState(
            loading = false,
            filter = f,
            counts = OrderFilter.entries.associateWith { entry -> all.count { entry.matches(it.status) } },
            orders = sorted,
            // Orders relayed from other waiters are briefly "unconfirmed" until the echo round; ignore them.
            notAtKitchen = all.filter { it.id in pending && it.waiterDeviceId == profile?.deviceId }.mapTo(HashSet()) { it.id },
            totalToday = all.size,
            busy = b,
            message = m,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OrdersUiState())

    fun setFilter(value: OrderFilter) = filter.update { value }

    fun pickUp(order: Order) {
        busy.update { it + order.id }
        viewModelScope.launch {
            runSuspendCatching { orders.pickUp(order.id) }
                .onSuccess { message.value = "Table ${order.tableNumber}: served" }
                .onFailure { e -> message.value = e.message }
            busy.update { it - order.id }
        }
    }

    fun dismissMessage() = message.update { null }
}
