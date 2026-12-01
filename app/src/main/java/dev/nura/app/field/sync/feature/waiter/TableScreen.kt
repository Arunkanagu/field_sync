package dev.nura.app.field.sync.feature.waiter

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.text.style.TextOverflow
import dev.nura.app.field.sync.domain.model.TableBill
import dev.nura.app.field.sync.ui.components.PickUpButton
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nura.app.field.sync.R
import dev.nura.app.field.sync.core.util.formatMoney
import dev.nura.app.field.sync.domain.model.MenuItem
import dev.nura.app.field.sync.ui.components.AppCard
import dev.nura.app.field.sync.ui.components.BackTopAppBar
import dev.nura.app.field.sync.ui.components.EmptyState
import dev.nura.app.field.sync.ui.components.ErrorSnackbarEffect
import dev.nura.app.field.sync.ui.components.MenuPrice
import dev.nura.app.field.sync.ui.components.OrderCard
import dev.nura.app.field.sync.ui.components.QuantityStepper
import dev.nura.app.field.sync.ui.components.SectionHeader
import dev.nura.app.field.sync.ui.components.StatusPill
import dev.nura.app.field.sync.ui.components.StatusTone
import dev.nura.app.field.sync.ui.components.appTextFieldColors
import dev.nura.app.field.sync.ui.components.rememberNow
import dev.nura.app.field.sync.ui.theme.FieldSyncColors

/**
 * One table. A seated table opens on its overview: orders ready to pick up, in the kitchen and
 * served, dishes not sent yet, and the running bill, with "Add dishes" and "Leave". A free table
 * opens straight on the menu. Leaving the screen keeps unsent dishes on this phone.
 */
@Composable
fun TableScreen(
    onClose: (String?) -> Unit,
    onOpenLink: () -> Unit,
    viewModel: TableViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val composer = state.composer
    val snackbar = remember { SnackbarHostState() }
    ErrorSnackbarEffect(composer.message, snackbar, viewModel::dismissMessage)
    LaunchedEffect(composer.done) { composer.done?.let { onClose(it.ifEmpty { null }) } }
    BackHandler(enabled = !composer.busy) { viewModel.back() }

    val overview = composer.mode == TableMode.OVERVIEW
    Scaffold(
        topBar = {
            BackTopAppBar(
                if (overview || state.orders.isEmpty()) "Table ${state.table}" else "Table ${state.table} · add dishes",
                onBack = viewModel::back,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (overview) {
                OverviewBar(
                    orderedMinor = state.orderedMinor,
                    busy = composer.busy,
                    onAdd = viewModel::addDishes,
                    onLeave = viewModel::requestLeave,
                )
            } else {
                OrderBar(
                    itemCount = state.itemCount,
                    totalMinor = state.totalMinor,
                    busy = composer.busy,
                    onSave = viewModel::back,
                    onSend = viewModel::sendToKitchen,
                )
            }
        },
    ) { padding ->
        when {
            !composer.loaded -> Unit
            overview -> TableOverview(state, viewModel, Modifier.padding(padding))
            state.menuEmpty -> Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(
                    title = "No menu on this phone yet",
                    text = "Link with the kitchen or the Admin phone to receive the menu, then come back to take the order.",
                    icon = R.drawable.ic_menu_book,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = onOpenLink, shape = MaterialTheme.shapes.small, modifier = Modifier.padding(bottom = 32.dp)) {
                    Text("Open link")
                }
            }
            else -> DishPicker(state, viewModel, Modifier.padding(padding))
        }
    }

    composer.billPreview?.let { bill ->
        BillDialog(
            bill = bill,
            unsentItems = state.itemCount,
            busy = composer.busy,
            onConfirm = viewModel::confirmLeave,
            onDismiss = viewModel::dismissBill,
        )
    }
}

