package dev.nura.app.field.sync.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.nura.app.field.sync.core.device.DeviceSettingsRepository
import dev.nura.app.field.sync.core.notify.OrderAlerts
import dev.nura.app.field.sync.core.notify.PairingAlerts
import dev.nura.app.field.sync.core.security.PairingRequest
import dev.nura.app.field.sync.core.sync.LinkPhase
import dev.nura.app.field.sync.core.sync.SyncManager
import dev.nura.app.field.sync.data.repository.OrderRepository
import dev.nura.app.field.sync.domain.model.DeviceProfile
import dev.nura.app.field.sync.domain.model.OrderStatus
import dev.nura.app.field.sync.domain.model.Role
import dev.nura.app.field.sync.feature.kitchen.KitchenBoardScreen
import dev.nura.app.field.sync.feature.link.LinkScreen
import dev.nura.app.field.sync.feature.link.PairingApprovalDialog
import dev.nura.app.field.sync.feature.menu.MenuEditScreen
import dev.nura.app.field.sync.feature.menu.MenuScreen
import dev.nura.app.field.sync.feature.orders.OrdersScreen
import dev.nura.app.field.sync.feature.report.DayEndScreen
import dev.nura.app.field.sync.feature.report.ReportScreen
import dev.nura.app.field.sync.feature.settings.SettingsScreen
import dev.nura.app.field.sync.feature.setup.SetupScreen
import dev.nura.app.field.sync.feature.waiter.TableScreen
import dev.nura.app.field.sync.feature.waiter.TablesScreen
import dev.nura.app.field.sync.ui.components.LocalLinkPhase
import dev.nura.app.field.sync.ui.theme.FieldSyncColors
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

sealed interface RootState {
    data object Loading : RootState
    data object NeedsSetup : RootState
    data class Ready(val profile: DeviceProfile) : RootState
}

