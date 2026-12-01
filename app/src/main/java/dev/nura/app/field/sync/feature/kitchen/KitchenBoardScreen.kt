package dev.nura.app.field.sync.feature.kitchen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nura.app.field.sync.R
import dev.nura.app.field.sync.domain.model.Order
import dev.nura.app.field.sync.domain.model.OrderStatus
import dev.nura.app.field.sync.domain.model.Role
import dev.nura.app.field.sync.ui.components.DestructiveButton
import dev.nura.app.field.sync.ui.components.EmptyState
import dev.nura.app.field.sync.ui.components.ErrorSnackbarEffect
import dev.nura.app.field.sync.ui.components.MainTopBar
import dev.nura.app.field.sync.ui.components.OrderCard
import dev.nura.app.field.sync.ui.components.actionLabel
import dev.nura.app.field.sync.ui.components.icon
import dev.nura.app.field.sync.ui.components.rememberNow
import dev.nura.app.field.sync.ui.theme.FieldSyncColors

/** Kitchen home: incoming orders and one big button to move each to its next step. */
@Composable
fun KitchenBoardScreen(
    subtitle: String?,
    onOpenLink: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: KitchenViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val now = rememberNow()
    var cancelling by remember { mutableStateOf<Order?>(null) }
    ErrorSnackbarEffect(state.message, snackbar, viewModel::dismissMessage)

    Scaffold(
        topBar = {
            Column {
                MainTopBar("Kitchen", subtitle, onOpenLink, onOpenSettings)
                PrimaryTabRow(selectedTabIndex = state.column.ordinal, containerColor = MaterialTheme.colorScheme.background) {
                    BoardColumn.entries.forEach { column ->
                        val count = state.counts[column] ?: 0
                        Tab(
                            selected = state.column == column,
                            onClick = { viewModel.setColumn(column) },
                            text = {
                                // The count sits beside the label, so it never covers the text.
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(column.label, maxLines = 1)
                                    if (count > 0) {
                                        Badge(
                                            containerColor = if (column == BoardColumn.NEW) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                                            contentColor = if (column == BoardColumn.NEW) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                        ) { Text(count.toString()) }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (!state.loading && state.orders.isEmpty()) {
            EmptyState(
                title = when (state.column) {
                    BoardColumn.NEW -> "No new orders"
                    BoardColumn.PREPARING -> "Nothing on the stove"
                    BoardColumn.READY -> "Nothing waiting for pick-up"
                },
                text = when (state.column) {
                    BoardColumn.NEW -> "Orders appear here as soon as a linked waiter sends them. Waiters connect to this phone from their Link tab."
                    BoardColumn.PREPARING -> "Orders move here when you start preparing them."
                    BoardColumn.READY -> "When you mark an order ready, its waiter is alerted. It leaves this list once they pick it up."
                },
                icon = R.drawable.ic_kitchen,
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(state.orders, key = { it.id }) { order ->
                val waitingLong = order.status.isOpen && now - (order.statusChangedAt ?: order.sentAt ?: now) > LONG_WAIT_MS
                OrderCard(
                    order = order,
                    now = now,
                    highlight = order.status == OrderStatus.READY,
                    showPrices = false,
                    footer = {
                        Column {
                            if (waitingLong) {
                                Text(
                                    "Waiting a long time",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = FieldSyncColors.extended.warning,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                            }
                            KitchenActions(
                                order = order,
                                busy = order.id in state.busy,
                                onAdvance = { viewModel.advance(order) },
                                onCancel = { cancelling = order },
                            )
                        }
                    },
                )
            }
        }
    }

    cancelling?.let { order ->
        AlertDialog(
            onDismissRequest = { cancelling = null },
            icon = { Icon(painterResource(R.drawable.ic_cancel), contentDescription = null) },
            title = { Text("Cancel the order for table ${order.tableNumber}?") },
            text = { Text("${order.waiterName} will see it as cancelled. This can't be undone.") },
            confirmButton = { DestructiveButton("Cancel order") { cancelling = null; viewModel.cancel(order) } },
            dismissButton = { TextButton(onClick = { cancelling = null }) { Text("Keep it") } },
        )
    }
}

@Composable
private fun KitchenActions(order: Order, busy: Boolean, onAdvance: () -> Unit, onCancel: () -> Unit) {
    if (order.status == OrderStatus.READY) {
        AwaitingPickUp(order)
        return
    }
    val next = order.status.next?.takeIf { order.status.movedOnBy == Role.KITCHEN } ?: return
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (order.status.canCancel) {
            OutlinedButton(
                onClick = onCancel,
                enabled = !busy,
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.height(52.dp),
            ) { Text("Cancel") }
        }
        Button(
            onClick = onAdvance,
            enabled = !busy,
            shape = MaterialTheme.shapes.small,
            colors = if (next == OrderStatus.READY) {
                ButtonDefaults.buttonColors(containerColor = FieldSyncColors.extended.success, contentColor = MaterialTheme.colorScheme.surface)
            } else {
                ButtonDefaults.buttonColors()
            },
            modifier = Modifier.weight(1f).height(52.dp),
        ) {
            Icon(painterResource(next.icon), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(next.actionLabel, style = MaterialTheme.typography.titleSmall)
        }
    }
}

/** Ready orders have no button here: the waiter confirms the pick-up on their phone. */
@Composable
private fun AwaitingPickUp(order: Order) {
    Surface(
        color = FieldSyncColors.extended.success.copy(alpha = 0.12f),
        contentColor = FieldSyncColors.extended.onSuccessContainer,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_room_service), contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.size(10.dp))
            Text(
                "Waiting for ${order.waiterName} to pick up",
                style = MaterialTheme.typography.titleSmall,
            )
        }
    }
}

private const val LONG_WAIT_MS = 15 * 60_000L
