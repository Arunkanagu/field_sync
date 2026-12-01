package dev.nura.app.field.sync.feature.waiter

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nura.app.field.sync.R
import dev.nura.app.field.sync.core.sync.LinkPhase
import dev.nura.app.field.sync.core.util.formatMoney
import dev.nura.app.field.sync.ui.components.AppCard
import dev.nura.app.field.sync.ui.components.ErrorSnackbarEffect
import dev.nura.app.field.sync.ui.components.LocalLinkPhase
import dev.nura.app.field.sync.ui.components.MainTopBar
import dev.nura.app.field.sync.ui.components.MessageCard
import dev.nura.app.field.sync.ui.components.SectionHeader
import dev.nura.app.field.sync.ui.components.StatusPill
import dev.nura.app.field.sync.ui.components.StatusTone
import dev.nura.app.field.sync.ui.components.TableBadge
import dev.nura.app.field.sync.ui.theme.FieldSyncColors

/**
 * Waiter home: this waiter's occupied tables first, then the whole floor plan. Tap a table to
 * take its order or see what it has had; send finished orders in one go.
 */
@Composable
fun TablesScreen(
    subtitle: String?,
    onOpenTable: (Int) -> Unit,
    onOpenOrders: () -> Unit,
    onOpenLink: () -> Unit,
    onOpenSettings: () -> Unit,
    message: String?,
    onMessageShown: () -> Unit,
    viewModel: TablesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    ErrorSnackbarEffect(state.message, snackbar, viewModel::dismissMessage)
    ErrorSnackbarEffect(message, snackbar, onMessageShown)
    val linked = LocalLinkPhase.current is LinkPhase.Live

    Scaffold(
        topBar = { MainTopBar("Tables", subtitle, onOpenLink, onOpenSettings) },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (state.drafts.isNotEmpty()) {
                SendTray(
                    tables = state.drafts.map { it.tableNumber },
                    totalMinor = state.draftTotalMinor,
                    sending = state.sending,
                    linked = linked,
                    onSend = viewModel::sendAll,
                )
            }
        },
    ) { padding ->
        // Wait for the data: items inserted above an already-shown item would leave the grid scrolled past them.
        if (state.loading) return@Scaffold
        LazyVerticalGrid(
            // 96 dp fits three tables per row on typical phones, even with large text.
            columns = GridCells.Adaptive(minSize = 96.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.readyTables.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "ready") {
                    val tables = state.readyTables
                    MessageCard(
                        title = if (tables.size == 1) "Table ${tables.first()} is ready" else "Tables ${tables.joinToString(", ")} are ready",
                        body = "The kitchen has finished cooking. Pick up and tap Picked up on the table.",
                        icon = R.drawable.ic_room_service,
                        modifier = Modifier.semantics(mergeDescendants = true) {},
                    ) {
                        androidx.compose.material3.TextButton(
                            onClick = { if (tables.size == 1) onOpenTable(tables.first()) else onOpenOrders() },
                        ) { Text(if (tables.size == 1) "Open table ${tables.first()}" else "View orders") }
                    }
                }
            }
            if (state.myTables.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "mine-h") {
                    SectionHeader("Your tables · ${state.myTables.size}")
                }
                items(state.myTables, key = { "mine-${it.number}" }, span = { GridItemSpan(maxLineSpan) }) { tile ->
                    MyTableRow(tile, onClick = { onOpenTable(tile.number) })
                }
                item(span = { GridItemSpan(maxLineSpan) }, key = "all-h") {
                    SectionHeader("All tables", Modifier.padding(top = 8.dp))
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "legend") {
                Text(
                    "Tap a free table to seat guests and take their order. A table stays occupied until you tap Leave on it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(state.tiles, key = { it.number }) { tile ->
                TableTileCard(tile, onClick = { onOpenTable(tile.number) })
            }
        }
    }
}

