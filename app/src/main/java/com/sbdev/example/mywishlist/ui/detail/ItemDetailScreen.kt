package com.sbdev.example.mywishlist.ui.detail

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.sbdev.example.mywishlist.R
import com.sbdev.example.mywishlist.core.Dates
import com.sbdev.example.mywishlist.core.Links
import com.sbdev.example.mywishlist.core.Money
import com.sbdev.example.mywishlist.domain.model.PricePoint
import com.sbdev.example.mywishlist.domain.model.WishItem
import com.sbdev.example.mywishlist.ui.components.CategoryIcon
import com.sbdev.example.mywishlist.ui.components.LocalCurrency
import com.sbdev.example.mywishlist.ui.components.money
import com.sbdev.example.mywishlist.ui.components.priorityColor
import com.sbdev.example.mywishlist.ui.components.priorityLabel
import com.sbdev.example.mywishlist.ui.home.dueLabel
import kotlin.math.abs

@Composable
fun ItemDetailRoot(
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    viewModel: ItemDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val movedMsg = stringResource(R.string.msg_moved_to)

    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                DetailEvent.Deleted -> onBack()
                is DetailEvent.Moved -> snackbar.showSnackbar(movedMsg.format(event.listName))
            }
        }
    }
    // Item deleted elsewhere (e.g. list removed).
    LaunchedEffect(state.isLoading, state.item) {
        if (!state.isLoading && state.item == null) onBack()
    }

    ItemDetailScreen(
        state = state,
        snackbarHostState = snackbar,
        onBack = onBack,
        onEdit = { state.item?.let { onEdit(it.id) } },
        onTogglePurchased = viewModel::onTogglePurchased,
        onDelete = viewModel::onDelete,
        onMoveToList = viewModel::onMoveToList,
        onUpdatePrice = viewModel::onUpdatePrice,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemDetailScreen(
    state: DetailUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onTogglePurchased: () -> Unit,
    onDelete: () -> Unit,
    onMoveToList: (com.sbdev.example.mywishlist.domain.model.WishlistSummary) -> Unit,
    onUpdatePrice: (Double) -> Unit,
) {
    val item = state.item
    val context = LocalContext.current
    val currency = LocalCurrency.current
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var showMove by rememberSaveable { mutableStateOf(false) }
    var showPriceDialog by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val shareTitle = stringResource(R.string.action_share)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) }
                },
                actions = {
                    if (item != null) {
                        IconButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, stringResource(R.string.action_edit)) }
                        IconButton(onClick = {
                            val text = buildString {
                                append(item.name).append(" — ").append(Money.format(item.price, currency))
                                if (item.link.isNotBlank()) append("\n").append(item.link)
                            }
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                            context.startActivity(Intent.createChooser(send, shareTitle))
                        }) { Icon(Icons.Outlined.Share, shareTitle) }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options)) }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                if (state.lists.size > 1) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_move_to_list)) },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, null) },
                                        onClick = { menu = false; showMove = true },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_delete)) },
                                    leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                                    onClick = { menu = false; confirmDelete = true },
                                )
                            }
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (item != null) {
                Surface(tonalElevation = 3.dp) {
                    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                        if (item.isPurchased) {
                            FilledTonalButton(onClick = onTogglePurchased, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.AutoMirrored.Outlined.Undo, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.action_move_back_to_wishlist))
                            }
                        } else {
                            Button(onClick = onTogglePurchased, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.action_mark_purchased))
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        if (item == null) return@Scaffold
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!item.imageUrl.isNullOrBlank()) {
                AsyncImage(
                    model = item.imageUrl,
                    contentDescription = stringResource(R.string.item_photo),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(240.dp).clip(MaterialTheme.shapes.large),
                )
            }
            Header(item, state.listName)
            TrackingCard(item, onUpdatePrice = { showPriceDialog = true })
            if (item.link.isNotBlank()) LinkCard(item.link)
            if (item.note.isNotBlank()) {
                Section(stringResource(R.string.field_note)) {
                    Text(item.note, style = MaterialTheme.typography.bodyLarge)
                }
            }
            PriceHistorySection(state.history, item.targetPrice)
            Text(
                stringResource(R.string.added_on, Dates.formatDate(item.createdAt)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }
    }

    if (confirmDelete && item != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_item_title)) },
            text = { Text(stringResource(R.string.delete_item_message, item.name)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    if (showMove && item != null) {
        AlertDialog(
            onDismissRequest = { showMove = false },
            title = { Text(stringResource(R.string.action_move_to_list)) },
            text = {
                Column {
                    state.lists.filter { it.wishlist.id != item.listId }.forEach { summary ->
                        TextButton(onClick = { showMove = false; onMoveToList(summary) }, modifier = Modifier.fillMaxWidth()) {
                            Text("${summary.wishlist.emoji}  ${summary.wishlist.name}", modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showMove = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    if (showPriceDialog && item != null) {
        UpdatePriceDialog(
            current = item.price,
            onConfirm = { showPriceDialog = false; onUpdatePrice(it) },
            onDismiss = { showPriceDialog = false },
        )
    }
}

@Composable
private fun Header(item: WishItem, listName: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(item.name, style = MaterialTheme.typography.headlineSmall)
        Text(
            money(item.price),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AssistChip(
                onClick = {},
                label = { Text(item.category.name) },
                leadingIcon = { CategoryIcon(item.category, size = 20.dp) },
            )
            AssistChip(
                onClick = {},
                label = { Text(priorityLabel(item.priority)) },
                leadingIcon = { Icon(Icons.Outlined.Flag, null, Modifier.size(18.dp), tint = priorityColor(item.priority)) },
            )
            if (listName != null) AssistChip(onClick = {}, label = { Text(listName) })
        }
        if (item.isPurchased && item.purchasedAt != null) {
            Text(
                stringResource(R.string.purchased_on, Dates.formatDate(item.purchasedAt)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun TrackingCard(item: WishItem, onUpdatePrice: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val target = item.targetPrice
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Sell, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    if (target == null) {
                        Text(stringResource(R.string.no_target_price), style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text(stringResource(R.string.target_price_value, money(target)), style = MaterialTheme.typography.bodyLarge)
                        val diff = item.price - target
                        Text(
                            if (diff <= 0) stringResource(R.string.target_reached, money(abs(diff)))
                            else stringResource(R.string.target_to_go, money(diff)),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (diff <= 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (!item.isPurchased) {
                    TextButton(onClick = onUpdatePrice) { Text(stringResource(R.string.action_update_price)) }
                }
            }
            val date = item.targetDate
            if (date != null) {
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Event, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(Dates.formatDate(date), style = MaterialTheme.typography.bodyLarge)
                        if (!item.isPurchased) {
                            Text(
                                dueLabel(date),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LinkCard(link: String) {
    val uriHandler = LocalUriHandler.current
    Card(
        onClick = { runCatching { uriHandler.openUri(link) } },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Links.host(link), style = MaterialTheme.typography.titleSmall)
                Text(
                    link,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.action_open_link))
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        content()
    }
}

@Composable
private fun PriceHistorySection(history: List<PricePoint>, targetPrice: Double?) {
    if (history.isEmpty()) return
    Section(stringResource(R.string.section_price_history)) {
        if (history.size > 1) {
            val description = stringResource(
                R.string.chart_description, history.size, money(history.minOf { it.price }), money(history.maxOf { it.price }),
            )
            PriceHistoryChart(history, targetPrice, description, Modifier.padding(vertical = 8.dp))
        }
        history.asReversed().forEachIndexed { index, point ->
            // Previous chronological entry is the next one in the reversed list.
            val previous = history.asReversed().getOrNull(index + 1)
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Dates.formatDate(point.recordedAt),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (previous != null && previous.price != point.price) {
                    val down = point.price < previous.price
                    Text(
                        (if (down) "▼ " else "▲ ") + money(abs(point.price - previous.price)),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (down) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                }
                Text(money(point.price), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun UpdatePriceDialog(current: Double, onConfirm: (Double) -> Unit, onDismiss: () -> Unit) {
    // Start with the current price selected so typing replaces it.
    var field by remember {
        val initial = Money.toInput(current)
        mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length)))
    }
    val parsed = Money.parse(field.text)
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_update_price)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.update_price_message),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                OutlinedTextField(
                    value = field,
                    onValueChange = { v -> field = v.copy(text = v.text.filter { it.isDigit() || it == '.' || it == ',' }.take(15)) },
                    prefix = { Text(Money.symbol(LocalCurrency.current)) },
                    isError = parsed == null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { parsed?.let(onConfirm) }),
                    modifier = Modifier.focusRequester(focusRequester),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { parsed?.let(onConfirm) }, enabled = parsed != null) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
