package dev.nura.app.field.sync.feature.kitchen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.nura.app.field.sync.core.util.runSuspendCatching
import dev.nura.app.field.sync.data.repository.OrderRepository
import dev.nura.app.field.sync.domain.model.Order
import dev.nura.app.field.sync.domain.model.OrderStatus
import dev.nura.app.field.sync.domain.model.Role
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The kitchen's three steps. A ready order leaves the board once its waiter picks it up. */
enum class BoardColumn(val label: String, val status: OrderStatus) {
    NEW("New", OrderStatus.WAITING),
    PREPARING("Preparing", OrderStatus.PREPARING),
    READY("Ready", OrderStatus.READY),
}

data class KitchenUiState(
    val loading: Boolean = true,
    val column: BoardColumn = BoardColumn.NEW,
    val counts: Map<BoardColumn, Int> = emptyMap(),
    val orders: List<Order> = emptyList(),
    /** Orders whose status change is being saved, so their buttons are disabled. */
    val busy: Set<String> = emptySet(),
    val message: String? = null,
)

/** The kitchen's order board: new → preparing → ready. The waiter takes it from there. */
@HiltViewModel
class KitchenViewModel @Inject constructor(
    private val orders: OrderRepository,
) : ViewModel() {

    private val column = MutableStateFlow(BoardColumn.NEW)
    private val busy = MutableStateFlow<Set<String>>(emptySet())
    private val message = MutableStateFlow<String?>(null)
    private var knownWaiting: Set<String>? = null
    private var knownReady: Map<String, Order>? = null

    // Every order still at a table, not just today's, so a ready order never drops off at midnight.
    private val active = orders.observeAtTables().onEach(::announceChanges)

    val state: StateFlow<KitchenUiState> = combine(active, column, busy, message) { all, c, b, m ->
        KitchenUiState(
            loading = false,
            column = c,
            counts = BoardColumn.entries.associateWith { col -> all.count { it.status == col.status } },
            // Oldest first, so the longest wait is on top.
            orders = all.filter { it.status == c.status }.sortedBy { it.statusChangedAt ?: it.sentAt ?: it.createdAt },
            busy = b,
            message = m,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), KitchenUiState())

    fun setColumn(value: BoardColumn) = column.update { value }

    fun advance(order: Order) {
        if (order.status.movedOnBy != Role.KITCHEN) return
        changeStatus(order, order.status.next ?: return)
    }

    fun cancel(order: Order) = changeStatus(order, OrderStatus.CANCELLED)

    fun dismissMessage() = message.update { null }

    private fun changeStatus(order: Order, status: OrderStatus) {
        busy.update { it + order.id }
        viewModelScope.launch {
            runSuspendCatching { orders.updateStatus(order.id, status) }
                .onSuccess { message.value = "Table ${order.tableNumber}: ${status.label.lowercase()}" }
                .onFailure { e -> message.value = e.message }
            busy.update { it - order.id }
        }
    }

    /** Messages for changes that arrive over the link (not on first load): new orders, pick-ups. */
    private fun announceChanges(all: List<Order>) {
        val ready = all.filter { it.status == OrderStatus.READY }
        val previousReady = knownReady
        knownReady = ready.associateBy { it.id }
        if (previousReady != null) {
            // Gone from Ready without being cancelled: a waiter collected it.
            val collected = previousReady.values.filter { old -> ready.none { it.id == old.id } }
            if (collected.isNotEmpty()) {
                message.value = collected.joinToString(" · ") { "Table ${it.tableNumber} picked up" }
            }
        }

        val waiting = all.filter { it.status == OrderStatus.WAITING }
        val previous = knownWaiting
        knownWaiting = waiting.mapTo(HashSet()) { it.id }
        if (previous == null) return
        val fresh = waiting.filter { it.id !in previous }
        if (fresh.isNotEmpty()) {
            message.value = if (fresh.size == 1) {
                "New order · Table ${fresh.first().tableNumber} (${fresh.first().waiterName})"
            } else {
                "${fresh.size} new orders · Tables ${fresh.joinToString(", ") { it.tableNumber.toString() }}"
            }
        }
    }
}
