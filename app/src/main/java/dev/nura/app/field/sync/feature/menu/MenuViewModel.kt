package dev.nura.app.field.sync.feature.menu

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.nura.app.field.sync.core.util.minorToInput
import dev.nura.app.field.sync.core.util.parseMoney
import dev.nura.app.field.sync.core.util.runSuspendCatching
import dev.nura.app.field.sync.data.repository.MenuItemInput
import dev.nura.app.field.sync.data.repository.MenuRepository
import dev.nura.app.field.sync.domain.model.MenuItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MenuUiState(
    val loading: Boolean = true,
    val query: String = "",
    /** Category → dishes, filtered by [query]. */
    val sections: List<Pair<String, List<MenuItem>>> = emptyList(),
    val total: Int = 0,
    val offers: Int = 0,
    val unavailable: Int = 0,
    val message: String? = null,
)

@HiltViewModel
class MenuViewModel @Inject constructor(
    private val menuRepository: MenuRepository,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<MenuUiState> = combine(menuRepository.observeMenu(), query, message) { items, q, msg ->
        val filtered = items.filter { q.isBlank() || it.name.contains(q.trim(), ignoreCase = true) || it.category.contains(q.trim(), ignoreCase = true) }
        MenuUiState(
            loading = false,
            query = q,
            sections = filtered.groupBy { it.category }.toList(),
            total = items.size,
            offers = items.count { it.hasOffer },
            unavailable = items.count { !it.isAvailable },
            message = msg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MenuUiState())

    fun setQuery(value: String) = query.update { value }

    fun setAvailable(item: MenuItem, available: Boolean) {
        viewModelScope.launch {
            runSuspendCatching { menuRepository.setAvailable(item.id, available) }
                .onFailure { e -> message.value = e.message }
        }
    }

    fun dismissMessage() = message.update { null }
}

data class MenuEditUiState(
    val isNew: Boolean = true,
    val loading: Boolean = false,
    val name: String = "",
    val category: String = "",
    val price: String = "",
    val offer: Int = 0,
    val available: Boolean = true,
    val categories: List<String> = emptyList(),
    val saving: Boolean = false,
    val error: String? = null,
    val done: String? = null,
) {
    val priceMinor: Long? get() = parseMoney(price)
    val finalPriceMinor: Long? get() = priceMinor?.let { MenuItem.priceAfterOffer(it, offer) }
    val priceError: String? get() = if (price.isNotBlank() && (priceMinor == null || priceMinor == 0L)) "Enter a valid price" else null
    val canSave: Boolean get() = name.isNotBlank() && category.isNotBlank() && (priceMinor ?: 0) > 0 && !saving
}

@HiltViewModel
class MenuEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val menuRepository: MenuRepository,
) : ViewModel() {

    private val id: String? = savedStateHandle["id"]
    private val _state = MutableStateFlow(MenuEditUiState(isNew = id == null, loading = id != null))
    val state: StateFlow<MenuEditUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            menuRepository.observeMenu().collect { items ->
                _state.update { s -> s.copy(categories = items.map { it.category }.distinct().sorted()) }
            }
        }
        if (id != null) {
            viewModelScope.launch {
                val item = menuRepository.find(id)
                _state.update {
                    if (item == null) {
                        it.copy(loading = false, done = "This dish was removed.")
                    } else {
                        it.copy(
                            loading = false,
                            name = item.name,
                            category = item.category,
                            price = minorToInput(item.priceMinor),
                            offer = item.offerPercent,
                            available = item.isAvailable,
                        )
                    }
                }
            }
        }
    }

    fun setName(v: String) = _state.update { it.copy(name = v.take(60), error = null) }
    fun setCategory(v: String) = _state.update { it.copy(category = v.take(30), error = null) }
    fun setPrice(v: String) = _state.update { it.copy(price = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(10), error = null) }
    fun setOffer(v: Int) = _state.update { it.copy(offer = v.coerceIn(0, MenuItem.MAX_OFFER_PERCENT)) }
    fun setAvailable(v: Boolean) = _state.update { it.copy(available = v) }

    fun save() {
        val s = _state.value
        val price = s.priceMinor ?: return
        if (!s.canSave) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            runSuspendCatching {
                menuRepository.save(id, MenuItemInput(s.name, s.category, price, s.offer, s.available))
            }.onSuccess {
                _state.update { it.copy(saving = false, done = if (s.isNew) "${s.name.trim()} added to the menu" else "${s.name.trim()} updated") }
            }.onFailure { e ->
                _state.update { it.copy(saving = false, error = e.message) }
            }
        }
    }

    fun delete() {
        val existing = id ?: return
        viewModelScope.launch {
            runSuspendCatching { menuRepository.delete(existing) }
                .onSuccess { _state.update { it.copy(done = "${it.name.trim()} removed from the menu") } }
                .onFailure { e -> _state.update { it.copy(error = e.message) } }
        }
    }
}
