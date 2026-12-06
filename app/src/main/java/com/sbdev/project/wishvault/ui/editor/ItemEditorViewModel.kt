package com.sbdev.project.wishvault.ui.editor

import com.sbdev.project.wishvault.domain.pricecheck.ObservedStatus
import com.sbdev.project.wishvault.domain.pricecheck.PriceReporter
import com.sbdev.project.wishvault.domain.pricecheck.PriceSource
import com.sbdev.project.wishvault.product.price.PagePrice
import com.sbdev.project.wishvault.product.url.ProductUrlNormalizer
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.sbdev.project.wishvault.core.Links
import com.sbdev.project.wishvault.core.Money
import com.sbdev.project.wishvault.data.linkpreview.ProductPageFetcher
import com.sbdev.project.wishvault.data.media.ImageStorage
import com.sbdev.project.wishvault.data.notifications.NotificationPromptController
import com.sbdev.project.wishvault.data.notifications.PromptReason
import com.sbdev.project.wishvault.di.ApplicationScope
import com.sbdev.project.wishvault.domain.model.Category
import com.sbdev.project.wishvault.domain.model.InvalidItemException
import com.sbdev.project.wishvault.domain.model.Priority
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.domain.model.WishlistSummary
import com.sbdev.project.wishvault.domain.repository.CategoryRepository
import com.sbdev.project.wishvault.domain.repository.SettingsRepository
import com.sbdev.project.wishvault.domain.repository.WishItemRepository
import com.sbdev.project.wishvault.domain.repository.WishlistRepository
import com.sbdev.project.wishvault.reminders.ReminderScheduler
import com.sbdev.project.wishvault.ui.navigation.ItemEditorRoute
import com.sbdev.project.wishvault.domain.url.LinkIdentity
import com.sbdev.project.wishvault.domain.url.LinkResolver
import com.sbdev.project.wishvault.domain.url.ResolveResult
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
    /** The item's currency (ISO 4217); null until loaded. */
    val currency: String? = null,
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
    /** A product link found on the clipboard, offered (not applied) for new items. */
    val clipboardLink: String? = null,
    /** Name of an existing item for the same product, if any. */
    val duplicateOf: String? = null,
    /** Set when Save found the product already saved; the screen asks to add anyway. */
    val confirmDuplicate: String? = null,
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

