package dev.nura.app.field.sync.feature.waiter

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.nura.app.field.sync.core.device.DeviceSettingsRepository
import dev.nura.app.field.sync.core.util.runSuspendCatching
import dev.nura.app.field.sync.data.repository.OrderRepository
import dev.nura.app.field.sync.domain.model.Order
import dev.nura.app.field.sync.domain.model.OrderStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What a table needs right now, most urgent first. Any state but [FREE] means guests are seated. */
enum class TableState(val label: String) {
    READY("Pick up"),
    DRAFT("Not sent"),
    WAITING("Waiting"),
    PREPARING("Preparing"),
    SERVED("Seated"),
    FREE("Free"),
}

data class TableTile(
    val number: Int,
    val state: TableState,
    /** Orders by step, for the "your tables" summary. */
    val ready: Int,
    val inKitchen: Int,
    val served: Int,
    val hasDraft: Boolean,
    /** Everything ordered since the guests sat down, including the unsent draft. */
    val totalMinor: Long,
    /** This phone's table: it has a draft here or sent an order here. */
    val mine: Boolean,
    /** Another waiter's table (seen through the kitchen). */
    val otherWaiter: String?,
)

data class TablesUiState(
    val loading: Boolean = true,
    val tiles: List<TableTile> = emptyList(),
    val drafts: List<Order> = emptyList(),
    val sending: Boolean = false,
    val message: String? = null,
) {
    val draftTotalMinor: Long get() = drafts.sumOf { it.totalMinor }
    val myTables: List<TableTile> get() = tiles.filter { it.mine }
    /** My tables with food waiting at the kitchen pass. */
    val readyTables: List<Int> get() = tiles.filter { it.mine && it.ready > 0 }.map { it.number }
}

@HiltViewModel
class TablesViewModel @Inject constructor(
    private val orders: OrderRepository,
    deviceSettings: DeviceSettingsRepository,
) : ViewModel() {

    private val transient = MutableStateFlow(TablesUiState())

    val state: StateFlow<TablesUiState> = combine(
        deviceSettings.tableCount,
        deviceSettings.profile,
        orders.observeDrafts(),
        orders.observeAtTables(),
        transient,
    ) { count, profile, drafts, atTables, t ->
        val highest = maxOf(count, drafts.maxOfOrNull { it.tableNumber } ?: 0, atTables.maxOfOrNull { it.tableNumber } ?: 0)
        val tiles = (1..highest).map { table ->
            val here = atTables.filter { it.tableNumber == table }
            val draft = drafts.firstOrNull { it.tableNumber == table }
            val ready = here.count { it.status == OrderStatus.READY }
            val inKitchen = here.count { it.status == OrderStatus.WAITING || it.status == OrderStatus.PREPARING }
            val served = here.count { it.status == OrderStatus.DELIVERED }
            val state = when {
                ready > 0 -> TableState.READY
                draft != null -> TableState.DRAFT
                here.any { it.status == OrderStatus.WAITING } -> TableState.WAITING
                here.any { it.status == OrderStatus.PREPARING } -> TableState.PREPARING
                served > 0 -> TableState.SERVED
                else -> TableState.FREE
            }
            val mine = draft != null || here.any { it.waiterDeviceId == profile?.deviceId }
            TableTile(
                number = table,
                state = state,
                ready = ready,
                inKitchen = inKitchen,
                served = served,
                hasDraft = draft != null,
                totalMinor = here.sumOf { it.totalMinor } + (draft?.totalMinor ?: 0),
                mine = mine,
                otherWaiter = if (mine) null else here.firstOrNull()?.waiterName,
            )
        }
        t.copy(loading = false, tiles = tiles, drafts = drafts)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TablesUiState())

    fun sendAll() {
        transient.update { it.copy(sending = true) }
        viewModelScope.launch {
            runSuspendCatching { orders.sendToKitchen() }
                .onSuccess { n -> transient.update { it.copy(sending = false, message = "Sent $n order${if (n == 1) "" else "s"} to the kitchen") } }
                .onFailure { e -> transient.update { it.copy(sending = false, message = e.message) } }
        }
    }

    fun showMessage(message: String) = transient.update { it.copy(message = message) }

    fun dismissMessage() = transient.update { it.copy(message = null) }
}
