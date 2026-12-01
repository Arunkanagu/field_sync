package dev.nura.app.field.sync.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.nura.app.field.sync.core.database.AppDatabase
import dev.nura.app.field.sync.core.device.DeviceSettingsRepository
import dev.nura.app.field.sync.core.security.PairingManager
import dev.nura.app.field.sync.core.sync.SyncManager
import dev.nura.app.field.sync.core.util.runSuspendCatching
import dev.nura.app.field.sync.domain.model.DeviceProfile
import dev.nura.app.field.sync.domain.model.TrustedDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class SettingsUiState(
    val profile: DeviceProfile? = null,
    val tableCount: Int = DeviceSettingsRepository.DEFAULT_TABLE_COUNT,
    val devices: List<TrustedDevice> = emptyList(),
    val resetting: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val deviceSettings: DeviceSettingsRepository,
    private val pairingManager: PairingManager,
    private val syncManager: SyncManager,
    private val database: AppDatabase,
) : ViewModel() {

    private val transient = MutableStateFlow(SettingsUiState())

    val state: StateFlow<SettingsUiState> = combine(
        deviceSettings.profile,
        deviceSettings.tableCount,
        pairingManager.observeDevices(),
        transient,
    ) { profile, tables, devices, t ->
        t.copy(profile = profile, tableCount = tables, devices = devices)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun setTableCount(count: Int) {
        viewModelScope.launch { deviceSettings.setTableCount(count) }
    }

    fun forget(device: TrustedDevice) {
        viewModelScope.launch {
            runSuspendCatching { pairingManager.forget(device.deviceId) }
                .onSuccess { transient.update { it.copy(message = "${device.displayName} forgotten. Linking again asks for the code.") } }
                .onFailure { e -> transient.update { it.copy(message = e.message) } }
        }
    }

    /** Erases every order, the menu, linked phones and the profile. The app returns to setup. */
    fun reset() {
        transient.update { it.copy(resetting = true) }
        viewModelScope.launch {
            runSuspendCatching {
                syncManager.shutdown()
                withContext(Dispatchers.IO) { database.clearAllTables() }
                deviceSettings.clear()
            }.onFailure { e -> transient.update { it.copy(resetting = false, message = e.message) } }
        }
    }

    fun dismissMessage() = transient.update { it.copy(message = null) }
}
