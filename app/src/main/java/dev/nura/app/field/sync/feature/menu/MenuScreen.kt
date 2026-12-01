package dev.nura.app.field.sync.feature.menu

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nura.app.field.sync.R
import dev.nura.app.field.sync.domain.model.MenuItem
import dev.nura.app.field.sync.ui.components.AppCard
import dev.nura.app.field.sync.ui.components.EmptyState
import dev.nura.app.field.sync.ui.components.ErrorSnackbarEffect
import dev.nura.app.field.sync.ui.components.MainTopBar
import dev.nura.app.field.sync.ui.components.MenuPrice
import dev.nura.app.field.sync.ui.components.StatTile
import dev.nura.app.field.sync.ui.components.StatusPill
import dev.nura.app.field.sync.ui.components.StatusTone
import dev.nura.app.field.sync.ui.components.appTextFieldColors
import dev.nura.app.field.sync.ui.theme.FieldSyncColors

/**
 * The menu. On the Admin phone dishes can be added, edited and switched on or off; elsewhere
 * (kitchen) it is read-only and arrives over the link.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MenuScreen(
    editable: Boolean,
    subtitle: String?,
    onOpenLink: () -> Unit,
    onOpenSettings: () -> Unit,
    onAddDish: () -> Unit,
    onEditDish: (String) -> Unit,
    message: String?,
    onMessageShown: () -> Unit,
    viewModel: MenuViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    ErrorSnackbarEffect(state.message, snackbar, viewModel::dismissMessage)
    ErrorSnackbarEffect(message, snackbar, onMessageShown)

    Scaffold(
        topBar = { MainTopBar("Menu", subtitle, onOpenLink, onOpenSettings) },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (editable) {
                ExtendedFloatingActionButton(
                    onClick = onAddDish,
                    icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                    text = { Text("Add dish") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
    ) { padding ->
        if (!state.loading && state.total == 0) {
            EmptyState(
                title = if (editable) "Your menu is empty" else "No menu yet",
                text = if (editable) {
                    "Add dishes with their price and any offer. Kitchen and waiter phones get the menu when they link."
                } else {
                    "The menu arrives from the Admin phone. Link with the Admin phone, or with a phone that already has the menu."
                },
                icon = R.drawable.ic_menu_book,
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "stats") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("Dishes", state.total.toString(), Modifier.weight(1f))
                    StatTile("On offer", state.offers.toString(), Modifier.weight(1f), tone = if (state.offers > 0) StatusTone.Warning else StatusTone.Neutral)
                    StatTile("Sold out", state.unavailable.toString(), Modifier.weight(1f), tone = if (state.unavailable > 0) StatusTone.Danger else StatusTone.Neutral)
                }
            }
            item(key = "search") {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::setQuery,
                    placeholder = { Text("Search dishes or categories") },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.small,
                    colors = appTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics { contentDescription = "Search menu" },
                )
            }
            state.sections.forEach { (category, items) ->
                stickyHeader(key = "h-$category") {
                    Text(
                        "$category · ${items.size}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(top = 14.dp, bottom = 6.dp)
                            .semantics { heading() },
                    )
                }
                items(items, key = { it.id }) { item ->
                    DishRow(
                        item = item,
                        editable = editable,
                        onClick = { onEditDish(item.id) },
                        onToggle = { viewModel.setAvailable(item, it) },
                    )
                }
            }
            if (state.sections.isEmpty()) {
                item(key = "none") {
                    Text(
                        "No dishes match “${state.query}”.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DishRow(item: MenuItem, editable: Boolean, onClick: () -> Unit, onToggle: (Boolean) -> Unit) {
    AppCard(onClick = if (editable) onClick else null, containerColor = FieldSyncColors.extended.card) {
        Row(
            Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (item.isAvailable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MenuPrice(item)
            }
            if (editable) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Switch(
                        checked = item.isAvailable,
                        onCheckedChange = onToggle,
                        modifier = Modifier.semantics { contentDescription = "${item.name} available" },
                    )
                    Text(
                        if (item.isAvailable) "Available" else "Sold out",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (!item.isAvailable) {
                StatusPill("Sold out", StatusTone.Danger)
            }
        }
    }
}
