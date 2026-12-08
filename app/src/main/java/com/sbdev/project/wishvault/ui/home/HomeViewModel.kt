package com.sbdev.project.wishvault.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sbdev.project.wishvault.core.Money
import com.sbdev.project.wishvault.domain.StoreInfo
import com.sbdev.project.wishvault.domain.applyQuery
import com.sbdev.project.wishvault.domain.model.AppSettings
import com.sbdev.project.wishvault.domain.model.Category
import com.sbdev.project.wishvault.domain.model.DeletedItem
import com.sbdev.project.wishvault.domain.model.ItemQuery
import com.sbdev.project.wishvault.domain.model.SortOrder
import com.sbdev.project.wishvault.domain.model.StatusFilter
import com.sbdev.project.wishvault.domain.model.Totals
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.domain.model.Wishlist
import com.sbdev.project.wishvault.domain.pricecheck.LastPriceCheck
import com.sbdev.project.wishvault.domain.pricecheck.ManualCheckResult
import com.sbdev.project.wishvault.domain.pricecheck.ManualPriceCheck
import com.sbdev.project.wishvault.domain.model.WishlistSummary
import com.sbdev.project.wishvault.domain.repository.CategoryRepository
import com.sbdev.project.wishvault.domain.repository.SettingsRepository
import com.sbdev.project.wishvault.domain.repository.WishItemRepository
import com.sbdev.project.wishvault.domain.repository.WishlistRepository
import com.sbdev.project.wishvault.reminders.ReminderScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val isLoading: Boolean = true,
    val list: Wishlist? = null,
    val lists: List<WishlistSummary> = emptyList(),
    val categories: List<Category> = emptyList(),
    val query: ItemQuery = ItemQuery(),
    val items: List<WishItem> = emptyList(),
    /** True when the list has items at all (vs. filters hiding everything). */
    val listHasItems: Boolean = false,
    val pendingTotal: Totals = Totals.Zero,
    val pendingCount: Int = 0,
    val purchasedTotal: Totals = Totals.Zero,
    val purchasedCount: Int = 0,
    val shownTotal: Totals = Totals.Zero,
    /** Unread, undismissed price drops in this list, biggest drop first. */
    val priceDrops: List<WishItem> = emptyList(),
    /** Stores that items in this list link to, most items first (for the store filter). */
    val stores: List<StoreInfo> = emptyList(),
    val gridLayout: Boolean = false,
)

sealed interface HomeEvent {
    data class ItemDeleted(val deleted: DeletedItem) : HomeEvent
    data class PurchaseToggled(val itemId: Long, val name: String, val purchased: Boolean) : HomeEvent
    data class ShareText(val text: String) : HomeEvent
    data class DropAlertDismissed(val itemId: Long, val name: String) : HomeEvent
    data class PriceCheck(val result: ManualCheckResult) : HomeEvent
}

