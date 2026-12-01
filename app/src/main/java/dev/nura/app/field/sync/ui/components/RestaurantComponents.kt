package dev.nura.app.field.sync.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nura.app.field.sync.R
import dev.nura.app.field.sync.core.sync.LinkPhase
import dev.nura.app.field.sync.core.util.formatClock
import dev.nura.app.field.sync.core.util.formatElapsed
import dev.nura.app.field.sync.core.util.formatMoney
import dev.nura.app.field.sync.domain.model.MenuItem
import dev.nura.app.field.sync.domain.model.Order
import dev.nura.app.field.sync.domain.model.OrderStatus
import dev.nura.app.field.sync.ui.theme.FieldSyncColors
import kotlinx.coroutines.delay

/** The current link state, provided once at the top of the signed-in UI. */
val LocalLinkPhase = compositionLocalOf<LinkPhase> { LinkPhase.Idle }

/** Current time that ticks every 30 s, for "waiting 4 min" labels. */
@Composable
fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

@Composable
fun OrderStatusPill(status: OrderStatus, modifier: Modifier = Modifier) =
    StatusPill(status.label, status.tone, modifier, icon = status.icon)

/** Price with the offer applied; the original price is struck through when there is an offer. */
@Composable
fun MenuPrice(item: MenuItem, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            formatMoney(item.finalPriceMinor),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (item.hasOffer) {
            Text(
                formatMoney(item.priceMinor),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textDecoration = TextDecoration.LineThrough,
                modifier = Modifier.semantics { contentDescription = "was ${formatMoney(item.priceMinor)}" },
            )
            OfferBadge(item.offerPercent)
        }
    }
}

@Composable
fun OfferBadge(percent: Int, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = MaterialTheme.shapes.extraSmall,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Icon(painterResource(R.drawable.ic_offer), contentDescription = null, modifier = Modifier.size(12.dp))
            Text("$percent% off", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
    }
}

/** − quantity + with 48 dp touch targets. Shows a single "Add" button while the quantity is 0. */
@Composable
fun QuantityStepper(
    quantity: Int,
    onChange: (Int) -> Unit,
    itemName: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    max: Int = 99,
) {
    if (quantity == 0) {
        FilledIconButton(
            onClick = { onChange(1) },
            enabled = enabled,
            modifier = modifier.size(48.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        ) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = "Add $itemName")
        }
        return
    }
    Row(
        modifier.semantics(mergeDescendants = false) { stateDescription = "$quantity in order" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedIconButton(onClick = { onChange(quantity - 1) }, enabled = enabled, modifier = Modifier.size(48.dp)) {
            Icon(painterResource(R.drawable.ic_remove), contentDescription = "One less $itemName")
        }
        Text(
            quantity.toString(),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.widthIn(min = 32.dp).padding(horizontal = 4.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        FilledIconButton(onClick = { onChange(quantity + 1) }, enabled = enabled && quantity < max, modifier = Modifier.size(48.dp)) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = "One more $itemName")
        }
    }
}

/** A single figure with its label, for summary rows. */
@Composable
fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    tone: StatusTone = StatusTone.Neutral,
    caption: String? = null,
) {
    val ext = FieldSyncColors.extended
    val scheme = MaterialTheme.colorScheme
    val accent = when (tone) {
        StatusTone.Neutral -> scheme.onSurface
        StatusTone.Brand -> scheme.primary
        StatusTone.Success -> ext.success
        StatusTone.Warning -> ext.warning
        StatusTone.Danger -> scheme.error
    }
    AppCard(modifier = modifier) {
        Column(Modifier.padding(14.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1)
            Text(
                value,
                style = MaterialTheme.typography.headlineSmall,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            caption?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) }
        }
    }
}

