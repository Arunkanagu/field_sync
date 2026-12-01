package dev.nura.app.field.sync.feature.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.nura.app.field.sync.core.device.DeviceSettingsRepository
import dev.nura.app.field.sync.core.util.runSuspendCatching
import dev.nura.app.field.sync.domain.model.Role
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SetupUiState(
    val deviceCode: String = "",
    val name: String = "",
    val role: Role? = null,
    val saving: Boolean = false,
    val error: String? = null,
) {
    val nameValid: Boolean get() = name.trim().length in 2..DeviceSettingsRepository.MAX_NAME_LENGTH
    val canStart: Boolean get() = nameValid && role != null && deviceCode.isNotEmpty() && !saving
}

@HiltViewModel
class SetupViewModel @Inject constructor(
    private val deviceSettings: DeviceSettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(SetupUiState())
    val state: StateFlow<SetupUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val id = deviceSettings.getOrCreateDeviceId()
            _state.update { it.copy(deviceCode = DeviceSettingsRepository.deviceCodeFor(id)) }
        }
    }

    fun setName(value: String) = _state.update { it.copy(name = value.take(DeviceSettingsRepository.MAX_NAME_LENGTH), error = null) }

    fun setRole(role: Role) = _state.update { it.copy(role = role, error = null) }

    /** Saving the profile flips the root to the role's home screen. */
    fun start() {
        val current = _state.value
        val role = current.role ?: return
        if (!current.canStart) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            runSuspendCatching { deviceSettings.saveProfile(current.name, role) }
                .onFailure { e -> _state.update { it.copy(saving = false, error = e.message) } }
        }
    }
}