@HiltViewModel
class RootViewModel @Inject constructor(
    deviceSettings: DeviceSettingsRepository,
    private val syncManager: SyncManager,
    private val orderAlerts: OrderAlerts,
    private val pairingAlerts: PairingAlerts,
    orders: OrderRepository,
) : ViewModel() {

    val state: StateFlow<RootState> = deviceSettings.profile
        .onEach {
            if (it != null) {
                syncManager.attach()
                orderAlerts.start()
                pairingAlerts.start()
            }
        }
        .map { profile -> if (profile == null) RootState.NeedsSetup else RootState.Ready(profile) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, RootState.Loading)

    val linkPhase: StateFlow<LinkPhase> = syncManager.phase

    /** A new phone's pairing code waiting for this user, whatever screen is open. */
    val approvalRequest: StateFlow<PairingRequest?> = syncManager.approvalRequest

    fun respondToPairing(approved: Boolean) = syncManager.respondToPairing(approved)

    /** Badge counts on bottom tabs: orders ready to serve (waiter), new orders (kitchen). */
    val badges: StateFlow<Map<Tab, Int>> = orders.observeAtTables().map { list ->
        mapOf(
            Tab.ORDERS to list.count { it.status == OrderStatus.READY },
            Tab.BOARD to list.count { it.status == OrderStatus.WAITING },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
}

/** Setup on first start, otherwise the home of this phone's role. */
@Composable
fun AppRoot(viewModel: RootViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val linkPhase by viewModel.linkPhase.collectAsStateWithLifecycle()
    val badges by viewModel.badges.collectAsStateWithLifecycle()
    val approvalRequest by viewModel.approvalRequest.collectAsStateWithLifecycle()

    when (val s = state) {
        RootState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        RootState.NeedsSetup -> SetupScreen()
        is RootState.Ready -> CompositionLocalProvider(LocalLinkPhase provides linkPhase) {
            // Keyed by role so a reset into another role starts with a fresh back stack.
            androidx.compose.runtime.key(s.profile.role, s.profile.deviceId) {
                RoleNavHost(s.profile, badges)
            }
            approvalRequest?.let { PairingApprovalDialog(it, viewModel::respondToPairing) }
        }
    }
}

/** Switches tab without stacking copies: the home stays at the root, and each tab keeps its state. */
private fun NavHostController.navigateToTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
private fun TabBar(tabs: List<Tab>, currentRoute: String?, badges: Map<Tab, Int>, onSelect: (Tab) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    NavigationBar(containerColor = FieldSyncColors.extended.card, tonalElevation = 0.dp) {
        tabs.forEach { tab ->
            val count = badges[tab] ?: 0
            NavigationBarItem(
                selected = currentRoute == tab.route,
                onClick = { onSelect(tab) },
                icon = {
                    BadgedBox(badge = { if (count > 0) Badge { Text(count.toString()) } }) {
                        Icon(painterResource(tab.icon), contentDescription = null)
                    }
                },
                label = { Text(tab.label, style = MaterialTheme.typography.labelMedium) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = scheme.onPrimary,
                    indicatorColor = scheme.primary,
                    selectedTextColor = scheme.primary,
                    unselectedIconColor = scheme.onSurfaceVariant,
                    unselectedTextColor = scheme.onSurfaceVariant,
                ),
            )
        }
    }
}

@Composable
private fun RoleNavHost(profile: DeviceProfile, badges: Map<Tab, Int>) {
    val navController = rememberNavController()
    val tabs = Tab.forRole(profile.role)
    val tabRoutes = tabs.map { it.route }.toSet()
    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    val subtitle = "${profile.userName} · ${profile.role.displayName}"
    val openLink = { navController.navigateToTab(Routes.LINK) }
    val openSettings = { navController.navigate(Routes.SETTINGS) }
    val back: () -> Unit = { navController.popBackStack() }

    Scaffold(
        bottomBar = {
            if (currentRoute in tabRoutes) TabBar(tabs, currentRoute, badges) { navController.navigateToTab(it.route) }
        },
    ) { innerPadding ->
        // Only the bar's height is applied here; each screen handles the status bar itself.
        val bottom = PaddingValues(bottom = innerPadding.calculateBottomPadding())
        NavHost(
            navController = navController,
            startDestination = tabs.first().route,
            modifier = Modifier.padding(bottom).consumeWindowInsets(bottom),
        ) {
            composable(Routes.TABLES) { entry ->
                val handle = entry.savedStateHandle
                val message by handle.getStateFlow<String?>(Routes.RESULT_MESSAGE, null).collectAsStateWithLifecycle()
                TablesScreen(
                    subtitle = subtitle,
                    onOpenTable = { navController.navigate(Routes.table(it)) },
                    onOpenOrders = { navController.navigateToTab(Routes.ORDERS) },
                    onOpenLink = openLink,
                    onOpenSettings = openSettings,
                    message = message,
                    onMessageShown = { handle[Routes.RESULT_MESSAGE] = null },
                )
            }
            composable(Routes.TABLE, arguments = listOf(navArgument(Routes.ARG_TABLE) { type = NavType.IntType })) {
                TableScreen(
                    onClose = { message ->
                        navController.previousBackStackEntry?.savedStateHandle?.set(Routes.RESULT_MESSAGE, message)
                        navController.popBackStack()
                    },
                    onOpenLink = openLink,
                )
            }
            composable(Routes.ORDERS) {
                OrdersScreen(
                    subtitle = subtitle,
                    isWaiter = profile.role == Role.WAITER,
                    onOpenLink = openLink,
                    onOpenSettings = openSettings,
                )
            }
            composable(Routes.BOARD) {
                KitchenBoardScreen(subtitle = subtitle, onOpenLink = openLink, onOpenSettings = openSettings)
            }
            composable(Routes.MENU) { entry ->
                val handle = entry.savedStateHandle
                val message by handle.getStateFlow<String?>(Routes.RESULT_MESSAGE, null).collectAsStateWithLifecycle()
                MenuScreen(
                    editable = profile.role == Role.ADMIN,
                    subtitle = subtitle,
                    onOpenLink = openLink,
                    onOpenSettings = openSettings,
                    onAddDish = { navController.navigate(Routes.menuEdit()) },
                    onEditDish = { navController.navigate(Routes.menuEdit(it)) },
                    message = message,
                    onMessageShown = { handle[Routes.RESULT_MESSAGE] = null },
                )
            }
            composable(
                Routes.MENU_EDIT,
                arguments = listOf(
                    navArgument(Routes.ARG_ID) {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) {
                MenuEditScreen(
                    onBack = back,
                    onDone = { message ->
                        navController.previousBackStackEntry?.savedStateHandle?.set(Routes.RESULT_MESSAGE, message)
                        navController.popBackStack()
                    },
                )
            }
            composable(Routes.REPORT) {
                ReportScreen(subtitle = subtitle, onOpenLink = openLink, onOpenSettings = openSettings)
            }
            composable(Routes.DAY_END) {
                DayEndScreen(subtitle = subtitle, onOpenLink = openLink, onOpenSettings = openSettings)
            }
            composable(Routes.LINK) {
                LinkScreen(subtitle = subtitle, onOpenSettings = openSettings)
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(onBack = back)
            }
        }
    }
}