/** The table so far: what to pick up, what is cooking, what has been served, and what is not sent. */
@Composable
private fun TableOverview(state: TableUiState, viewModel: TableViewModel, modifier: Modifier) {
    val now = rememberNow()
    val composer = state.composer
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (state.orders.isEmpty() && composer.lines.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    title = "Table ${state.table} is empty",
                    text = "Tap Add dishes to take the guests' order.",
                    icon = R.drawable.ic_restaurant,
                    modifier = Modifier.padding(top = 32.dp),
                )
            }
        }
        if (state.ready.isNotEmpty()) {
            item(key = "ready-h") { SectionHeader("Ready to pick up", Modifier.padding(top = 4.dp)) }
            items(state.ready, key = { it.id }) { order ->
                OrderCard(order, now, highlight = true, footer = {
                    PickUpButton(busy = order.id in composer.pickingUp, onClick = { viewModel.pickUp(order) })
                })
            }
        }
        if (composer.lines.isNotEmpty()) {
            item(key = "draft-h") { SectionHeader("Not sent yet", Modifier.padding(top = 4.dp)) }
            item(key = "draft") { DraftCard(state, onEdit = viewModel::addDishes, onSend = viewModel::sendToKitchen) }
        }
        if (state.inKitchen.isNotEmpty()) {
            item(key = "kitchen-h") { SectionHeader("In the kitchen", Modifier.padding(top = 4.dp)) }
            items(state.inKitchen, key = { it.id }) { order -> OrderCard(order, now) }
        }
        if (state.served.isNotEmpty()) {
            item(key = "served-h") { SectionHeader("Served", Modifier.padding(top = 4.dp)) }
            items(state.served, key = { it.id }) { order -> OrderCard(order, now) }
        }
    }
}

