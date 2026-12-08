package com.sbdev.project.wishvault.ui.editor

import android.content.ClipDescription
import android.content.ClipboardManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.flow.first
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.sbdev.project.wishvault.R
import com.sbdev.project.wishvault.core.Dates
import com.sbdev.project.wishvault.core.Money
import com.sbdev.project.wishvault.domain.model.Priority
import com.sbdev.project.wishvault.ui.components.CategoryIcon
import com.sbdev.project.wishvault.ui.components.DatePickerModal
import com.sbdev.project.wishvault.ui.components.LocalCurrency
import com.sbdev.project.wishvault.ui.components.SelectField
import com.sbdev.project.wishvault.ui.components.priorityLabel

@Composable
fun ItemEditorRoot(
    onDone: () -> Unit,
    viewModel: ItemEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                EditorEvent.Saved -> onDone()
                is EditorEvent.Error -> snackbar.showSnackbar(event.message)
            }
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(viewModel::onImagePicked)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        viewModel.onCameraResult(success)
    }
    val context = LocalContext.current
    val windowInfo = LocalWindowInfo.current
    LaunchedEffect(state.isLoading) {
        if (state.isLoading) return@LaunchedEffect
        snapshotFlow { windowInfo.isWindowFocused }.first { it }
        if (!viewModel.shouldReadClipboard()) return@LaunchedEffect
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        // Checking the description doesn't trigger Android 12+'s "pasted" notice; reading does.
        val hasText = clipboard?.primaryClipDescription?.let {
            it.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) || it.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST) ||
                it.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
        } == true
        val text = if (hasText) runCatching {
            clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        }.getOrNull() else null
        viewModel.onClipboardText(text)
    }

    ItemEditorScreen(
        state = state,
        snackbarHostState = snackbar,
        onClose = onDone,
        onSave = viewModel::onSave,
        onNameChange = viewModel::onNameChange,
        onPriceChange = viewModel::onPriceChange,
        onCurrencyChange = viewModel::onCurrencyChange,
        onCategoryChange = viewModel::onCategoryChange,
        onPriorityChange = viewModel::onPriorityChange,
        onLinkChange = viewModel::onLinkChange,
        onFetchPreview = viewModel::fetchPreview,
        onNoteChange = viewModel::onNoteChange,
        onListChange = viewModel::onListChange,
        // Notification permission is asked for after saving (see NotificationPromptController).
        onTargetDateChange = viewModel::onTargetDateChange,
        onTargetPriceChange = viewModel::onTargetPriceChange,
        onPickPhoto = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onTakePhoto = { camera.launch(viewModel.createCameraTarget()) },
        onUseSuggestedImage = viewModel::onUseSuggestedImage,
        onRemoveImage = viewModel::onRemoveImage,
        onImageLoadFailed = viewModel::onImageLoadFailed,
        onUseClipboardLink = viewModel::onUseClipboardLink,
        onDismissClipboardLink = viewModel::onDismissClipboardLink,
    )

    state.confirmDuplicate?.let { name ->
        AlertDialog(
            onDismissRequest = viewModel::onCancelDuplicate,
            title = { Text(stringResource(R.string.duplicate_dialog_title)) },
            text = { Text(stringResource(R.string.duplicate_dialog_message, name)) },
            confirmButton = { TextButton(onClick = viewModel::onConfirmDuplicate) { Text(stringResource(R.string.duplicate_dialog_add)) } },
            dismissButton = { TextButton(onClick = viewModel::onCancelDuplicate) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemEditorScreen(
    state: EditorUiState,
    snackbarHostState: SnackbarHostState,
    onClose: () -> Unit,
    onSave: () -> Unit,
    onNameChange: (String) -> Unit,
    onPriceChange: (String) -> Unit,
    onCurrencyChange: (String) -> Unit,
    onCategoryChange: (Long) -> Unit,
    onPriorityChange: (Priority) -> Unit,
    onLinkChange: (String) -> Unit,
    onFetchPreview: () -> Unit,
    onNoteChange: (String) -> Unit,
    onListChange: (Long) -> Unit,
    onTargetDateChange: (Long?) -> Unit,
    onTargetPriceChange: (String) -> Unit,
    onPickPhoto: () -> Unit,
    onTakePhoto: () -> Unit,
    onUseSuggestedImage: () -> Unit,
    onRemoveImage: () -> Unit,
    onImageLoadFailed: () -> Unit,
    onUseClipboardLink: () -> Unit,
    onDismissClipboardLink: () -> Unit,
) {
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    val currencyCode = state.currency ?: LocalCurrency.current
    val currencySymbol = Money.symbol(currencyCode)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (state.isEditing) R.string.title_edit_item else R.string.title_add_item)) },
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.action_cancel)) }
                },
                actions = {
                    Button(
                        onClick = onSave,
                        enabled = !state.isSaving && !state.isLoading,
                        modifier = Modifier.padding(end = 8.dp),
                    ) { Text(stringResource(R.string.action_save)) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PhotoSection(state, onPickPhoto, onTakePhoto, onUseSuggestedImage, onRemoveImage, onImageLoadFailed)

            AnimatedVisibility(visible = state.clipboardLink != null) {
                state.clipboardLink?.let { ClipboardSuggestion(it, onUseClipboardLink, onDismissClipboardLink) }
            }

            OutlinedTextField(
                value = state.link,
                onValueChange = onLinkChange,
                label = { Text(stringResource(R.string.field_link)) },
                leadingIcon = { Icon(Icons.Outlined.Language, null) },
                trailingIcon = {
                    when {
                        state.previewStatus == PreviewStatus.LOADING ->
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        state.link.isNotBlank() -> IconButton(onClick = onFetchPreview) {
                            Icon(Icons.Outlined.AutoAwesome, stringResource(R.string.action_fetch_details))
                        }
                    }
                },
                supportingText = {
                    when {
                        state.previewStatus == PreviewStatus.LOADING -> Text(stringResource(R.string.link_fetching))
                        state.previewStatus == PreviewStatus.FAILED -> Text(stringResource(R.string.link_fetch_failed))
                        state.duplicateOf != null -> Text(
                            stringResource(R.string.link_duplicate, state.duplicateOf),
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                        else -> Text(stringResource(R.string.link_hint))
                    }
                },
                isError = state.previewStatus == PreviewStatus.FAILED,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onFetchPreview() }),
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.previewStatus == PreviewStatus.LOADING) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 4.dp))
            }

            OutlinedTextField(
                value = state.name,
                onValueChange = onNameChange,
                label = { Text(stringResource(R.string.field_name)) },
                isError = state.nameError,
                supportingText = if (state.nameError) ({ Text(stringResource(R.string.error_name)) }) else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = state.price,
                onValueChange = onPriceChange,
                label = { Text(stringResource(R.string.field_price)) },
                prefix = { Text(currencySymbol) },
                trailingIcon = { CurrencyPicker(currencyCode, onCurrencyChange) },
                isError = state.priceError,
                supportingText = when {
                    state.priceError -> ({ Text(stringResource(R.string.error_price)) })
                    state.pagePrice?.autofilled == true -> ({ Text(stringResource(R.string.price_from_page)) })
                    state.pagePrice != null -> ({ Text(stringResource(R.string.page_shows_price, state.pagePrice.formatted)) })
                    else -> null
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )

            val category = state.selectedCategory
            SelectField(
                label = stringResource(R.string.field_category),
                selectedText = category?.name.orEmpty(),
                options = state.categories,
                optionText = { it.name },
                onSelect = { onCategoryChange(it.id) },
                leadingIcon = category?.let { { CategoryIcon(it, size = 28.dp) } },
                optionLeading = { CategoryIcon(it, size = 28.dp) },
                modifier = Modifier.fillMaxWidth(),
            )

            Text(stringResource(R.string.field_priority), style = MaterialTheme.typography.labelLarge)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Priority.entries.forEachIndexed { index, p ->
                    SegmentedButton(
                        selected = state.priority == p,
                        onClick = { onPriorityChange(p) },
                        shape = SegmentedButtonDefaults.itemShape(index, Priority.entries.size),
                    ) { Text(priorityLabel(p)) }
                }
            }

            if (state.lists.size > 1) {
                val list = state.lists.firstOrNull { it.wishlist.id == state.listId }?.wishlist
                SelectField(
                    label = stringResource(R.string.field_list),
                    selectedText = list?.let { "${it.emoji}  ${it.name}" }.orEmpty(),
                    options = state.lists,
                    optionText = { "${it.wishlist.emoji}  ${it.wishlist.name}" },
                    onSelect = { onListChange(it.wishlist.id) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Text(
                stringResource(R.string.section_tracking),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 8.dp),
            )
            OutlinedTextField(
                value = state.targetPrice,
                onValueChange = onTargetPriceChange,
                label = { Text(stringResource(R.string.field_target_price)) },
                prefix = { Text(currencySymbol) },
                isError = state.targetPriceError,
                supportingText = { Text(stringResource(if (state.targetPriceError) R.string.error_price else R.string.target_price_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )

            Box(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = state.targetDate?.let { Dates.formatDate(it) }.orEmpty(),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.field_target_date)) },
                    leadingIcon = { Icon(Icons.Outlined.Event, null) },
                    supportingText = { Text(stringResource(R.string.target_date_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Box(Modifier.matchParentSize().padding(end = 48.dp).clickable { showDatePicker = true })
                if (state.targetDate != null) {
                    IconButton(
                        onClick = { onTargetDateChange(null) },
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp),
                    ) { Icon(Icons.Filled.Close, stringResource(R.string.action_clear)) }
                }
            }

            OutlinedTextField(
                value = state.note,
                onValueChange = onNoteChange,
                label = { Text(stringResource(R.string.field_note)) },
                minLines = 3,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
            )
        }
    }

    if (showDatePicker) {
        DatePickerModal(
            initial = state.targetDate,
            onConfirm = onTargetDateChange,
            onDismiss = { showDatePicker = false },
        )
    }
}

@Composable
private fun PhotoSection(
    state: EditorUiState,
    onPickPhoto: () -> Unit,
    onTakePhoto: () -> Unit,
    onUseSuggestedImage: () -> Unit,
    onRemoveImage: () -> Unit,
    onImageLoadFailed: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(onClick = onPickPhoto),
            contentAlignment = Alignment.Center,
        ) {
            if (state.imageUrl != null) {
                var imageFailed by remember(state.imageUrl) { mutableStateOf(false) }
                if (imageFailed) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Outlined.BrokenImage, null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(R.string.photo_load_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                AsyncImage(
                    model = state.imageUrl,
                    contentDescription = stringResource(R.string.item_photo),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                    onError = {
                        imageFailed = true
                        onImageLoadFailed()
                    },
                )
                IconButton(
                    onClick = onRemoveImage,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f), CircleShape),
                ) { Icon(Icons.Filled.Close, stringResource(R.string.action_remove_photo)) }
            } else if (state.previewStatus == PreviewStatus.LOADING) {
                CircularProgressIndicator(Modifier.size(32.dp))
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Outlined.AddPhotoAlternate, null,
                        modifier = Modifier.size(40.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(R.string.add_photo),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(
                onClick = onPickPhoto,
                label = { Text(stringResource(R.string.action_gallery)) },
                leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(18.dp)) },
            )
            AssistChip(
                onClick = onTakePhoto,
                label = { Text(stringResource(R.string.action_camera)) },
                leadingIcon = { Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(18.dp)) },
            )
            if (state.suggestedImageUrl != null && state.imageUrl != state.suggestedImageUrl) {
                AssistChip(
                    onClick = onUseSuggestedImage,
                    label = { Text(stringResource(R.string.action_page_image)) },
                    leadingIcon = { Icon(Icons.Outlined.Image, null, Modifier.size(18.dp)) },
                )
            }
        }
    }
}

/** Offers a link found on the clipboard; nothing is filled in until the user taps "Use". */
@Composable
private fun ClipboardSuggestion(url: String, onUse: () -> Unit, onDismiss: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.ContentPaste, null, Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.clipboard_link_title), style = MaterialTheme.typography.labelLarge)
                Text(
                    url.removePrefix("https://").removePrefix("http://").removePrefix("www."),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // The default text-button color (primary) is low-contrast on this green card.
            TextButton(
                onClick = onUse,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSecondaryContainer),
            ) { Text(stringResource(R.string.clipboard_link_use), fontWeight = FontWeight.Bold) }
            IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.clipboard_link_dismiss)) }
        }
    }
}

/** The item's currency, changed from a menu of the ones the app offers. */
@Composable
private fun CurrencyPicker(selected: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.field_currency)
    TextButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = "$label: $selected" }) {
        Text(selected)
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        Money.supportedCurrencies.forEach { code ->
            DropdownMenuItem(
                text = { Text("$code  ${Money.symbol(code)}") },
                onClick = { open = false; onSelect(code) },
            )
        }
    }
}
