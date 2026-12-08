package com.sbdev.project.wishvault.ui.home

import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.RemoveShoppingCart
import com.sbdev.project.wishvault.domain.model.StockStatus
import com.sbdev.project.wishvault.domain.pricecheck.LastPriceCheck
import com.sbdev.project.wishvault.domain.pricecheck.ManualCheckResult
import androidx.compose.material.icons.outlined.Refresh
import android.text.format.DateUtils
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.FilterListOff
import androidx.compose.material.icons.outlined.Redeem
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.automirrored.outlined.TrendingDown
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextDecoration
import com.sbdev.project.wishvault.domain.StoreInfo
import com.sbdev.project.wishvault.ui.components.ItemImage
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sbdev.project.wishvault.R
import com.sbdev.project.wishvault.core.Dates
import com.sbdev.project.wishvault.domain.model.Category
import com.sbdev.project.wishvault.domain.model.Priority
import com.sbdev.project.wishvault.domain.model.SortOrder
import com.sbdev.project.wishvault.domain.model.StatusFilter
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.ui.components.EmptyState
import com.sbdev.project.wishvault.ui.components.ItemThumbnail
import com.sbdev.project.wishvault.ui.components.SmallBadge
import com.sbdev.project.wishvault.ui.components.money
import com.sbdev.project.wishvault.ui.components.priorityColor
import com.sbdev.project.wishvault.ui.components.priorityLabel
import com.sbdev.project.wishvault.ui.theme.FinancialTotal

@Composable
fun HomeRoot(
    onAddItem: () -> Unit,
    onOpenItem: (Long) -> Unit,
    onOpenCategories: () -> Unit,
    onOpenLists: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val nextPriceCheckAt by viewModel.nextPriceCheckAt.collectAsStateWithLifecycle()
    val lastPriceCheck by viewModel.lastPriceCheck.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    val deletedMsg = stringResource(R.string.msg_item_deleted)
    val purchasedMsg = stringResource(R.string.msg_marked_purchased)
    val unpurchasedMsg = stringResource(R.string.msg_moved_back)
    val undo = stringResource(R.string.action_undo)
    val shareTitle = stringResource(R.string.action_share_list)
    val alertDismissedMsg = stringResource(R.string.msg_drop_alert_dismissed)
    val checkStartedMsg = stringResource(R.string.msg_price_check_started)
    val checkTooSoonMsg = stringResource(R.string.msg_price_check_too_soon)
    val checkOfflineMsg = stringResource(R.string.msg_price_check_offline)
    val uriHandler = LocalUriHandler.current

    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                is HomeEvent.ItemDeleted -> {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(deletedMsg.format(event.deleted.item.name.short()), undo, duration = SnackbarDuration.Short)
                    if (result == SnackbarResult.ActionPerformed) viewModel.onUndoDelete(event.deleted)
                }
                is HomeEvent.PurchaseToggled -> {
                    snackbar.currentSnackbarData?.dismiss()
                    val msg = (if (event.purchased) purchasedMsg else unpurchasedMsg).format(event.name.short())
                    val result = snackbar.showSnackbar(msg, undo, duration = SnackbarDuration.Short)
                    if (result == SnackbarResult.ActionPerformed) viewModel.onUndoPurchase(event.itemId, event.purchased)
                }
                is HomeEvent.ShareText -> {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, event.text)
                    context.startActivity(Intent.createChooser(send, shareTitle))
                }
                is HomeEvent.PriceCheck -> {
                    snackbar.currentSnackbarData?.dismiss()
                    val msg = when (val result = event.result) {
                        is ManualCheckResult.Started -> checkStartedMsg
                        is ManualCheckResult.TooSoon -> checkTooSoonMsg.format(checkTime(context, result.nextAllowedAt))
                        ManualCheckResult.Offline -> checkOfflineMsg
                    }
                    snackbar.showSnackbar(msg, duration = SnackbarDuration.Long)
                }
                is HomeEvent.DropAlertDismissed -> {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(alertDismissedMsg.format(event.name.short()), undo, duration = SnackbarDuration.Short)
                    if (result == SnackbarResult.ActionPerformed) viewModel.onUndoDismissDropAlert(event.itemId)
                }
            }
        }
    }

    HomeScreen(
        state = state,
        snackbarHostState = snackbar,
        onSearchChange = viewModel::onSearchChange,
        onToggleCategory = viewModel::onToggleCategory,
        onToggleStore = viewModel::onToggleStore,
        onToggleLayout = viewModel::onToggleLayout,
        onClearFilters = viewModel::onClearFilters,
        onStatusChange = viewModel::onStatusChange,
        onSortChange = viewModel::onSortChange,
        onSelectList = viewModel::onSelectList,
        onDelete = viewModel::onDelete,
        onTogglePurchased = viewModel::onTogglePurchased,
        onShareList = viewModel::onShareList,
        onViewDeal = { item ->
            viewModel.onViewDeal(item)
            val url = item.link.ifBlank { item.normalizedUrl.orEmpty() }
            val opened = url.isNotBlank() && runCatching { uriHandler.openUri(url) }.isSuccess
            if (!opened) onOpenItem(item.id)
        },
        onDismissDropAlert = viewModel::onDismissDropAlert,
        onAddItem = onAddItem,
        onOpenItem = onOpenItem,
        onOpenCategories = onOpenCategories,
        onOpenLists = onOpenLists,
        onOpenStats = onOpenStats,
        onOpenSettings = onOpenSettings,
        nextPriceCheckAt = nextPriceCheckAt,
        lastPriceCheck = lastPriceCheck,
        onCheckPrices = viewModel::onCheckPrices,
        onMenuOpened = viewModel::onMenuOpened,
    )
}

