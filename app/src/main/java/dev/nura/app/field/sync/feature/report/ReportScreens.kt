package dev.nura.app.field.sync.feature.report

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nura.app.field.sync.R
import dev.nura.app.field.sync.core.util.formatClock
import dev.nura.app.field.sync.core.util.formatEpochDay
import dev.nura.app.field.sync.core.util.formatMoney
import dev.nura.app.field.sync.domain.model.DaySummary
import dev.nura.app.field.sync.ui.components.AppCard
import dev.nura.app.field.sync.ui.components.IconBadge
import dev.nura.app.field.sync.ui.components.InitialsAvatar
import dev.nura.app.field.sync.ui.components.MainTopBar
import dev.nura.app.field.sync.ui.components.MessageCard
import dev.nura.app.field.sync.ui.components.SectionHeader
import dev.nura.app.field.sync.ui.components.StatTile
import dev.nura.app.field.sync.ui.components.StatusTone
import dev.nura.app.field.sync.ui.theme.FieldSyncColors

/** Admin: the day's takings, best-selling dishes and waiters, from every phone that linked. */
@Composable
fun ReportScreen(
    subtitle: String?,
    onOpenLink: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: ReportViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(topBar = { MainTopBar("End of day", subtitle, onOpenLink, onOpenSettings) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppCard {
                Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    // With only one day of orders both arrows would be disabled: hide them (keeping the layout).
                    val arrows = Modifier.alpha(if (state.canGoBack || state.canGoForward) 1f else 0f)
                    IconButton(onClick = viewModel::previousDay, enabled = state.canGoBack, modifier = arrows) {
                        Icon(painterResource(R.drawable.ic_chevron_left), contentDescription = "Previous day")
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (state.day == state.today) "Today" else "Past day", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(formatEpochDay(state.day), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    }
                    IconButton(onClick = viewModel::nextDay, enabled = state.canGoForward, modifier = arrows) {
                        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = "Next day")
                    }
                }
            }

            if (state.day == state.today) {
                MessageCard(
                    title = "Collect the day's orders",
                    body = if (state.sources.isEmpty()) {
                        "At closing time, link with the kitchen phone (it passes on every waiter's orders) or with each waiter phone."
                    } else {
                        "Linked phones: " + state.sources.joinToString { d ->
                            "${d.displayName} (${d.role.displayName}" + (d.lastSyncAt?.let { ", ${formatClock(it)}" } ?: ", not yet") + ")"
                        }
                    },
                    icon = R.drawable.ic_phone_link,
                ) {
                    androidx.compose.material3.TextButton(onClick = onOpenLink) { Text("Open link") }
                }
            }

            DaySummaryContent(state.summary, showWaiters = true)
        }
    }
}

/** Waiter / kitchen: today's figures, and whether the Admin phone has all of them yet. */
@Composable
fun DayEndScreen(
    subtitle: String?,
    onOpenLink: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: DayEndViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ext = FieldSyncColors.extended
    Scaffold(topBar = { MainTopBar("Day end", subtitle, onOpenLink, onOpenSettings) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(formatEpochDay(state.today), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            val allHandedOver = state.summary.orders > 0 && state.notWithAdmin == 0
            AppCard(containerColor = if (allHandedOver) ext.successContainer else ext.card, border = !allHandedOver) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconBadge(
                            if (allHandedOver) R.drawable.ic_check_circle else R.drawable.ic_store,
                            container = if (allHandedOver) ext.success.copy(alpha = 0.15f) else MaterialTheme.colorScheme.primaryContainer,
                            tint = if (allHandedOver) ext.success else MaterialTheme.colorScheme.primary,
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                when {
                                    state.summary.orders == 0 -> "Nothing to hand over yet"
                                    allHandedOver -> "The Admin has every order"
                                    else -> "${state.notWithAdmin} order${if (state.notWithAdmin == 1) "" else "s"} not with the Admin yet"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = if (allHandedOver) ext.onSuccessContainer else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                when {
                                    allHandedOver && state.adminLastSync != null -> "Last handed over at ${formatClock(state.adminLastSync!!)}."
                                    allHandedOver -> "Passed on to the Admin through the linked phones."
                                    else -> "At closing time, link with the Admin phone, or with a phone it is linked to."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (allHandedOver) ext.onSuccessContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (!allHandedOver && state.summary.orders > 0) {
                        Button(onClick = onOpenLink, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                            Icon(painterResource(R.drawable.ic_send), contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("Send to Admin", modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
            if (state.summary.open > 0) {
                MessageCard(
                    title = "${state.summary.open} order${if (state.summary.open == 1) " is" else "s are"} still open",
                    body = "Finish or cancel them in the kitchen before closing, so the Admin's totals are final.",
                    icon = R.drawable.ic_warning,
                )
            }
            DaySummaryContent(state.summary, showWaiters = false)
        }
    }
}

@Composable
private fun DaySummaryContent(summary: DaySummary, showWaiters: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatTile("Takings", formatMoney(summary.revenueMinor), Modifier.weight(1f), tone = StatusTone.Brand)
        StatTile("Orders", summary.orders.toString(), Modifier.weight(1f), caption = "${summary.itemsSold} dishes")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatTile("Average order", formatMoney(summary.averageOrderMinor), Modifier.weight(1f))
        StatTile(
            "Cancelled",
            summary.cancelled.toString(),
            Modifier.weight(1f),
            tone = if (summary.cancelled > 0) StatusTone.Danger else StatusTone.Neutral,
            caption = "${summary.delivered} served · ${summary.open} open",
        )
    }

    if (summary.orders == 0) {
        Text(
            "No orders on this day.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 16.dp),
        )
        return
    }

    SectionHeader("Best-selling dishes", Modifier.padding(top = 8.dp))
    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val top = summary.topDishes.take(8)
            val max = top.maxOfOrNull { it.quantity }?.coerceAtLeast(1) ?: 1
            top.forEachIndexed { index, dish ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${index + 1}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(24.dp))
                        Text(dish.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${dish.quantity} sold · ${formatMoney(dish.revenueMinor)}", style = MaterialTheme.typography.labelMedium)
                    }
                    LinearProgressIndicator(
                        progress = { dish.quantity.toFloat() / max },
                        strokeCap = StrokeCap.Round,
                        drawStopIndicator = {},
                        gapSize = 0.dp,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth().padding(start = 24.dp).height(6.dp),
                    )
                }
            }
            if (summary.topDishes.isEmpty()) {
                Text("Every order was cancelled.", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    if (showWaiters && summary.byWaiter.isNotEmpty()) {
        SectionHeader("By waiter", Modifier.padding(top = 8.dp).semantics { heading() })
        AppCard {
            Column(Modifier.padding(vertical = 4.dp)) {
                summary.byWaiter.forEachIndexed { index, waiter ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        InitialsAvatar(waiter.name, size = 36.dp)
                        Column(Modifier.weight(1f)) {
                            Text(waiter.name, style = MaterialTheme.typography.titleSmall)
                            Text("${waiter.orders} order${if (waiter.orders == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(formatMoney(waiter.revenueMinor), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }
}
