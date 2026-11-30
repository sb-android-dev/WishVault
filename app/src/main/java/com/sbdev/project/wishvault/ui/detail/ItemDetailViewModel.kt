package com.sbdev.project.wishvault.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.sbdev.project.wishvault.data.media.ImageStorage
import com.sbdev.project.wishvault.data.notifications.NotificationPromptController
import com.sbdev.project.wishvault.data.notifications.PromptReason
import com.sbdev.project.wishvault.domain.model.PricePoint
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.domain.model.WishlistSummary
import com.sbdev.project.wishvault.domain.repository.WishItemRepository
import com.sbdev.project.wishvault.domain.repository.WishlistRepository
import com.sbdev.project.wishvault.reminders.ReminderScheduler
import com.sbdev.project.wishvault.ui.navigation.ItemDetailRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DetailUiState(
    val isLoading: Boolean = true,
    val item: WishItem? = null,
    val history: List<PricePoint> = emptyList(),
    val lists: List<WishlistSummary> = emptyList(),
) {
    val listName: String? get() = lists.firstOrNull { it.wishlist.id == item?.listId }?.wishlist?.let { "${it.emoji} ${it.name}" }
    val lowestPrice: Double? get() = history.minOfOrNull { it.price }
    val highestPrice: Double? get() = history.maxOfOrNull { it.price }
}

sealed interface DetailEvent {
    data object Deleted : DetailEvent
    data class Moved(val listName: String) : DetailEvent
}

@HiltViewModel
class ItemDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val items: WishItemRepository,
    lists: WishlistRepository,
    private val reminders: ReminderScheduler,
    private val imageStorage: ImageStorage,
    private val notificationPrompt: NotificationPromptController,
) : ViewModel() {

    private val itemId = savedStateHandle.toRoute<ItemDetailRoute>().itemId

    private val events = Channel<DetailEvent>(Channel.BUFFERED)
    val eventFlow: Flow<DetailEvent> = events.receiveAsFlow()

    val state: StateFlow<DetailUiState> = combine(
        items.observeItem(itemId),
        items.observePriceHistory(itemId),
        lists.observeLists(),
    ) { item, history, allLists ->
        DetailUiState(isLoading = false, item = item, history = history, lists = allLists)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailUiState())

    init {
        viewModelScope.launch {
            if (items.getItem(itemId)?.hasUnreadDrop == true) items.markDropSeen(itemId)
        }
    }

    fun onTogglePurchased() {
        val item = state.value.item ?: return
        viewModelScope.launch {
            items.setPurchased(item.id, !item.isPurchased)
            reminders.sync(item.id, item.targetDate, !item.isPurchased)
        }
    }

    fun onDelete() {
        val item = state.value.item ?: return
        viewModelScope.launch {
            items.delete(item.id)
            reminders.cancel(item.id)
            imageStorage.deleteIfLocal(item.imageUrl)
            events.send(DetailEvent.Deleted)
        }
    }

    /** Logs a new price (adds a history entry if it changed). */
    fun onUpdatePrice(price: Double) {
        val item = state.value.item ?: return
        viewModelScope.launch { items.upsert(item.copy(price = price)) }
    }

    /** Sets or (with null) removes the target price. */
    fun onSetTargetPrice(target: Double?) {
        val item = state.value.item ?: return
        if (item.targetPrice == target) return
        viewModelScope.launch {
            items.upsert(item.copy(targetPrice = target))
            if (target != null) notificationPrompt.consider(PromptReason.TARGET_PRICE)
        }
    }

    fun onMoveToList(summary: WishlistSummary) {
        val item = state.value.item ?: return
        viewModelScope.launch {
            items.moveToList(item.id, summary.wishlist.id)
            events.send(DetailEvent.Moved("${summary.wishlist.emoji} ${summary.wishlist.name}"))
        }
    }
}