@Composable
private fun DraftCard(state: TableUiState, onEdit: () -> Unit, onSend: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    AppCard(border = true) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            state.composer.lines.values.forEach { line ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${line.quantity}×", style = MaterialTheme.typography.titleSmall, color = scheme.primary, modifier = Modifier.width(36.dp))
                    Text(line.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(formatMoney(line.totalMinor), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                OutlinedButton(onClick = onEdit, enabled = !state.composer.busy, shape = MaterialTheme.shapes.small, modifier = Modifier.weight(1f).height(48.dp)) {
                    Text("Edit", maxLines = 1)
                }
                Button(onClick = onSend, enabled = !state.composer.busy, shape = MaterialTheme.shapes.small, modifier = Modifier.weight(2f).height(48.dp)) {
                    Icon(painterResource(R.drawable.ic_send), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Send to kitchen", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** The menu, to add dishes to this table's next order. */
@Composable
private fun DishPicker(state: TableUiState, viewModel: TableViewModel, modifier: Modifier) {
    val composer = state.composer
    LazyColumn(
        modifier = modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.orders.isNotEmpty()) {
            item(key = "sent") {
                Text(
                    "${state.orders.size} order${if (state.orders.size == 1) "" else "s"} already sent · ${formatMoney(state.orderedMinor)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        // Dishes from the draft that are no longer on the menu stay editable here.
        val orphanLines = composer.lines.values.filter { it.menuItemId !in state.menuIds }
        items(orphanLines, key = { "orphan-${it.menuItemId}" }) { line ->
            AppCard {
                Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(line.name, style = MaterialTheme.typography.titleSmall)
                        Text("No longer on the menu", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    QuantityStepper(line.quantity, { viewModel.setLineQuantity(line.menuItemId, it) }, line.name)
                }
            }
        }

        item(key = "categories") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(selected = composer.category == null, onClick = { viewModel.setCategory(null) }, label = { Text("All") })
                }
                items(state.categories, key = { it }) { category ->
                    FilterChip(
                        selected = composer.category == category,
                        onClick = { viewModel.setCategory(category) },
                        label = { Text(category) },
                    )
                }
            }
        }
        items(state.dishes, key = { it.id }) { item ->
            DishPickRow(
                item = item,
                quantity = state.quantityOf(item.id),
                onChange = { viewModel.setQuantity(item, it) },
            )
        }
        item(key = "note") {
            OutlinedTextField(
                value = composer.note,
                onValueChange = viewModel::setNote,
                label = { Text("Note for the kitchen") },
                placeholder = { Text("e.g. less spicy, no onion") },
                shape = MaterialTheme.shapes.small,
                colors = appTextFieldColors(),
                minLines = 2,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
        if (composer.lines.isNotEmpty()) {
            item(key = "clear") {
                TextButton(onClick = viewModel::clear) {
                    Icon(painterResource(R.drawable.ic_delete), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Clear unsent dishes")
                }
            }
        }
    }
}

/** The bill shown on Leave. Confirming frees the table. */
@Composable
private fun BillDialog(bill: TableBill, unsentItems: Int, busy: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = { Icon(painterResource(R.drawable.ic_receipt), contentDescription = null) },
        title = { Text("Bill · Table ${bill.table}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (bill.lines.isEmpty()) {
                    Text("Nothing was served at this table.", style = MaterialTheme.typography.bodyMedium)
                }
                bill.lines.forEach { line ->
                    Row(verticalAlignment = Alignment.Top) {
                        Text("${line.quantity}×", style = MaterialTheme.typography.titleSmall, color = scheme.primary, modifier = Modifier.width(36.dp))
                        Column(Modifier.weight(1f)) {
                            Text(line.name, style = MaterialTheme.typography.bodyMedium)
                            Text("${formatMoney(line.unitPriceMinor)} each", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                        Text(formatMoney(line.totalMinor), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Total · ${bill.itemCount} item${if (bill.itemCount == 1) "" else "s"}",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    Text(formatMoney(bill.totalMinor), style = MaterialTheme.typography.headlineSmall)
                }
                if (unsentItems > 0) {
                    Text(
                        "$unsentItems unsent item${if (unsentItems == 1) " is" else "s are"} not on the bill and will be discarded.",
                        style = MaterialTheme.typography.bodySmall,
                        color = FieldSyncColors.extended.warning,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = !busy, shape = MaterialTheme.shapes.small) { Text("Close table") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Not yet") } },
    )
}

@Composable
private fun OverviewBar(orderedMinor: Long, busy: Boolean, onAdd: () -> Unit, onLeave: () -> Unit) {
    Surface(color = FieldSyncColors.extended.card, shadowElevation = 8.dp) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Ordered so far",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(formatMoney(orderedMinor), style = MaterialTheme.typography.titleLarge)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onLeave,
                    enabled = !busy,
                    shape = MaterialTheme.shapes.small,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_receipt), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Leave", maxLines = 1)
                }
                Button(
                    onClick = onAdd,
                    enabled = !busy,
                    shape = MaterialTheme.shapes.small,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.weight(1.4f).height(52.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Add dishes", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun DishPickRow(item: MenuItem, quantity: Int, onChange: (Int) -> Unit) {
    val selected = quantity > 0
    AppCard(
        border = selected,
        containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else FieldSyncColors.extended.card,
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (item.isAvailable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MenuPrice(item)
            }
            if (item.isAvailable || quantity > 0) {
                QuantityStepper(quantity, onChange, item.name, enabled = item.isAvailable || quantity > 0)
            } else {
                StatusPill("Sold out", StatusTone.Danger)
            }
        }
    }
}

@Composable
private fun OrderBar(itemCount: Int, totalMinor: Long, busy: Boolean, onSave: () -> Unit, onSend: () -> Unit) {
    Surface(color = FieldSyncColors.extended.card, shadowElevation = 8.dp) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (itemCount == 0) "No dishes yet" else "$itemCount item${if (itemCount == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(formatMoney(totalMinor), style = MaterialTheme.typography.titleLarge)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Short single-line labels: these must stay readable at large font sizes.
                OutlinedButton(
                    onClick = onSave,
                    enabled = !busy,
                    shape = MaterialTheme.shapes.small,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.weight(1f).height(52.dp),
                ) { Text("Save", maxLines = 1) }
                Button(
                    onClick = onSend,
                    enabled = !busy && itemCount > 0,
                    shape = MaterialTheme.shapes.small,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.weight(2f).height(52.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Icon(painterResource(R.drawable.ic_send), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("Send to kitchen", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
