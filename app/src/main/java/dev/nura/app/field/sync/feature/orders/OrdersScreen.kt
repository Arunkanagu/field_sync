package dev.nura.app.field.sync.feature.orders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nura.app.field.sync.R
import dev.nura.app.field.sync.domain.model.OrderStatus
import dev.nura.app.field.sync.ui.components.EmptyState
import dev.nura.app.field.sync.ui.components.ErrorSnackbarEffect
import dev.nura.app.field.sync.ui.components.PickUpButton
import dev.nura.app.field.sync.ui.components.MainTopBar
import dev.nura.app.field.sync.ui.components.OrderCard
import dev.nura.app.field.sync.ui.components.rememberNow
import dev.nura.app.field.sync.ui.theme.FieldSyncColors

/**
 * Today's orders and where each one is in the kitchen. On the waiter's phone it also flags
 * orders the kitchen has not received yet and confirms pick-ups; the Admin sees it read-only.
 */
@Composable
fun OrdersScreen(
    subtitle: String?,
    isWaiter: Boolean,
    onOpenLink: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: OrdersViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val now = rememberNow()
    val snackbar = remember { SnackbarHostState() }
    ErrorSnackbarEffect(state.message, snackbar, viewModel::dismissMessage)

    Scaffold(
        topBar = { MainTopBar("Orders", subtitle, onOpenLink, onOpenSettings) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "filters") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(OrderFilter.entries, key = { it.name }) { f ->
                        FilterChip(
                            selected = state.filter == f,
                            onClick = { viewModel.setFilter(f) },
                            label = { Text("${f.label} · ${state.counts[f] ?: 0}") },
                        )
                    }
                }
            }
            if (!state.loading && state.orders.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        title = if (state.totalToday == 0) "No orders yet today" else "Nothing here",
                        text = if (state.totalToday == 0) {
                            if (isWaiter) "Orders you send from the Tables tab appear here with their kitchen status." else "Orders arrive here when a waiter or kitchen phone links with this one."
                        } else {
                            "No ${state.filter.label.lowercase()} orders right now."
                        },
                        icon = R.drawable.ic_receipt,
                        modifier = Modifier.padding(top = 32.dp),
                    )
                }
            }
            items(state.orders, key = { it.id }) { order ->
                val notReceived = isWaiter && order.status == OrderStatus.WAITING && order.id in state.notAtKitchen
                OrderCard(
                    order = order,
                    now = now,
                    highlight = order.status == OrderStatus.READY,
                    footer = when {
                        notReceived -> { { NotReceivedNotice(onOpenLink) } }
                        isWaiter && order.status == OrderStatus.READY -> {
                            { PickUpButton(busy = order.id in state.busy, onClick = { viewModel.pickUp(order) }) }
                        }
                        else -> null
                    },
                )
            }
        }
    }
}

@Composable
private fun NotReceivedNotice(onOpenLink: () -> Unit) {
    val ext = FieldSyncColors.extended
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_warning), contentDescription = null, tint = ext.warning, modifier = Modifier.size(18.dp))
        Text(
            "Not received by the kitchen yet",
            style = MaterialTheme.typography.bodyMedium,
            color = ext.onWarningContainer,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
        )
        TextButton(onClick = onOpenLink) { Text("Link") }
    }
}
