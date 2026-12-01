package dev.nura.app.field.sync.feature.link

import android.content.Intent
import android.net.wifi.WifiManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nura.app.field.sync.R
import dev.nura.app.field.sync.core.security.PairingRequest
import dev.nura.app.field.sync.core.sync.LinkPhase
import dev.nura.app.field.sync.core.sync.LinkedPeer
import dev.nura.app.field.sync.core.wifi.PeerStatus
import dev.nura.app.field.sync.core.wifi.WifiDirectPermissions
import dev.nura.app.field.sync.domain.model.Role
import dev.nura.app.field.sync.ui.components.AppCard
import dev.nura.app.field.sync.ui.components.DestructiveButton
import dev.nura.app.field.sync.ui.components.ErrorSnackbarEffect
import dev.nura.app.field.sync.ui.components.IconBadge
import dev.nura.app.field.sync.ui.components.ListRowCard
import dev.nura.app.field.sync.ui.components.MainTopBar
import dev.nura.app.field.sync.ui.components.MessageCard
import dev.nura.app.field.sync.ui.components.SectionHeader
import dev.nura.app.field.sync.ui.components.icon
import dev.nura.app.field.sync.ui.theme.FieldSyncColors
import kotlinx.coroutines.delay

/**
 * Connects this phone with nearby phones over Wi-Fi Direct. Once linked, menu and orders are
 * exchanged every few seconds, encrypted, without internet.
 */
