package dev.nura.app.field.sync.feature.report

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.nura.app.field.sync.core.security.PairingManager
import dev.nura.app.field.sync.data.repository.OrderRepository
import dev.nura.app.field.sync.domain.model.DaySummary
import dev.nura.app.field.sync.domain.model.Role
import dev.nura.app.field.sync.domain.model.TrustStatus
import dev.nura.app.field.sync.domain.model.TrustedDevice
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject

data class ReportUiState(
    val loading: Boolean = true,
    val day: Long = 0,
    val today: Long = 0,
    /** Days that have orders, newest first; always includes today. */
    val days: List<Long> = emptyList(),
    val summary: DaySummary = DaySummary.of(emptyList()),
    /** Waiter and kitchen phones this Admin phone has collected from. */
    val sources: List<TrustedDevice> = emptyList(),
) {
    val canGoBack: Boolean get() = days.any { it < day }
    val canGoForward: Boolean get() = days.any { it > day }
}

/** Admin: end-of-day report for any day, built from the orders collected from other phones. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ReportViewModel @Inject constructor(
    private val orders: OrderRepository,
    pairingManager: PairingManager,
) : ViewModel() {

    private val today = orders.today()
    private val selected = MutableStateFlow(today)

    val state: StateFlow<ReportUiState> = combine(
        selected,
        selected.flatMapLatest { orders.observeSentOn(it) },
        orders.observeBusinessDays().map { (it + today).distinct().sortedDescending() },
        pairingManager.observeDevices().map { list -> list.filter { it.status == TrustStatus.TRUSTED && it.role != Role.ADMIN } },
    ) { day, dayOrders, days, devices ->
        ReportUiState(
            loading = false,
            day = day,
            today = today,
            days = days,
            summary = DaySummary.of(dayOrders),
            sources = devices,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReportUiState(day = today, today = today))

    fun previousDay() {
        val s = state.value
        s.days.filter { it < s.day }.maxOrNull()?.let { day -> selected.update { day } }
    }

    fun nextDay() {
        val s = state.value
        s.days.filter { it > s.day }.minOrNull()?.let { day -> selected.update { day } }
    }
}

data class DayEndUiState(
    val loading: Boolean = true,
    val today: Long = 0,
    val summary: DaySummary = DaySummary.of(emptyList()),
    /** Today's orders the Admin phone has not received in their latest state. */
    val notWithAdmin: Int = 0,
    val adminLastSync: Long? = null,
)

/** Waiter / kitchen: today's figures and whether everything has been handed to the Admin. */
@HiltViewModel
class DayEndViewModel @Inject constructor(
    orders: OrderRepository,
    pairingManager: PairingManager,
) : ViewModel() {

    private val today = orders.today()

    val state: StateFlow<DayEndUiState> = combine(
        orders.observeSentOn(today),
        orders.observeNotWithAdmin(),
        pairingManager.observeDevices().map { list -> list.filter { it.status == TrustStatus.TRUSTED && it.role == Role.ADMIN } },
    ) { todays, pending, admins ->
        DayEndUiState(
            loading = false,
            today = today,
            summary = DaySummary.of(todays),
            notWithAdmin = todays.count { it.id in pending },
            adminLastSync = admins.mapNotNull { it.lastSyncAt }.maxOrNull(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DayEndUiState(today = today))
}