/** e.g. "6:30 PM"; "Sat 6:30 AM" when it isn't today; "28 Nov, 6:30 AM" when it's over 6 days away. */
private fun checkTime(context: Context, at: Long): String {
    val farAway = kotlin.math.abs(at - System.currentTimeMillis()) > 6 * DateUtils.DAY_IN_MILLIS
    val day = when {
        DateUtils.isToday(at) -> 0
        farAway -> DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR
        else -> DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
    }
    return DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_TIME or day)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    snackbarHostState: SnackbarHostState,
    onSearchChange: (String) -> Unit,
    onToggleCategory: (Long) -> Unit,
    onToggleStore: (String) -> Unit,
    onToggleLayout: () -> Unit,
    onClearFilters: () -> Unit,
    onStatusChange: (StatusFilter) -> Unit,
    onSortChange: (SortOrder) -> Unit,
    onSelectList: (Long) -> Unit,
    onDelete: (WishItem) -> Unit,
    onTogglePurchased: (WishItem) -> Unit,
    onShareList: () -> Unit,
    onViewDeal: (WishItem) -> Unit,
    onDismissDropAlert: (WishItem) -> Unit,
    onAddItem: () -> Unit,
    onOpenItem: (Long) -> Unit,
    onOpenCategories: () -> Unit,
    onOpenLists: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenSettings: () -> Unit,
    nextPriceCheckAt: Long? = null,
    lastPriceCheck: LastPriceCheck? = null,
    onCheckPrices: () -> Unit = {},
    onMenuOpened: () -> Unit = {},
) {
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val gridState = rememberLazyGridState()
    val fabExpanded by remember { derivedStateOf { gridState.firstVisibleItemIndex == 0 } }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { ListSwitcher(state, onSelectList, onOpenLists) },
                actions = {
                    IconButton(onClick = onOpenStats) {
                        Icon(Icons.Outlined.BarChart, stringResource(R.string.title_stats))
                    }
                    OverflowMenu(onShareList, onOpenCategories, onOpenLists, onOpenSettings, nextPriceCheckAt, lastPriceCheck, onCheckPrices, onMenuOpened)
                },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            val addLabel = stringResource(R.string.action_add_item)
            ExtendedFloatingActionButton(
                onClick = onAddItem,
                expanded = fabExpanded,
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text(addLabel) },
                // The animated label isn't exposed to accessibility services, so label the button itself
                // (otherwise TalkBack announces an unlabelled button, also when the FAB is collapsed).
                modifier = Modifier.semantics { contentDescription = addLabel },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        // One lazy grid for both layouts (1 or 2 columns); header rows span the full width.
        val full: (LazyGridItemSpanScope.() -> GridItemSpan) = { GridItemSpan(maxLineSpan) }
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (state.gridLayout) 2 else 1),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 88.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(if (state.gridLayout) 12.dp else 8.dp),
        ) {
            // Always present (empty when there are no drops): inserting it above the summary later
            // would make the list keep the summary anchored and scroll the new alerts out of view.
            item(key = "price_drops", span = full) {
                PriceDropAlerts(
                    drops = state.priceDrops,
                    onOpenItem = { onOpenItem(it.id) },
                    onViewDeal = onViewDeal,
                    onDismiss = onDismissDropAlert,
                    modifier = Modifier.animateContentSize(),
                )
            }
            item(key = "summary", span = full) { SummaryCard(state) }
            item(key = "search", span = full) { SearchField(state.query.search, onSearchChange) }
            item(key = "status", span = full) { StatusSelector(state.query.status, onStatusChange) }
            item(key = "chips", span = full) {
                FilterRow(
                    categories = state.categories,
                    selectedCategories = state.query.categoryIds,
                    stores = state.stores,
                    selectedStores = state.query.storeKeys,
                    sort = state.query.sort,
                    gridLayout = state.gridLayout,
                    onToggleCategory = onToggleCategory,
                    onToggleStore = onToggleStore,
                    onSortChange = onSortChange,
                    onToggleLayout = onToggleLayout,
                )
            }

            if (state.query.hasFilters && state.items.isNotEmpty()) {
                item(key = "filtered", span = full) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.filtered_summary, state.items.size, money(state.shownTotal)),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onClearFilters) { Text(stringResource(R.string.action_clear)) }
                    }
                }
            }

            if (state.items.isEmpty() && !state.isLoading) {
                item(key = "empty", span = full) {
                    when {
                        state.query.hasFilters -> EmptyState(
                            Icons.Outlined.FilterListOff,
                            stringResource(R.string.empty_filtered_title),
                            stringResource(R.string.empty_filtered_message),
                            Modifier.height(320.dp),
                        )
                        state.query.status == StatusFilter.PURCHASED -> EmptyState(
                            Icons.Outlined.CheckCircle,
                            stringResource(R.string.empty_purchased_title),
                            stringResource(R.string.empty_purchased_message),
                            Modifier.height(320.dp),
                        )
                        else -> EmptyState(
                            Icons.Outlined.Redeem,
                            stringResource(R.string.empty_title),
                            stringResource(R.string.empty_message),
                            Modifier.height(320.dp),
                        )
                    }
                }
            }

            itemsIndexed(state.items, key = { _, item -> item.id }) { index, item ->
                if (state.gridLayout) {
                    // 16dp outer margins, 12dp gutter between the two columns.
                    val edges = if (index % 2 == 0) Modifier.padding(start = 16.dp, end = 6.dp)
                    else Modifier.padding(start = 6.dp, end = 16.dp)
                    GridItemCard(item, onClick = { onOpenItem(item.id) }, modifier = Modifier.animateItem().then(edges))
                } else {
                    SwipeableItem(
                        item = item,
                        onDelete = { onDelete(item) },
                        onTogglePurchased = { onTogglePurchased(item) },
                        onClick = { onOpenItem(item.id) },
                        modifier = Modifier.animateItem().padding(horizontal = 16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ListSwitcher(state: HomeUiState, onSelectList: (Long) -> Unit, onOpenLists: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) {
            Text(
                text = state.list?.let { "${it.emoji}  ${it.name}" } ?: stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Filled.ArrowDropDown, stringResource(R.string.action_switch_list), tint = MaterialTheme.colorScheme.onSurface)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            state.lists.forEach { summary ->
                val selected = summary.wishlist.id == state.list?.id
                DropdownMenuItem(
                    text = {
                        Column {
                            Text("${summary.wishlist.emoji}  ${summary.wishlist.name}")
                            Text(
                                stringResource(R.string.list_summary, summary.pendingCount, money(summary.pendingTotal)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    trailingIcon = if (selected) ({ Icon(Icons.Filled.Check, null) }) else null,
                    onClick = {
                        expanded = false
                        onSelectList(summary.wishlist.id)
                    },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_manage_lists)) },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.ListAlt, null) },
                onClick = {
                    expanded = false
                    onOpenLists()
                },
            )
        }
    }
}

@Composable
private fun OverflowMenu(
    onShareList: () -> Unit,
    onOpenCategories: () -> Unit,
    onOpenLists: () -> Unit,
    onOpenSettings: () -> Unit,
    nextPriceCheckAt: Long?,
    lastPriceCheck: LastPriceCheck?,
    onCheckPrices: () -> Unit,
    onMenuOpened: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Box {
        IconButton(onClick = { expanded = true; onMenuOpened() }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options)) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            // Read when the menu opens, so a slot that has come round shows as available.
            val waitUntil = nextPriceCheckAt?.takeIf { it > System.currentTimeMillis() }
            DropdownMenuItem(
                text = {
                    Column {
                        Text(stringResource(R.string.action_check_prices))
                        if (lastPriceCheck != null) {
                            val kind = stringResource(if (lastPriceCheck.manual) R.string.check_kind_manual else R.string.check_kind_auto)
                            Text(
                                stringResource(R.string.check_prices_last, checkTime(context, lastPriceCheck.at), kind),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (waitUntil != null) {
                            Text(
                                stringResource(R.string.check_prices_again_at, checkTime(context, waitUntil)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                leadingIcon = { Icon(Icons.Outlined.Refresh, null) },
                onClick = { expanded = false; onCheckPrices() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_share_list)) },
                leadingIcon = { Icon(Icons.Outlined.Share, null) },
                onClick = { expanded = false; onShareList() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.title_categories)) },
                leadingIcon = { Icon(Icons.Outlined.Category, null) },
                onClick = { expanded = false; onOpenCategories() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.title_lists)) },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.ListAlt, null) },
                onClick = { expanded = false; onOpenLists() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.title_settings)) },
                leadingIcon = { Icon(Icons.Outlined.Settings, null) },
                onClick = { expanded = false; onOpenSettings() },
            )
        }
    }
}