@OptIn(FlowPreview::class)
@HiltViewModel
class ItemEditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val items: WishItemRepository,
    private val categoryRepository: CategoryRepository,
    private val listRepository: WishlistRepository,
    private val settings: SettingsRepository,
    private val imageStorage: ImageStorage,
    private val previewFetcher: ProductPageFetcher,
    private val reminders: ReminderScheduler,
    private val linkResolver: LinkResolver,
    @ApplicationScope private val appScope: CoroutineScope,
    private val notificationPrompt: NotificationPromptController,
    private val priceReporter: PriceReporter,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<ItemEditorRoute>()
    private var original: WishItem? = null
    private var previewJob: Job? = null
    /** The price the last link preview read, and when: shared with others if the user keeps it. */
    private var previewedPrice: Pair<PagePrice, Long>? = null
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

        // Warn when the link points at a product that's already saved.
        _state.map { it.link }
            .distinctUntilChanged()
            .debounce(400)
            .onEach { link -> _state.update { it.copy(duplicateOf = findDuplicate(link)) } }
            .launchIn(viewModelScope)
    }

    private suspend fun findDuplicate(link: String): String? {
        val hash = identityFor(link).productHash ?: return null
        return items.findByProductHash(hash).firstOrNull { it.id != route.itemId }?.name
    }

    /** Short link -> where it redirects (or null for a dead link). Network failures aren't cached. */
    private val resolvedShortLinks = mutableMapOf<String, String?>()

    /**
     * Product identity of [link]. Short links (amzn.in/d/…, dl.flipkart.com/s/…) only reveal the
     * product after a redirect, so they're resolved here for the duplicate check.
     */
    private suspend fun identityFor(link: String): LinkIdentity {
        val trimmed = link.trim()
        if (!ProductUrlNormalizer.isShortLink(trimmed)) return LinkIdentity.of(trimmed)
        val target = if (trimmed in resolvedShortLinks) {
            resolvedShortLinks[trimmed]
        } else {
            when (val result = linkResolver.resolve(Links.normalize(trimmed))) {
                is ResolveResult.Resolved -> result.url.also { resolvedShortLinks[trimmed] = it }
                ResolveResult.Permanent -> null.also { resolvedShortLinks[trimmed] = null }
                ResolveResult.Retryable -> null // offline: skip the check, try again later
            }
        }
        return target?.let { LinkIdentity.cleaned(it) } ?: LinkIdentity.None
    }

    /** Skips the duplicate confirmation for this save (the user chose "Add anyway"). */
    private var duplicateConfirmed = false

    fun onConfirmDuplicate() {
        duplicateConfirmed = true
        _state.update { it.copy(confirmDuplicate = null) }
        onSave()
    }

    fun onCancelDuplicate() = _state.update { it.copy(confirmDuplicate = null) }

    /* Clipboard -------------------------------------------------------------------------------- */

    private var clipboardHandled = false

    /**
     * Whether the screen should read the clipboard now: only once, for a new item whose link is
     * still empty (reading shows Android's "pasted from clipboard" notice, so avoid needless reads).
     */
    fun shouldReadClipboard(): Boolean {
        val s = _state.value
        return !clipboardHandled && !s.isLoading && !s.isEditing && s.link.isBlank() && route.sharedUrl.isNullOrBlank()
    }

    fun onClipboardText(text: String?) {
        if (!shouldReadClipboard()) return
        clipboardHandled = true
        clipboardText = text
        val url = Links.extractUrl(text) ?: return
        _state.update { it.copy(clipboardLink = url) }
    }

    private var clipboardText: String? = null

    /** Fills the link (and the name from the copied text, if empty) and loads the page details. */
    fun onUseClipboardLink() {
        val url = _state.value.clipboardLink ?: return
        val title = Links.extractTitle(clipboardText, subject = null)
        _state.update {
            it.copy(link = url, name = it.name.ifBlank { title.orEmpty() }, clipboardLink = null)
        }
        fetchPreview()
    }

    fun onDismissClipboardLink() = _state.update { it.copy(clipboardLink = null) }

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
                    currency = item.currency ?: settings.settings.first().currencyCode,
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
            val appSettings = settings.settings.first()
            _state.update {
                it.copy(
                    isLoading = false,
                    listId = appSettings.selectedListId,
                    currency = appSettings.currencyCode,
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
    fun onCurrencyChange(code: String) = _state.update {
        it.copy(currency = code, pagePrice = it.pagePrice?.copy(autofilled = false))
    }
    fun onCategoryChange(id: Long) = _state.update { it.copy(categoryId = id) }
    fun onPriorityChange(p: Priority) = _state.update { it.copy(priority = p) }
    fun onNoteChange(v: String) = _state.update { it.copy(note = v) }
    fun onListChange(id: Long) = _state.update { it.copy(listId = id) }
    fun onTargetDateChange(millis: Long?) = _state.update { it.copy(targetDate = millis) }
    fun onTargetPriceChange(v: String) = _state.update { it.copy(targetPrice = v.filterPriceInput(), targetPriceError = false) }

    fun onLinkChange(v: String) = _state.update {
        it.copy(
            link = v,
            previewStatus = if (v.isBlank()) PreviewStatus.IDLE else it.previewStatus,
            clipboardLink = null, // typing a link answers the clipboard suggestion
        )
    }

    /** Loads the product page and fills in name and image where empty. */
    fun fetchPreview() {
        val url = Links.normalize(_state.value.link)
        if (url.isBlank()) return
        _state.update { it.copy(link = url, previewStatus = PreviewStatus.LOADING) }
        previewedPrice = null
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            val preview = try {
                previewFetcher.fetch(url)
            } catch (e: CancellationException) {
                throw e // a newer fetch replaced this one; don't overwrite its state
            } catch (e: Exception) {
                null
            }
            val appCurrency = settings.settings.first().currencyCode
            _state.update { s ->
                if (preview == null) {
                    s.copy(previewStatus = PreviewStatus.FAILED)
                } else {
                    val image = preview.imageUrl.takeIf { it.startsWith("http") }
                    val pagePrice = preview.price
                    previewedPrice = pagePrice?.let { PagePrice(it, preview.currency) to System.currentTimeMillis() }
                    // Fill an empty price with the page's, switching the item to the page's currency
                    // when it's one the app offers; otherwise just show what the page says.
                    val itemCurrency = s.currency ?: appCurrency
                    val pageCurrency = preview.currency?.takeIf { it in Money.supportedCurrencies }
                    val usable = preview.currency == null || pageCurrency != null
                    val autofill = pagePrice != null && usable && s.price.isBlank()
                    s.copy(
                        price = if (autofill) Money.toInput(pagePrice) else s.price,
                        currency = if (autofill && pageCurrency != null) pageCurrency else itemCurrency,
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
            // New items: make sure the product isn't already saved (the warning under the link field
            // is easy to miss, and a short link's check may still be running).
            if (base == null && !duplicateConfirmed && s.link.isNotBlank()) {
                val duplicate = withTimeoutOrNull(DUPLICATE_CHECK_TIMEOUT_MS) { findDuplicate(s.link) }
                if (duplicate != null) {
                    _state.update { it.copy(isSaving = false, duplicateOf = duplicate, confirmDuplicate = duplicate) }
                    return@launch
                }
            }
            val appCurrency = settings.settings.first().currencyCode
            val chosen = s.currency ?: appCurrency
            // An old item without its own currency keeps following the app's unless it's changed.
            val currency = if (base != null && base.currency == null && chosen == appCurrency) null else chosen
            val item = (base ?: WishItem(name = "", price = 0.0, category = category)).copy(
                currency = currency,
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
                // A price the page showed (not one typed in) is shared with others tracking the product.
                val read = previewedPrice
                if (read != null && s.pagePrice?.autofilled == true && item.link.isNotBlank()) {
                    appScope.launch { runCatching { priceReporter.report(id, read.first, read.second, PriceSource.PREVIEW, ObservedStatus.FOUND) } }
                }
                // Clean up photos that were replaced or abandoned.
                (sessionPhotos - setOfNotNull(item.imageUrl)).forEach { imageStorage.deleteIfLocal(it) }
                base?.imageUrl?.takeIf { it != item.imageUrl }?.let { imageStorage.deleteIfLocal(it) }
                sessionPhotos.clear()
                val promptReason = when {
                    item.targetPrice != null -> PromptReason.TARGET_PRICE
                    item.targetDate != null -> PromptReason.TARGET_DATE
                    base == null && items.observeAllItems().first().size == 1 -> PromptReason.FIRST_WISH
                    else -> null
                }
                promptReason?.let { notificationPrompt.consider(it) }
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

    private companion object {
        const val DUPLICATE_CHECK_TIMEOUT_MS = 5_000L
    }

    private fun String.filterPriceInput(): String = filter { it.isDigit() || it == '.' || it == ',' }.take(15)
}
