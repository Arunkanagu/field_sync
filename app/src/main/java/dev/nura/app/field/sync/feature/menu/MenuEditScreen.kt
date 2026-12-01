package dev.nura.app.field.sync.feature.menu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nura.app.field.sync.R
import dev.nura.app.field.sync.core.util.currencySymbol
import dev.nura.app.field.sync.core.util.formatMoney
import dev.nura.app.field.sync.domain.model.MenuItem
import dev.nura.app.field.sync.ui.components.AppCard
import dev.nura.app.field.sync.ui.components.BackTopAppBar
import dev.nura.app.field.sync.ui.components.InlineError
import dev.nura.app.field.sync.ui.components.DestructiveButton
import dev.nura.app.field.sync.ui.components.OfferBadge
import dev.nura.app.field.sync.ui.components.SectionHeader
import dev.nura.app.field.sync.ui.components.appTextFieldColors

private val OFFER_PRESETS = listOf(0, 5, 10, 15, 20, 25, 50)

/** Add or edit a dish: name, category, price, offer and availability. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MenuEditScreen(
    onBack: () -> Unit,
    onDone: (String) -> Unit,
    viewModel: MenuEditViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.done) { state.done?.let(onDone) }

    Scaffold(
        topBar = {
            BackTopAppBar(if (state.isNew) "Add dish" else "Edit dish", onBack) {
                if (!state.isNew) {
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(painterResource(R.drawable.ic_delete), contentDescription = "Remove dish", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        bottomBar = {
            Column(Modifier.padding(16.dp).imePadding()) {
                Button(
                    onClick = viewModel::save,
                    enabled = state.canSave,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) { Text(if (state.isNew) "Add to menu" else "Save changes", style = MaterialTheme.typography.titleMedium) }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = state.name,
                onValueChange = viewModel::setName,
                label = { Text("Dish name") },
                placeholder = { Text("e.g. Paneer Tikka") },
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                colors = appTextFieldColors(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.category,
                    onValueChange = viewModel::setCategory,
                    label = { Text("Category") },
                    placeholder = { Text("e.g. Starters") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.small,
                    colors = appTextFieldColors(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.categories.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.categories.forEach { category ->
                            FilterChip(
                                selected = state.category.equals(category, ignoreCase = true),
                                onClick = { viewModel.setCategory(category) },
                                label = { Text(category) },
                            )
                        }
                    }
                }
            }
            OutlinedTextField(
                value = state.price,
                onValueChange = viewModel::setPrice,
                label = { Text("Price") },
                prefix = { Text(currencySymbol()) },
                isError = state.priceError != null,
                supportingText = state.priceError?.let { { Text(it) } },
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                colors = appTextFieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth(),
            )

            AppCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader("Offer") {
                        Text(if (state.offer == 0) "None" else "${state.offer}% off", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OFFER_PRESETS.forEach { preset ->
                            FilterChip(
                                selected = state.offer == preset,
                                onClick = { viewModel.setOffer(preset) },
                                label = { Text(if (preset == 0) "No offer" else "$preset%") },
                            )
                        }
                    }
                    Slider(
                        value = state.offer.toFloat(),
                        // Continuous track (89 tick marks would be noise); the value snaps to whole percents.
                        onValueChange = { viewModel.setOffer(kotlin.math.round(it).toInt()) },
                        valueRange = 0f..MenuItem.MAX_OFFER_PERCENT.toFloat(),
                        modifier = Modifier.semantics { contentDescription = "Offer percentage" },
                    )
                    val final = state.finalPriceMinor
                    if (final != null && state.priceMinor != null && state.priceMinor!! > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Guests pay", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(formatMoney(final), style = MaterialTheme.typography.titleMedium)
                            if (state.offer > 0) {
                                Text(
                                    formatMoney(state.priceMinor!!),
                                    style = MaterialTheme.typography.bodyMedium,
                                    textDecoration = TextDecoration.LineThrough,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OfferBadge(state.offer)
                            }
                        }
                    }
                }
            }

            AppCard {
                Row(
                    Modifier
                        .toggleable(value = state.available, role = SemanticsRole.Switch, onValueChange = viewModel::setAvailable)
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Available today", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Turn off when the dish is sold out. Waiters can't add it to orders.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // The row handles the tap, so the whole card toggles and TalkBack reads it once.
                    Switch(checked = state.available, onCheckedChange = null)
                }
            }
            state.error?.let { InlineError(it) }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Remove ${state.name.trim()}?") },
            text = { Text("It disappears from the menu on every phone after the next link. Orders already taken keep it.") },
            confirmButton = { DestructiveButton("Remove") { confirmDelete = false; viewModel.delete() } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep") } },
        )
    }
}