@Composable
private fun SummaryCard(state: HomeUiState) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(stringResource(R.string.summary_wishlist_total), style = MaterialTheme.typography.labelLarge)
            Text(money(state.pendingTotal), style = FinancialTotal)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(
                    R.string.summary_counts,
                    state.pendingCount,
                    state.purchasedCount,
                    money(state.purchasedTotal),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        placeholder = { Text(stringResource(R.string.search_hint)) },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) { Icon(Icons.Filled.Close, stringResource(R.string.action_clear)) }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatusSelector(status: StatusFilter, onChange: (StatusFilter) -> Unit) {
    val options = listOf(
        StatusFilter.ACTIVE to R.string.status_active,
        StatusFilter.PURCHASED to R.string.status_purchased,
        StatusFilter.ALL to R.string.status_all,
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        options.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = status == value,
                onClick = { onChange(value) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) { Text(stringResource(label)) }
        }
    }
}

@Composable
fun sortLabel(sort: SortOrder): String = stringResource(
    when (sort) {
        SortOrder.NEWEST -> R.string.sort_newest
        SortOrder.OLDEST -> R.string.sort_oldest
        SortOrder.PRICE_LOW_HIGH -> R.string.sort_price_low
        SortOrder.PRICE_HIGH_LOW -> R.string.sort_price_high
        SortOrder.PRIORITY -> R.string.sort_priority
        SortOrder.NAME -> R.string.sort_name
        SortOrder.TARGET_DATE -> R.string.sort_target_date
    }
)