private data class LocalFilters(
    val search: String = "",
    val categoryIds: Set<Long> = emptySet(),
    val storeKeys: Set<String> = emptySet(),
    val status: StatusFilter = StatusFilter.ACTIVE,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val itemRepository: WishItemRepository,
    private val listRepository: WishlistRepository,
    categoryRepository: CategoryRepository,
    private val settingsRepository: SettingsRepository,
    private val reminders: ReminderScheduler,
    private val manualPriceCheck: ManualPriceCheck,
) : ViewModel() {

    /** When "Check prices" can be used again; null: now. */
    val nextPriceCheckAt: StateFlow<Long?> =
        manualPriceCheck.nextAllowedAt.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The account's last price check, from any of its phones; null: none yet. */
    val lastPriceCheck: StateFlow<LastPriceCheck?> =
        manualPriceCheck.lastCheck.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The menu opened: get the account's latest from the server (another phone may have checked). */
    fun onMenuOpened() {
        viewModelScope.launch { manualPriceCheck.refresh() }
    }

    fun onCheckPrices() {
        viewModelScope.launch { events.send(HomeEvent.PriceCheck(manualPriceCheck.request())) }
    }

    private val filters = MutableStateFlow(LocalFilters())
    private val events = Channel<HomeEvent>(Channel.BUFFERED)
    val eventFlow: Flow<HomeEvent> = events.receiveAsFlow()

    private val settings: Flow<AppSettings> = settingsRepository.settings

    private val lists = listRepository.observeLists()

    /** Selected list, falling back to the default list if the selection was deleted. */
    private val currentListId: Flow<Long> = combine(settings, lists) { s, all ->
        if (all.isEmpty() || all.any { it.wishlist.id == s.selectedListId }) s.selectedListId else Wishlist.DEFAULT_ID
    }.distinctUntilChanged()

    private val listItems: Flow<List<WishItem>> = currentListId.flatMapLatest { itemRepository.observeItems(it) }

    val state: StateFlow<HomeUiState> = combine(
        combine(currentListId, lists) { id, all -> id to all },
        categoryRepository.observeCategories(),
        listItems,
        filters,
        settings.map { it.sortOrder to it.gridLayout }.distinctUntilChanged(),
    ) { (listId, allLists), categories, items, f, (sort, grid) ->
        val stores = items.mapNotNull { StoreInfo.of(it) }
            .groupingBy { it }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<StoreInfo, Int>> { it.value }.thenBy { it.key.name })
            .map { it.key }
        // Drop selected stores that no longer exist in this list.
        val storeKeys = f.storeKeys.filterTo(mutableSetOf()) { key -> stores.any { it.key == key } }
        val query = ItemQuery(f.search, f.categoryIds, f.status, sort, storeKeys)
        val shown = items.applyQuery(query)
        val pending = items.filterNot { it.isPurchased }
        val purchased = items.filter { it.isPurchased }
        HomeUiState(
            isLoading = false,
            list = allLists.firstOrNull { it.wishlist.id == listId }?.wishlist,
            lists = allLists,
            categories = categories,
            query = query,
            items = shown,
            listHasItems = items.isNotEmpty(),
            pendingTotal = Totals.of(pending),
            pendingCount = pending.size,
            purchasedTotal = Totals.of(purchased),
            purchasedCount = purchased.size,
            shownTotal = Totals.of(shown),
            priceDrops = items.filter { it.hasActiveDropAlert }
                .sortedWith(compareByDescending<WishItem> { it.priceDropPercent }.thenByDescending { it.priceDrop }),
            stores = stores,
            gridLayout = grid,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun onSearchChange(text: String) = filters.update { it.copy(search = text) }

    fun onToggleCategory(id: Long) = filters.update {
        it.copy(categoryIds = if (id in it.categoryIds) it.categoryIds - id else it.categoryIds + id)
    }

    fun onToggleStore(key: String) = filters.update {
        it.copy(storeKeys = if (key in it.storeKeys) it.storeKeys - key else it.storeKeys + key)
    }

    fun onClearFilters() = filters.update { it.copy(search = "", categoryIds = emptySet(), storeKeys = emptySet()) }

    fun onToggleLayout() {
        viewModelScope.launch { settingsRepository.setGridLayout(!state.value.gridLayout) }
    }

    fun onStatusChange(status: StatusFilter) = filters.update { it.copy(status = status) }

    fun onSortChange(sort: SortOrder) {
        viewModelScope.launch { settingsRepository.setSortOrder(sort) }
    }

    fun onSelectList(id: Long) {
        filters.update { it.copy(categoryIds = emptySet(), storeKeys = emptySet(), search = "") }
        viewModelScope.launch { settingsRepository.setSelectedList(id) }
    }

    fun onDelete(item: WishItem) {
        viewModelScope.launch {
            val deleted = itemRepository.delete(item.id) ?: return@launch
            reminders.cancel(item.id)
            events.send(HomeEvent.ItemDeleted(deleted))
        }
    }

    fun onUndoDelete(deleted: DeletedItem) {
        viewModelScope.launch {
            itemRepository.restore(deleted)
            reminders.sync(deleted.item)
        }
    }

    fun onTogglePurchased(item: WishItem) = setPurchased(item, !item.isPurchased, notify = true)

    fun onUndoPurchase(itemId: Long, purchased: Boolean) {
        viewModelScope.launch {
            val item = itemRepository.getItem(itemId) ?: return@launch
            setPurchased(item, !purchased, notify = false)
        }
    }

    private fun setPurchased(item: WishItem, purchased: Boolean, notify: Boolean) {
        viewModelScope.launch {
            itemRepository.setPurchased(item.id, purchased)
            reminders.sync(item.id, item.targetDate, purchased)
            if (notify) events.send(HomeEvent.PurchaseToggled(item.id, item.name, purchased))
        }
    }

    /** Hides the alert (with undo); the drop stays visible on the item itself. */
    fun onDismissDropAlert(item: WishItem) {
        viewModelScope.launch {
            itemRepository.dismissDropAlert(item.id)
            events.send(HomeEvent.DropAlertDismissed(item.id, item.name))
        }
    }

    fun onUndoDismissDropAlert(itemId: Long) {
        viewModelScope.launch { itemRepository.restoreDropAlert(itemId) }
    }

    /** The user opened the deal, so the drop has been seen and the alert goes away. */
    fun onViewDeal(item: WishItem) {
        viewModelScope.launch { itemRepository.markDropSeen(item.id) }
    }

    fun onShareList() {
        viewModelScope.launch {
            val s = state.value
            val currency = settings.first().currencyCode
            val items = itemRepository.observeItems(s.list?.id ?: return@launch).first()
            events.send(HomeEvent.ShareText(buildShareText(s.list, items, currency)))
        }
    }

    companion object {
        fun buildShareText(list: Wishlist, items: List<WishItem>, currency: String): String = buildString {
            val pending = items.filterNot { it.isPurchased }.sortedByDescending { it.priority.value }
            appendLine("${list.emoji} ${list.name}")
            appendLine()
            if (pending.isEmpty()) appendLine("(nothing here yet)")
            pending.forEach { item ->
                appendLine("• ${item.name} — ${Money.format(item.price, item.currency ?: currency)}")
                if (item.link.isNotBlank()) appendLine("  ${item.link}")
            }
            if (pending.isNotEmpty()) {
                appendLine()
                append("Total: ${Money.formatAll(Totals.of(pending).inCurrencies(currency))}")
            }
        }.trimEnd()
    }
}