@Composable
fun LinkScreen(
    subtitle: String?,
    onOpenSettings: () -> Unit,
    viewModel: LinkViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    ErrorSnackbarEffect(state.message, snackbar, viewModel::dismissMessage)

    var hasPermissions by remember { mutableStateOf(WifiDirectPermissions.hasRequired(context)) }
    var needsLocation by remember { mutableStateOf(WifiDirectPermissions.needsLocationServices(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasPermissions = WifiDirectPermissions.hasRequired(context)
        needsLocation = WifiDirectPermissions.needsLocationServices(context)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasPermissions = WifiDirectPermissions.hasRequired(context)
    }
    val role = state.profile?.role
    val phase = state.phase

    // Wi-Fi itself, not Wi-Fi Direct: on Android 13+ Wi-Fi Direct only switches on when a phone
    // starts searching, so its "off" state is not something the user needs to fix.
    val wifiManager = remember { context.applicationContext.getSystemService(WifiManager::class.java) }
    var wifiOn by remember { mutableStateOf(wifiManager?.isWifiEnabled != false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { wifiOn = wifiManager?.isWifiEnabled != false }
    LaunchedEffect(state.wifi.isEnabled) { wifiOn = wifiManager?.isWifiEnabled != false }

    var confirmDisconnect by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { MainTopBar("Link", subtitle, onOpenLink = {}, onOpenSettings = onOpenSettings) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            when {
                !state.wifi.isSupported -> {
                    MessageCard("Wi-Fi Direct not available", "This phone does not support Wi-Fi Direct, so it can't link with other phones.", isError = true)
                    return@Column
                }
                !hasPermissions -> {
                    MessageCard(
                        "Allow nearby devices",
                        "TableSync needs this permission to find and connect to the other phones in the restaurant. No internet is used.",
                        icon = R.drawable.ic_phone_link,
                    ) {
                        Button(
                            onClick = { permissionLauncher.launch(WifiDirectPermissions.required + WifiDirectPermissions.optional) },
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.padding(top = 8.dp),
                        ) { Text("Allow") }
                    }
                    return@Column
                }
                needsLocation -> MessageCard("Turn on location", "Android needs location services on to find nearby phones.") {
                    TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) { Text("Open location settings") }
                }
                !wifiOn -> MessageCard("Turn on Wi-Fi", "Wi-Fi must be on. It doesn't need to be connected to a network.") {
                    TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }) { Text("Open Wi-Fi settings") }
                }
            }

            StatusPanel(
                phase,
                role,
                onCancel = viewModel::disconnect,
                onDisconnect = { confirmDisconnect = true },
                onRetry = viewModel::retry,
                onDismiss = viewModel::dismissError,
                onHost = viewModel::host,
            )

            val connected = state.wifi.connection != null
            // The kitchen hosts; it never joins another phone, or the phones would split into two links.
            if (!connected && role != Role.KITCHEN) {
                SectionHeader("Nearby phones", Modifier.padding(top = 8.dp))
                Text(
                    "Open TableSync on the other phone too. Phones are listed by their system name; after connecting, both screens show the TableSync device name to confirm.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = viewModel::findDevices,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_search), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(if (state.wifi.isDiscovering) "Searching… tap to refresh" else "Find nearby phones")
                }
                if (state.wifi.isDiscovering) LinearProgressIndicator(Modifier.fillMaxWidth())
                // Once a phone hosts the link, everyone joins that one. Inviting a phone that is
                // already in the link can pull it out, so other phones get no button then.
                val hostVisible = state.wifi.peers.any { it.isHosting }
                state.wifi.peers.forEach { peer ->
                    val canInvite = peer.isHosting || !hostVisible
                    ListRowCard(
                        title = peer.name,
                        subtitle = when {
                            peer.isHosting -> "Hosting the link"
                            !canInvite -> "Not hosting · join the hosting phone"
                            else -> peer.status.label
                        },
                        leading = { IconBadge(R.drawable.ic_phone_link) },
                        trailing = {
                            if (canInvite) {
                                FilledTonalButton(
                                    onClick = { viewModel.connect(peer) },
                                    enabled = peer.status == PeerStatus.AVAILABLE || (peer.isHosting && peer.status != PeerStatus.INVITED),
                                ) { Text(if (peer.isHosting) "Join" else "Connect") }
                            }
                        },
                    )
                }
                if (state.wifi.isDiscovering && state.wifi.peers.isEmpty()) {
                    Text(
                        "No phones found yet. Keep TableSync open on the other phone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            state.profile?.let {
                Text(
                    "This phone: ${it.deviceCode} · ${it.userName} · ${it.role.displayName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }

    if (confirmDisconnect) {
        val hosting = state.wifi.connection?.isGroupOwner == true
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text(if (hosting) "Disconnect every phone?" else "Disconnect from the link?") },
            text = {
                Text(
                    if (hosting) {
                        "This phone hosts the link, so the waiters and the Admin are disconnected too. Orders stop arriving until the link is hosted again and they join."
                    } else {
                        "Orders and status updates stop syncing until this phone joins the link again."
                    },
                )
            },
            confirmButton = { DestructiveButton("Disconnect") { confirmDisconnect = false; viewModel.disconnect() } },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("Stay linked") } },
        )
    }
}

/**
 * Asks this user to compare a new phone's pairing code. Shown over every screen (from the app
 * root), so a phone that is linking never waits unseen on another tab. It closes by itself
 * when the other phone rejects the code or leaves.
 */
@Composable
fun PairingApprovalDialog(request: PairingRequest, onRespond: (Boolean) -> Unit) {
    val peer = request.peer
    AlertDialog(
        onDismissRequest = {},
        icon = { Icon(painterResource(peer.role.icon), contentDescription = null) },
        title = { Text("Link with ${peer.name}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("This ${peer.role.displayName} phone is new to this one. Check that the other screen shows exactly this code:")
                Text(
                    request.code.chunked(3).joinToString(" "),
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 8.dp),
                )
                Text("Only link if the codes match. You won't be asked again for this phone.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = { onRespond(true) }, shape = MaterialTheme.shapes.small) { Text("Codes match") } },
        dismissButton = { TextButton(onClick = { onRespond(false) }) { Text("Reject") } },
    )
}

private fun guidance(role: Role?): String = when (role) {
    Role.WAITER -> "Join the kitchen phone: it is listed as “Hosting the link”. Orders you send reach it within seconds, and its status updates come straight back. The menu comes with it."
    Role.KITCHEN -> "The kitchen hosts the restaurant's link. Waiters and the Admin join it from their Link tab; several can link at once."
    Role.ADMIN -> "Join the kitchen phone (listed as “Hosting the link”) to share the menu. At closing time, join again to collect the day's orders."
    null -> "Connect to another TableSync phone nearby."
}

@Composable
private fun StatusPanel(
    phase: LinkPhase,
    role: Role?,
    onCancel: () -> Unit,
    onDisconnect: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onHost: () -> Unit,
) {
    val ext = FieldSyncColors.extended
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        when (phase) {
            LinkPhase.Idle -> MessageCard(if (role == Role.KITCHEN) "Not hosting" else "Not linked", guidance(role), icon = R.drawable.ic_phone_link) {
                if (role == Role.KITCHEN) {
                    Button(onClick = onHost, shape = MaterialTheme.shapes.small, modifier = Modifier.padding(top = 8.dp)) { Text("Host the link") }
                }
            }
            is LinkPhase.AwaitingApproval -> MessageCard("Check the code", "Compare the code on both phones.", icon = R.drawable.ic_lock)
            is LinkPhase.Connecting -> MessageCard("Linking", phase.message, icon = R.drawable.ic_sync) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 10.dp))
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
            is LinkPhase.Failed -> MessageCard("Link stopped", phase.message, isError = true) {
                Row {
                    TextButton(onClick = onRetry) { Text("Try again") }
                    TextButton(onClick = onDismiss) { Text("Dismiss") }
                }
            }
            is LinkPhase.Live -> AppCard(containerColor = ext.successContainer) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconBadge(R.drawable.ic_check_circle, container = ext.success.copy(alpha = 0.15f), tint = ext.success)
                        Column(Modifier.weight(1f)) {
                            Text("Linked", style = MaterialTheme.typography.titleMedium, color = ext.onSuccessContainer)
                            Text(
                                if (phase.syncing) "Sharing changes…" else "Changes are shared every few seconds.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ext.onSuccessContainer,
                            )
                        }
                    }
                    phase.peers.forEach { LinkedPeerRow(it) }
                    Text(
                        "Sent ${phase.totals.sent} · Received ${phase.totals.received}" +
                            if (phase.totals.rejected > 0) " · Rejected ${phase.totals.rejected}" else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = ext.onSuccessContainer,
                    )
                    phase.warning?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.error) }
                    OutlinedButton(onClick = onDisconnect, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) { Text("Disconnect") }
                }
            }
        }
    }
}

@Composable
private fun LinkedPeerRow(peer: LinkedPeer) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }
    val seconds = ((now - peer.lastSyncAt) / 1000).coerceAtLeast(0)
    ListRowCard(
        title = peer.identity.name,
        subtitle = "${peer.identity.role.displayName} · synced ${if (seconds < 2) "just now" else "${seconds}s ago"}" +
            if (peer.newlyPaired) " · newly paired" else "",
        leading = { IconBadge(peer.identity.role.icon) },
    )
}