/** Big, high-contrast table number used on order cards and the floor plan. */
@Composable
fun TableBadge(table: Int, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(52.dp)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .semantics(mergeDescendants = true) { contentDescription = "Table $table" },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("TABLE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(
                table.toString(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

/**
 * An order as a card: table, waiter, age, status and its dishes. [footer] holds role-specific
 * actions (kitchen buttons) or notices (not yet received by the kitchen).
 */
@Composable
fun OrderCard(
    order: Order,
    now: Long,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
    showPrices: Boolean = true,
    footer: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    AppCard(modifier = modifier, border = highlight, containerColor = if (highlight) FieldSyncColors.extended.successContainer else FieldSyncColors.extended.card) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // The status pill sits under the text rather than beside it, so long names and large
            // font sizes never squeeze the header.
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TableBadge(order.tableNumber)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "${order.waiterName} · ${order.itemCount} item${if (order.itemCount == 1) "" else "s"}",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val since = order.statusChangedAt ?: order.sentAt ?: order.createdAt
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(painterResource(R.drawable.ic_schedule), contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                        Text(
                            if (order.status.isOpen) {
                                // "Sent 1:21 pm · just now" or "Sent 1:21 pm · preparing for 6 min"
                                val sent = "Sent ${formatClock(order.sentAt ?: since)}"
                                if (now - since < 60_000) "$sent · just now" else "$sent · ${order.status.label.lowercase()} for ${formatElapsed(since, now)}"
                            } else {
                                "${order.status.label} at ${formatClock(since)}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    OrderStatusPill(order.status)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                order.lines.forEach { line ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${line.quantity}×",
                            style = MaterialTheme.typography.titleSmall,
                            color = scheme.primary,
                            modifier = Modifier.width(36.dp),
                        )
                        Text(line.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        if (showPrices) {
                            Text(formatMoney(line.totalMinor), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (order.note.isNotBlank()) {
                Surface(color = scheme.tertiaryContainer, contentColor = scheme.onTertiaryContainer, shape = MaterialTheme.shapes.extraSmall) {
                    Text("Note: ${order.note}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp).fillMaxWidth())
                }
            }
            if (showPrices) {
                Row {
                    Text("Total", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text(formatMoney(order.totalMinor), style = MaterialTheme.typography.titleSmall)
                }
            }
            footer?.invoke()
        }
    }
}

/** Waiter: confirms a ready order has been collected from the kitchen. */
@Composable
fun PickUpButton(busy: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        enabled = !busy,
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(containerColor = FieldSyncColors.extended.success, contentColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.fillMaxWidth().height(52.dp),
    ) {
        Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(8.dp))
        Text("Picked up", style = MaterialTheme.typography.titleSmall)
    }
}

/**
 * Confirm button for dialogs that delete or undo something. Filled in the error container so it
 * never looks like the brand accent (in dark theme the plain error red is close to the peach).
 */
@Composable
fun DestructiveButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) { Text(text) }
}

/** Small round indicator + label for the device link, shown in every top bar. */
@Composable
fun LinkIndicator(phase: LinkPhase, onClick: () -> Unit) {
    val ext = FieldSyncColors.extended
    val scheme = MaterialTheme.colorScheme
    val (label, dot, pulsing) = when (phase) {
        is LinkPhase.Live -> if (phase.reconnecting) {
            Triple("Reconnecting…", ext.warning, true)
        } else {
            Triple(
                if (phase.peers.size == 1) "Linked" else "Linked · ${phase.peers.size}",
                if (phase.warning != null) ext.warning else ext.success,
                phase.syncing,
            )
        }
        is LinkPhase.Connecting, is LinkPhase.AwaitingApproval -> Triple("Linking…", ext.warning, true)
        is LinkPhase.Failed -> Triple("Link error", scheme.error, false)
        LinkPhase.Idle -> Triple("Offline", ext.neutral, false)
    }
    val alpha = if (pulsing) {
        val transition = rememberInfiniteTransition(label = "link")
        transition.animateFloat(1f, 0.3f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulse").value
    } else {
        1f
    }
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = scheme.surfaceContainerHigh,
        contentColor = scheme.onSurface,
        modifier = Modifier.padding(end = 4.dp).semantics { contentDescription = "Device link: $label. Open link" },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Box(Modifier.size(8.dp).alpha(alpha).clip(CircleShape).background(dot))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** App bar for secondary screens, with a back arrow. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopAppBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
            }
        },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            titleContentColor = MaterialTheme.colorScheme.onBackground,
            navigationIconContentColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

/** Top bar for a role's main screens: title, who is using the phone, link status and settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainTopBar(
    title: String,
    subtitle: String?,
    onOpenLink: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    TopAppBar(
        title = {
            Column {
                Text(title, style = MaterialTheme.typography.titleLarge)
                subtitle?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        actions = {
            LinkIndicator(LocalLinkPhase.current, onOpenLink)
            IconButton(onClick = onOpenSettings) {
                Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            titleContentColor = MaterialTheme.colorScheme.onBackground,
            actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    )
}
