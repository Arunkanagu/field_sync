package dev.nura.app.field.sync.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nura.app.field.sync.R
import dev.nura.app.field.sync.core.device.DeviceSettingsRepository
import dev.nura.app.field.sync.core.util.formatClock
import dev.nura.app.field.sync.domain.model.Role
import dev.nura.app.field.sync.domain.model.TrustedDevice
import dev.nura.app.field.sync.ui.components.AppCard
import dev.nura.app.field.sync.ui.components.BackTopAppBar
import dev.nura.app.field.sync.ui.components.DestructiveButton
import dev.nura.app.field.sync.ui.components.ErrorSnackbarEffect
import dev.nura.app.field.sync.ui.components.IconBadge
import dev.nura.app.field.sync.ui.components.InitialsAvatar
import dev.nura.app.field.sync.ui.components.ListRowCard
import dev.nura.app.field.sync.ui.components.QuantityStepper
import dev.nura.app.field.sync.ui.components.SectionHeader
import dev.nura.app.field.sync.ui.components.StatusPill
import dev.nura.app.field.sync.ui.components.StatusTone
import dev.nura.app.field.sync.ui.components.icon

@Composable
fun SettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    var forgetting by remember { mutableStateOf<TrustedDevice?>(null) }
    ErrorSnackbarEffect(state.message, snackbar, viewModel::dismissMessage)

    Scaffold(
        topBar = { BackTopAppBar("Settings", onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.profile?.let { profile ->
                AppCard {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        InitialsAvatar(profile.userName, size = 52.dp)
                        Column(Modifier.weight(1f)) {
                            Text(profile.userName, style = MaterialTheme.typography.titleMedium)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(painterResource(R.drawable.ic_lock), contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    profile.deviceCode,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        StatusPill(profile.role.displayName, StatusTone.Brand, icon = profile.role.icon)
                    }
                }

                if (profile.role == Role.WAITER) {
                    SectionHeader("Floor plan", Modifier.padding(top = 8.dp))
                    AppCard {
                        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Number of tables", style = MaterialTheme.typography.titleSmall)
                                Text("Shown on the Tables tab.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            QuantityStepper(
                                quantity = state.tableCount,
                                onChange = { viewModel.setTableCount(it.coerceAtLeast(DeviceSettingsRepository.MIN_TABLES)) },
                                itemName = "table",
                                max = DeviceSettingsRepository.MAX_TABLES,
                            )
                        }
                    }
                }
            }

            SectionHeader("Linked phones", Modifier.padding(top = 8.dp))
            if (state.devices.isEmpty()) {
                Text(
                    "No phones linked yet. Phones you link with are remembered, so the code is only checked once.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            state.devices.forEach { device ->
                ListRowCard(
                    title = device.displayName,
                    subtitle = "${device.role.displayName} · " + (device.lastSyncAt?.let { "last synced ${formatClock(it)}" } ?: "not synced yet"),
                    leading = { IconBadge(device.role.icon) },
                    trailing = { TextButton(onClick = { forgetting = device }) { Text("Forget") } },
                )
            }

            SectionHeader("Danger zone", Modifier.padding(top = 16.dp))
            AppCard(border = true) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Reset this phone", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Erases the menu, all orders and linked phones on this phone, and lets you pick a new name and role. Other phones keep their data.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = { confirmReset = true },
                        enabled = !state.resetting,
                        shape = MaterialTheme.shapes.small,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Reset phone") }
                }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            icon = { Icon(painterResource(R.drawable.ic_warning), contentDescription = null) },
            title = { Text("Reset this phone?") },
            text = { Text("All menu items, orders and linked phones on this phone are deleted. Orders not yet handed to the Admin will be lost. This can't be undone.") },
            confirmButton = { DestructiveButton("Erase and reset") { confirmReset = false; viewModel.reset() } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
    forgetting?.let { device ->
        AlertDialog(
            onDismissRequest = { forgetting = null },
            title = { Text("Forget ${device.displayName}?") },
            text = { Text("The next time these phones link, both screens show a code to check again.") },
            confirmButton = { TextButton(onClick = { forgetting = null; viewModel.forget(device) }) { Text("Forget") } },
            dismissButton = { TextButton(onClick = { forgetting = null }) { Text("Cancel") } },
        )
    }
}