@Composable
private fun FilterRow(
    categories: List<Category>,
    selectedCategories: Set<Long>,
    stores: List<StoreInfo>,
    selectedStores: Set<String>,
    sort: SortOrder,
    gridLayout: Boolean,
    onToggleCategory: (Long) -> Unit,
    onToggleStore: (String) -> Unit,
    onSortChange: (SortOrder) -> Unit,
    onToggleLayout: () -> Unit,
) {
    var sortMenu by remember { mutableStateOf(false) }
    LazyRow(
        contentPadding = PaddingValues(start = 8.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "layout") {
            IconButton(onClick = onToggleLayout) {
                Icon(
                    if (gridLayout) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                    stringResource(if (gridLayout) R.string.action_show_list else R.string.action_show_grid),
                )
            }
        }
        item(key = "sort") {
            Box {
                FilterChip(
                    selected = false,
                    onClick = { sortMenu = true },
                    label = { Text(sortLabel(sort)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.Sort, stringResource(R.string.sort_by), Modifier.size(18.dp)) },
                    trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp)) },
                )
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    SortOrder.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(sortLabel(option)) },
                            trailingIcon = if (option == sort) ({ Icon(Icons.Filled.Check, null) }) else null,
                            onClick = { sortMenu = false; onSortChange(option) },
                        )
                    }
                }
            }
        }
        items(stores, key = { "store_${it.key}" }) { store ->
            FilterChip(
                selected = store.key in selectedStores,
                onClick = { onToggleStore(store.key) },
                label = { Text(store.name) },
                leadingIcon = { Icon(Icons.Outlined.Storefront, null, Modifier.size(16.dp)) },
            )
        }
        if (stores.isNotEmpty() && categories.isNotEmpty()) {
            item(key = "divider") {
                VerticalDivider(Modifier.height(24.dp))
            }
        }
        items(categories, key = { "category_${it.id}" }) { category ->
            FilterChip(
                selected = category.id in selectedCategories,
                onClick = { onToggleCategory(category.id) },
                label = { Text(category.name) },
                leadingIcon = {
                    Box(Modifier.size(10.dp).background(Color(category.color), RoundedCornerShape(50)))
                },
                colors = FilterChipDefaults.filterChipColors(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableItem(
    item: WishItem,
    onDelete: () -> Unit,
    onTogglePurchased: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dismissState = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier,
        onDismiss = { direction ->
            when (direction) {
                SwipeToDismissBoxValue.EndToStart -> onDelete()
                SwipeToDismissBoxValue.StartToEnd -> onTogglePurchased()
                SwipeToDismissBoxValue.Settled -> Unit
            }
            // Snap back; the list itself updates from the database.
            scope.launch { dismissState.reset() }
        },
        backgroundContent = {
            val direction = dismissState.dismissDirection
            val (color, icon, alignment) = when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> Triple(
                    MaterialTheme.colorScheme.primary,
                    if (item.isPurchased) Icons.AutoMirrored.Outlined.Undo else Icons.Filled.Check,
                    Alignment.CenterStart,
                )
                SwipeToDismissBoxValue.EndToStart -> Triple(
                    MaterialTheme.colorScheme.error, Icons.Outlined.Delete, Alignment.CenterEnd,
                )
                SwipeToDismissBoxValue.Settled -> Triple(Color.Transparent, null, Alignment.Center)
            }
            Box(
                Modifier.fillMaxSize().background(color, MaterialTheme.shapes.medium).padding(horizontal = 24.dp),
                contentAlignment = alignment,
            ) {
                if (icon != null) Icon(icon, null, tint = MaterialTheme.colorScheme.surface)
            }
        },
    ) {
        ItemCard(item, onClick)
    }
}

@Composable
private fun ItemCard(item: WishItem, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            ItemThumbnail(item.imageUrl, item.category)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = if (item.isPurchased) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    listOfNotNull(item.category.name, StoreInfo.of(item)?.name).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ItemBadges(item)
            }
            Spacer(Modifier.width(8.dp))
            PriceColumn(item, horizontalAlignment = Alignment.End)
        }
    }
}

