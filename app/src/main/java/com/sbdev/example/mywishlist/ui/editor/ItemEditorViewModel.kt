package com.sbdev.example.mywishlist.ui.editor

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.sbdev.example.mywishlist.core.Links
import com.sbdev.example.mywishlist.core.Money
import com.sbdev.example.mywishlist.data.linkpreview.LinkPreviewFetcher
import com.sbdev.example.mywishlist.data.media.ImageStorage
import com.sbdev.example.mywishlist.di.ApplicationScope
import com.sbdev.example.mywishlist.domain.model.Category
import com.sbdev.example.mywishlist.domain.model.InvalidItemException
import com.sbdev.example.mywishlist.domain.model.Priority
import com.sbdev.example.mywishlist.domain.model.WishItem
import com.sbdev.example.mywishlist.domain.model.WishlistSummary
import com.sbdev.example.mywishlist.domain.repository.CategoryRepository
import com.sbdev.example.mywishlist.domain.repository.SettingsRepository
import com.sbdev.example.mywishlist.domain.repository.WishItemRepository
import com.sbdev.example.mywishlist.domain.repository.WishlistRepository
import com.sbdev.example.mywishlist.reminders.ReminderScheduler
import com.sbdev.example.mywishlist.ui.navigation.ItemEditorRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

enum class PreviewStatus { IDLE, LOADING, FAILED, DONE }

/** @property autofilled the price field was filled from the page and not edited since. */
data class PagePriceHint(val formatted: String, val autofilled: Boolean)

data class EditorUiState(
    val isLoading: Boolean = true,
    val isEditing: Boolean = false,
    val name: String = "",
    val price: String = "",
    val categoryId: Long? = null,
    val priority: Priority = Priority.MEDIUM,
    val link: String = "",
    val note: String = "",
    val listId: Long = 1,
    val targetDate: Long? = null,
    val targetPrice: String = "",
    val imageUrl: String? = null,
    /** Image found on the product page, offered if the user hasn't picked a photo. */
    val suggestedImageUrl: String? = null,
    /** Price found on the product page, shown under the price field. */
    val pagePrice: PagePriceHint? = null,
    val previewStatus: PreviewStatus = PreviewStatus.IDLE,
    val categories: List<Category> = emptyList(),
    val lists: List<WishlistSummary> = emptyList(),
    val nameError: Boolean = false,
    val priceError: Boolean = false,
    val targetPriceError: Boolean = false,
    val isSaving: Boolean = false,
) {
    val selectedCategory: Category? get() = categories.firstOrNull { it.id == categoryId }
}

sealed interface EditorEvent {
    data object Saved : EditorEvent
    data class Error(val message: String) : EditorEvent
}

