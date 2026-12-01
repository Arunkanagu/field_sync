package dev.nura.app.field.sync.feature.waiter

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.nura.app.field.sync.core.sync.RecordMappers
import dev.nura.app.field.sync.core.util.formatMoney
import dev.nura.app.field.sync.core.util.runSuspendCatching
import dev.nura.app.field.sync.data.repository.MenuRepository
import dev.nura.app.field.sync.data.repository.OrderRepository
import dev.nura.app.field.sync.domain.model.MenuItem
import dev.nura.app.field.sync.domain.model.Order
import dev.nura.app.field.sync.domain.model.OrderLine
import dev.nura.app.field.sync.domain.model.OrderStatus
import dev.nura.app.field.sync.domain.model.TableBill
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the table screen shows: the table's orders so far, or the menu to add dishes. */
enum class TableMode { OVERVIEW, ADD }

/** The dishes not sent yet. Kept on this phone as a draft until they are sent. */
data class ComposerState(
    val loaded: Boolean = false,
    val mode: TableMode = TableMode.ADD,
    /** menuItemId → line, in the order dishes were added. */
    val lines: Map<String, OrderLine> = emptyMap(),
    val note: String = "",
    val category: String? = null,
    val dirty: Boolean = false,
    val busy: Boolean = false,
    /** Orders whose pick-up is being saved. */
    val pickingUp: Set<String> = emptySet(),
    /** The bill shown before the table is closed; null when the dialog is not open. */
    val billPreview: TableBill? = null,
    /** Set when the screen should close, with a message for the previous screen. */
    val done: String? = null,
    val message: String? = null,
)

data class TableUiState(
    val table: Int,
    val categories: List<String> = emptyList(),
    val dishes: List<MenuItem> = emptyList(),
    val menuEmpty: Boolean = false,
    /** Every dish ID on the menu, regardless of the category filter. */
    val menuIds: Set<String> = emptySet(),
    /** Sent orders at this table since the guests sat down, oldest first. */
    val orders: List<Order> = emptyList(),
    val composer: ComposerState = ComposerState(),
) {
    val itemCount: Int get() = composer.lines.values.sumOf { it.quantity }
    val totalMinor: Long get() = composer.lines.values.sumOf { it.totalMinor }
    fun quantityOf(id: String): Int = composer.lines[id]?.quantity ?: 0

    val ready: List<Order> get() = orders.filter { it.status == OrderStatus.READY }
    val inKitchen: List<Order> get() = orders.filter { it.status == OrderStatus.WAITING || it.status == OrderStatus.PREPARING }
    val served: List<Order> get() = orders.filter { it.status == OrderStatus.DELIVERED }

    /** Running bill: everything sent to the kitchen for this table. */
    val orderedMinor: Long get() = orders.sumOf { it.totalMinor }
    val occupied: Boolean get() = orders.isNotEmpty() || composer.lines.isNotEmpty()
}

/**
 * One table, from seating to leaving. A table with orders opens on its overview (ready to pick
 * up, in the kitchen, served, not sent yet, running total); "Add dishes" switches to the menu.
 * Leave bills the table and frees it.
 */