/** Current price; for a dropped price also the previous price struck through and a -N% pill. */
@Composable
private fun PriceColumn(item: WishItem, horizontalAlignment: Alignment.Horizontal, showPill: Boolean = true) {
    val previous = item.previousPrice.takeIf { !item.isPurchased && item.priceDrop != null }
    val percent = item.priceDropPercent
    val description = if (previous != null) {
        stringResource(R.string.price_dropped_description, money(item), money(item, previous))
    } else {
        money(item)
    }
    Column(
        horizontalAlignment = horizontalAlignment,
        modifier = Modifier.clearAndSetSemantics { contentDescription = description },
    ) {
        Text(money(item), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (previous != null) {
            Text(
                money(item, previous),
                style = MaterialTheme.typography.bodySmall,
                textDecoration = TextDecoration.LineThrough,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (showPill && percent != null) DropPill(percent, Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun DropPill(percent: Int, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(50),
        modifier = modifier,
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Outlined.TrendingDown, null, Modifier.size(12.dp))
            Spacer(Modifier.width(2.dp))
            Text(stringResource(R.string.drop_alert_percent, percent), style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Grid layout card: photo first, drop pill over it, then name, store and prices. */
@Composable
private fun GridItemCard(item: WishItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Box {
            ItemImage(item.imageUrl, item.category, Modifier.fillMaxWidth().aspectRatio(1f))
            val percent = item.priceDropPercent
            if (!item.isPurchased && percent != null) {
                DropPill(percent, Modifier.align(Alignment.TopStart).padding(8.dp))
            }
            if (item.isPurchased) {
                SmallBadge(
                    stringResource(R.string.badge_purchased),
                    MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer,
                    icon = Icons.Filled.Check,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                )
            }
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                item.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                StoreInfo.of(item)?.name ?: item.category.name,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            PriceColumn(item, horizontalAlignment = Alignment.Start, showPill = false)
        }
    }
}

@Composable
private fun ItemBadges(item: WishItem) {
    val badges = buildList<@Composable () -> Unit> {
        if (item.isPurchased) add {
            SmallBadge(
                stringResource(R.string.badge_purchased),
                MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer,
                icon = Icons.Filled.Check,
            )
        }
        if (!item.isPurchased && item.priority != Priority.MEDIUM) add {
            val color = priorityColor(item.priority)
            SmallBadge(priorityLabel(item.priority), color.copy(alpha = 0.15f), color)
        }
        if (!item.isPurchased && item.stockStatus == StockStatus.GONE) add {
            SmallBadge(
                stringResource(R.string.badge_link_broken),
                MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer,
                icon = Icons.Outlined.LinkOff,
            )
        }
        if (!item.isPurchased && item.stockStatus == StockStatus.OUT_OF_STOCK) add {
            SmallBadge(
                stringResource(R.string.badge_out_of_stock),
                MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurfaceVariant,
                icon = Icons.Outlined.RemoveShoppingCart,
            )
        }
        if (!item.isPurchased && item.isAtTargetPrice) add {
            SmallBadge(
                stringResource(R.string.badge_target_price),
                MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer,
                icon = Icons.AutoMirrored.Outlined.TrendingDown,
            )
        }
        val target = item.targetDate
        if (!item.isPurchased && target != null) add {
            SmallBadge(
                dueLabel(target),
                MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer,
                icon = Icons.Outlined.Event,
            )
        }
    }
    AnimatedVisibility(badges.isNotEmpty()) {
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            badges.forEach { it() }
        }
    }
}

@Composable
fun dueLabel(targetDate: Long): String {
    val days = Dates.daysUntil(targetDate)
    return when {
        days < 0 -> stringResource(R.string.due_overdue)
        days == 0L -> stringResource(R.string.due_today)
        days == 1L -> stringResource(R.string.due_tomorrow)
        days <= 30 -> stringResource(R.string.due_in_days, days.toInt())
        else -> Dates.formatDate(targetDate)
    }
}

/** Item names can be whole product titles; keep snackbar messages to a line or two. */
private fun String.short(max: Int = 40): String =
    if (length <= max) this else take(max).trimEnd(' ', '-', '|', ',') + "…"