@Composable
private fun TableTileCard(tile: TableTile, onClick: () -> Unit) {
    val ext = FieldSyncColors.extended
    val scheme = MaterialTheme.colorScheme
    val (container, accent) = when (tile.state) {
        TableState.READY -> ext.successContainer to ext.onSuccessContainer
        TableState.DRAFT -> scheme.surfaceContainerHighest to scheme.onSurface
        TableState.WAITING -> ext.warningContainer to ext.onWarningContainer
        TableState.PREPARING -> scheme.primaryContainer to scheme.onPrimaryContainer
        TableState.SERVED -> scheme.secondaryContainer to scheme.onSecondaryContainer
        TableState.FREE -> ext.card to scheme.onSurfaceVariant
    }
    val icon = tile.state.icon
    AppCard(
        onClick = onClick,
        containerColor = container,
        border = tile.state == TableState.FREE,
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = "Table ${tile.number}, ${tile.state.label}"
        },
    ) {
        Column(Modifier.padding(12.dp).heightIn(min = 92.dp)) {
            Text("TABLE", style = MaterialTheme.typography.labelSmall, color = accent)
            Text(
                tile.number.toString(),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = if (tile.state == TableState.FREE) scheme.onSurface else accent,
            )
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                icon?.let { Icon(painterResource(it), contentDescription = null, tint = accent, modifier = Modifier.size(14.dp)) }
                // Shrinks rather than cutting "Preparing" short on narrow tiles or with large text.
                BasicText(
                    tile.state.label,
                    style = MaterialTheme.typography.labelMedium.copy(color = accent),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.labelMedium.fontSize),
                )
            }
            if (tile.totalMinor > 0) {
                Text(formatMoney(tile.totalMinor), style = MaterialTheme.typography.labelSmall, color = accent.copy(alpha = 0.85f))
            }
            tile.otherWaiter?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = accent.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@get:DrawableRes
private val TableState.icon: Int?
    get() = when (this) {
        TableState.READY -> R.drawable.ic_room_service
        TableState.DRAFT -> R.drawable.ic_edit
        TableState.WAITING -> R.drawable.ic_hourglass
        TableState.PREPARING -> R.drawable.ic_kitchen
        TableState.SERVED -> R.drawable.ic_restaurant
        TableState.FREE -> null
    }

private val TableState.tone: StatusTone
    get() = when (this) {
        TableState.READY -> StatusTone.Success
        TableState.DRAFT -> StatusTone.Neutral
        TableState.WAITING -> StatusTone.Warning
        TableState.PREPARING -> StatusTone.Brand
        TableState.SERVED -> StatusTone.Neutral
        TableState.FREE -> StatusTone.Neutral
    }

/** One of this waiter's occupied tables: what is ready, cooking and served, and the running bill. */
@Composable
private fun MyTableRow(tile: TableTile, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val parts = buildList {
        if (tile.ready > 0) add("${tile.ready} ready")
        if (tile.inKitchen > 0) add("${tile.inKitchen} in kitchen")
        if (tile.served > 0) add("${tile.served} served")
        if (tile.hasDraft) add("not sent")
    }
    AppCard(
        onClick = onClick,
        border = tile.state == TableState.READY,
        containerColor = if (tile.state == TableState.READY) FieldSyncColors.extended.successContainer else FieldSyncColors.extended.card,
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = "Table ${tile.number}, ${parts.joinToString(", ")}, ${formatMoney(tile.totalMinor)}"
        },
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TableBadge(tile.number)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusPill(tile.state.label, tile.state.tone, icon = tile.state.icon)
                Text(
                    parts.joinToString(" · ").replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            Text(formatMoney(tile.totalMinor), style = MaterialTheme.typography.titleSmall)
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SendTray(tables: List<Int>, totalMinor: Long, sending: Boolean, linked: Boolean, onSend: () -> Unit) {
    Surface(color = FieldSyncColors.extended.card, shadowElevation = 8.dp) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "${tables.size} table${if (tables.size == 1) "" else "s"} not sent",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        "Table ${tables.joinToString(", ")} · ${formatMoney(totalMinor)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!linked) {
                    Text(
                        "Not linked",
                        style = MaterialTheme.typography.labelMedium,
                        color = FieldSyncColors.extended.warning,
                    )
                }
            }
            Button(
                onClick = onSend,
                enabled = !sending,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (sending) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Icon(painterResource(R.drawable.ic_send), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(
                        if (tables.size == 1) "Send to kitchen" else "Send all ${tables.size} to kitchen",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