@HiltViewModel
class ItemEditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val items: WishItemRepository,
    private val categoryRepository: CategoryRepository,
    private val listRepository: WishlistRepository,
    private val settings: SettingsRepository,
    private val imageStorage: ImageStorage,
    private val previewFetcher: LinkPreviewFetcher,
    private val reminders: ReminderScheduler,
    @ApplicationScope private val appScope: CoroutineScope,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<ItemEditorRoute>()
    private var original: WishItem? = null
    private var previewJob: Job? = null
    private var pendingCameraFile: File? = null
    /** Photos picked during this session, deleted if not kept. */
    private val sessionPhotos = mutableSetOf<String>()

    private val _state = MutableStateFlow(EditorUiState(isEditing = route.itemId > 0))
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    private val events = Channel<EditorEvent>(Channel.BUFFERED)
    val eventFlow: Flow<EditorEvent> = events.receiveAsFlow()

    init {
        categoryRepository.observeCategories().onEach { categories ->
            _state.update { s ->
                s.copy(
                    categories = categories,
                    categoryId = s.categoryId?.takeIf { id -> categories.any { it.id == id } } ?: categories.firstOrNull()?.id,
                )
            }
        }.launchIn(viewModelScope)
        listRepository.observeLists().onEach { lists -> _state.update { it.copy(lists = lists) } }.launchIn(viewModelScope)

        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        if (route.itemId > 0) {
            val item = items.getItem(route.itemId)
            if (item == null) {
                events.send(EditorEvent.Error("Item not found"))
                return
            }
            original = item
            _state.update {
                it.copy(
                    isLoading = false,
                    name = item.name,
                    price = Money.toInput(item.price),
                    categoryId = item.category.id,
                    priority = item.priority,
                    link = item.link,
                    note = item.note,
                    listId = item.listId,
                    targetDate = item.targetDate,
                    targetPrice = Money.toInput(item.targetPrice),
                    imageUrl = item.imageUrl,
                )
            }
        } else {
            val listId = settings.settings.first().selectedListId
            _state.update {
                it.copy(
                    isLoading = false,
                    listId = listId,
                    name = route.sharedTitle.orEmpty(),
                    link = route.sharedUrl.orEmpty(),
                )
            }
            if (!route.sharedUrl.isNullOrBlank()) fetchPreview()
        }
    }

    fun onNameChange(v: String) = _state.update { it.copy(name = v, nameError = false) }
    fun onPriceChange(v: String) = _state.update {
        it.copy(price = v.filterPriceInput(), priceError = false, pagePrice = it.pagePrice?.copy(autofilled = false))
    }
    fun onCategoryChange(id: Long) = _state.update { it.copy(categoryId = id) }
    fun onPriorityChange(p: Priority) = _state.update { it.copy(priority = p) }
    fun onNoteChange(v: String) = _state.update { it.copy(note = v) }
    fun onListChange(id: Long) = _state.update { it.copy(listId = id) }
    fun onTargetDateChange(millis: Long?) = _state.update { it.copy(targetDate = millis) }
    fun onTargetPriceChange(v: String) = _state.update { it.copy(targetPrice = v.filterPriceInput(), targetPriceError = false) }

    fun onLinkChange(v: String) = _state.update {
        it.copy(link = v, previewStatus = if (v.isBlank()) PreviewStatus.IDLE else it.previewStatus)
    }

    /** Loads the product page and fills in name and image where empty. */
    fun fetchPreview() {
        val url = Links.normalize(_state.value.link)
        if (url.isBlank()) return
        _state.update { it.copy(link = url, previewStatus = PreviewStatus.LOADING) }
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            val preview = runCatching { previewFetcher.fetch(url) }.getOrNull()
            val appCurrency = settings.settings.first().currencyCode
            _state.update { s ->
                if (preview == null) {
                    s.copy(previewStatus = PreviewStatus.FAILED)
                } else {
                    val image = preview.imageUrl.takeIf { it.startsWith("http") }
                    val pagePrice = preview.price
                    // Only fill prices in the app's currency; otherwise just show what the page says.
                    val sameCurrency = preview.currency == null || preview.currency == appCurrency
                    val autofill = pagePrice != null && sameCurrency && s.price.isBlank()
                    s.copy(
                        price = if (autofill) Money.toInput(pagePrice) else s.price,
                        priceError = s.priceError && !autofill,
                        pagePrice = pagePrice?.let {
                            PagePriceHint(Money.format(it, preview.currency ?: appCurrency), autofilled = autofill)
                        },
                        previewStatus = PreviewStatus.DONE,
                        name = s.name.ifBlank { Links.cleanTitle(preview.title, preview.siteName).take(120) },
                        nameError = s.nameError && s.name.isBlank() && preview.title.isBlank(),
                        imageUrl = s.imageUrl ?: image,
                        suggestedImageUrl = image,
                    )
                }
            }
        }
    }

    fun onImagePicked(uri: Uri) {
        viewModelScope.launch {
            val stored = imageStorage.importFromUri(uri)
            if (stored == null) {
                events.send(EditorEvent.Error("Couldn't load that image"))
            } else {
                sessionPhotos += stored
                _state.update { it.copy(imageUrl = stored) }
            }
        }
    }

    fun createCameraTarget(): Uri {
        val (file, uri) = imageStorage.newCameraTarget()
        pendingCameraFile = file
        return uri
    }

    fun onCameraResult(success: Boolean) {
        val file = pendingCameraFile ?: return
        pendingCameraFile = null
        if (success && file.length() > 0) {
            val url = Uri.fromFile(file).toString()
            sessionPhotos += url
            _state.update { it.copy(imageUrl = url) }
        } else {
            file.delete()
        }
    }

    fun onUseSuggestedImage() = _state.update { it.copy(imageUrl = it.suggestedImageUrl) }
    fun onRemoveImage() = _state.update { it.copy(imageUrl = null) }

    /** Some sites block image hotlinking; drop a page image that can't be displayed. */
    fun onImageLoadFailed() = _state.update {
        if (it.imageUrl != null && it.imageUrl == it.suggestedImageUrl) it.copy(imageUrl = null, suggestedImageUrl = null) else it
    }

    fun onSave() {
        val s = _state.value
        if (s.isSaving) return
        val price = Money.parse(s.price)
        val targetPrice = if (s.targetPrice.isBlank()) null else Money.parse(s.targetPrice)
        val category = s.selectedCategory
        val nameError = s.name.isBlank()
        val priceError = price == null
        val targetPriceError = s.targetPrice.isNotBlank() && targetPrice == null
        if (nameError || priceError || targetPriceError || category == null) {
            _state.update { it.copy(nameError = nameError, priceError = priceError, targetPriceError = targetPriceError) }
            return
        }

        _state.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            val base = original
            val newItemCurrency = if (base == null) settings.settings.first().currencyCode else null
            val item = (base ?: WishItem(name = "", price = 0.0, category = category, currency = newItemCurrency)).copy(
                name = s.name.trim(),
                price = price,
                category = category,
                priority = s.priority,
                link = s.link.trim().let { if (it.isBlank()) "" else Links.normalize(it) },
                note = s.note.trim(),
                listId = s.listId,
                targetDate = s.targetDate,
                targetPrice = targetPrice,
                imageUrl = s.imageUrl,
            )
            try {
                val id = items.upsert(item)
                reminders.sync(id, item.targetDate, item.isPurchased)
                // Clean up photos that were replaced or abandoned.
                (sessionPhotos - setOfNotNull(item.imageUrl)).forEach { imageStorage.deleteIfLocal(it) }
                base?.imageUrl?.takeIf { it != item.imageUrl }?.let { imageStorage.deleteIfLocal(it) }
                sessionPhotos.clear()
                events.send(EditorEvent.Saved)
            } catch (e: InvalidItemException) {
                _state.update { it.copy(isSaving = false) }
                events.send(EditorEvent.Error(e.message ?: "Invalid item"))
            }
        }
    }

    override fun onCleared() {
        // Photos taken but never saved.
        val leftovers = sessionPhotos.toList()
        if (leftovers.isNotEmpty()) {
            appScope.launch { leftovers.forEach { imageStorage.deleteIfLocal(it) } }
        }
    }

    private fun String.filterPriceInput(): String = filter { it.isDigit() || it == '.' || it == ',' }.take(15)
}
