package dev.nura.app.field.sync.feature.link

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.nura.app.field.sync.core.device.DeviceSettingsRepository
import dev.nura.app.field.sync.core.sync.LinkPhase
import dev.nura.app.field.sync.core.sync.SyncManager
import dev.nura.app.field.sync.core.util.runSuspendCatching
import dev.nura.app.field.sync.core.wifi.NearbyPeer
import dev.nura.app.field.sync.core.wifi.WifiDirectManager
import dev.nura.app.field.sync.core.wifi.WifiDirectState
import dev.nura.app.field.sync.domain.model.DeviceProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

data class LinkUiState(
    val wifi: WifiDirectState,
    val phase: LinkPhase,
    val profile: DeviceProfile? = null,
    val message: String? = null,
)

@HiltViewModel
class LinkViewModel @Inject constructor(
    private val wifiDirect: WifiDirectManager,
    private val syncManager: SyncManager,
    deviceSettings: DeviceSettingsRepository,
) : ViewModel() {

    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<LinkUiState> = combine(wifiDirect.state, syncManager.phase, deviceSettings.profile, message) { wifi, phase, profile, msg ->
        LinkUiState(wifi, phase, profile, msg)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        LinkUiState(wifiDirect.state.value, syncManager.phase.value),
    )

    fun findDevices() = wifiAction { wifiDirect.discoverPeers() }

    private var inviteWatch: Job? = null

    fun connect(peer: NearbyPeer) = wifiAction {
        message.value = "Invitation sent to ${peer.name}. Accept it on that phone."
        wifiDirect.connect(peer.address)
        watchInvite(peer)
    }

    /** Kitchen: host the restaurant's link on this phone. */
    fun host() = wifiAction { syncManager.startHosting() }

    /**
     * Android drops an unanswered invitation without telling anyone. Say so, and point at the
     * likely cause: the invited phone is already in another phone's link, so it can't accept.
     */
    private fun watchInvite(peer: NearbyPeer) {
        inviteWatch?.cancel()
        inviteWatch = viewModelScope.launch {
            val joined = withTimeoutOrNull(INVITE_TIMEOUT_MS) { wifiDirect.state.first { it.connection != null } }
            if (joined != null) return@launch
            // No cancelConnect here: it can make the invited phone drop the link it is already in.
            message.value = if (peer.isHosting) {
                "${peer.name} didn't let this phone join. Check that TableSync is open on it, then try again."
            } else {
                "${peer.name} didn't answer. It may already be linked to another phone: join the phone listed as “Hosting the link” instead."
            }
        }
    }

    fun disconnect() = syncManager.disconnect()
    fun retry() = syncManager.retry()
    fun dismissError() = syncManager.dismissError()
    fun dismissMessage() = message.update { null }

    private fun wifiAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            runSuspendCatching { block() }.onFailure { e -> message.value = e.message }
        }
    }

    private companion object {
        /** Longer than Android keeps an invitation open, so a slow accept still counts. */
        const val INVITE_TIMEOUT_MS = 45_000L
    }
}