@HiltViewModel
class TableViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val orders: OrderRepository,
    menu: MenuRepository,
) : ViewModel() {

    val table: Int = checkNotNull(savedStateHandle.get<Int>("table"))
    private val composer = MutableStateFlow(ComposerState())

    val state: StateFlow<TableUiState> = combine(
        menu.observeMenu(),
        orders.observeAtTables(),
        composer,
    ) { items, atTables, c ->
        TableUiState(
            table = table,
            categories = items.map { it.category }.distinct(),
            dishes = items.filter { c.category == null || it.category == c.category },
            menuEmpty = items.isEmpty(),
            menuIds = items.mapTo(HashSet()) { it.id },
            orders = atTables.filter { it.tableNumber == table },
            composer = c,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TableUiState(table))

    init {
        viewModelScope.launch {
            val draft = orders.draftForTable(table)
            val seated = orders.ordersAtTable(table).isNotEmpty()
            composer.update {
                it.copy(
                    loaded = true,
                    mode = if (seated) TableMode.OVERVIEW else TableMode.ADD,
                    lines = draft?.lines?.associateBy { line -> line.menuItemId }.orEmpty(),
                    note = draft?.note.orEmpty(),
                )
            }
        }
    }

    fun addDishes() = composer.update { it.copy(mode = TableMode.ADD) }

    fun setCategory(category: String?) = composer.update { it.copy(category = category) }

    fun setQuantity(item: MenuItem, quantity: Int) = composer.update { c ->
        val lines = LinkedHashMap(c.lines)
        when {
            quantity <= 0 -> lines.remove(item.id)
            else -> lines[item.id] = (lines[item.id] ?: OrderLine(item.id, item.name, item.finalPriceMinor, 0))
                .copy(quantity = quantity.coerceAtMost(RecordMappers.MAX_QUANTITY))
        }
        c.copy(lines = lines, dirty = true, message = null)
    }

    /** For lines whose dish is no longer on the menu. */
    fun setLineQuantity(id: String, quantity: Int) = composer.update { c ->
        val lines = LinkedHashMap(c.lines)
        val line = lines[id] ?: return@update c
        if (quantity <= 0) lines.remove(id) else lines[id] = line.copy(quantity = quantity)
        c.copy(lines = lines, dirty = true)
    }

    fun setNote(note: String) = composer.update { it.copy(note = note.take(RecordMappers.MAX_NOTE), dirty = true) }

    fun clear() = composer.update { it.copy(lines = emptyMap(), note = "", dirty = true) }

    /**
     * Back / Save. Keeps unsent dishes on this phone. From the menu of a seated table it returns
     * to the table's overview; otherwise it closes the screen.
     */
    fun back() {
        val c = composer.value
        val backToOverview = c.mode == TableMode.ADD && state.value.orders.isNotEmpty()
        if (!c.dirty) {
            composer.update { if (backToOverview) it.copy(mode = TableMode.OVERVIEW) else it.copy(done = "") }
            return
        }
        composer.update { it.copy(busy = true) }
        viewModelScope.launch {
            runSuspendCatching { orders.saveDraft(table, c.lines.values.toList(), c.note) }
                .onSuccess {
                    val message = if (c.lines.isEmpty()) "Table $table cleared" else "Table $table saved · not sent yet"
                    composer.update {
                        if (backToOverview) {
                            it.copy(busy = false, dirty = false, mode = TableMode.OVERVIEW, message = message)
                        } else {
                            it.copy(busy = false, dirty = false, done = message)
                        }
                    }
                }
                .onFailure { e -> composer.update { it.copy(busy = false, message = e.message) } }
        }
    }

    fun sendToKitchen() {
        val c = composer.value
        if (c.lines.isEmpty()) return
        composer.update { it.copy(busy = true) }
        viewModelScope.launch {
            runSuspendCatching {
                orders.saveDraft(table, c.lines.values.toList(), c.note)
                val id = orders.draftForTable(table)?.id ?: error("The order could not be saved.")
                orders.sendToKitchen(setOf(id))
            }
                .onSuccess {
                    // The screen closes now. Keep the lines (and the buttons disabled) for the exit
                    // animation instead of flashing an empty "No dishes yet" table.
                    composer.update { it.copy(dirty = false, done = "Table $table sent to the kitchen") }
                }
                .onFailure { e -> composer.update { it.copy(busy = false, message = e.message) } }
        }
    }

    fun pickUp(order: Order) {
        composer.update { it.copy(pickingUp = it.pickingUp + order.id) }
        viewModelScope.launch {
            runSuspendCatching { orders.pickUp(order.id) }
                .onSuccess { composer.update { it.copy(pickingUp = it.pickingUp - order.id, message = "Served") } }
                .onFailure { e -> composer.update { it.copy(pickingUp = it.pickingUp - order.id, message = e.message) } }
        }
    }

    /** Leave: shows the bill, or explains why the table cannot be closed yet. */
    fun requestLeave() {
        val s = state.value
        val open = s.ready.size + s.inKitchen.size
        if (open > 0) {
            composer.update {
                it.copy(
                    message = "${open} order${if (open == 1) " is" else "s are"} still with the kitchen. " +
                        "Pick ${if (open == 1) "it" else "them"} up before the table leaves.",
                )
            }
            return
        }
        composer.update { it.copy(billPreview = TableBill.of(table, s.orders)) }
    }

    fun dismissBill() = composer.update { it.copy(billPreview = null) }

    /** The guests have left: bill the table and free it. */
    fun confirmLeave() {
        composer.update { it.copy(busy = true) }
        viewModelScope.launch {
            runSuspendCatching { orders.closeTable(table) }
                .onSuccess { bill ->
                    val message = if (bill.orderCount == 0) "Table $table is free" else "Table $table is free · bill ${formatMoney(bill.totalMinor)}"
                    composer.update { it.copy(busy = false, dirty = false, billPreview = null, done = message) }
                }
                .onFailure { e -> composer.update { it.copy(busy = false, billPreview = null, message = e.message) } }
        }
    }

    fun dismissMessage() = composer.update { it.copy(message = null) }
}
