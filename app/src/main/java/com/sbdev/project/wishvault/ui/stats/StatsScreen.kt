package com.sbdev.project.wishvault.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sbdev.project.wishvault.R
import com.sbdev.project.wishvault.core.Dates
import com.sbdev.project.wishvault.domain.WishlistStats
import com.sbdev.project.wishvault.domain.model.Totals
import com.sbdev.project.wishvault.ui.components.LocalCurrency
import com.sbdev.project.wishvault.domain.computeStats
import com.sbdev.project.wishvault.domain.model.Priority
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.domain.repository.SettingsRepository
import com.sbdev.project.wishvault.domain.repository.WishItemRepository
import com.sbdev.project.wishvault.domain.repository.WishlistRepository
import com.sbdev.project.wishvault.ui.components.CategoryIcon
import com.sbdev.project.wishvault.ui.components.EmptyState
import com.sbdev.project.wishvault.ui.components.money
import com.sbdev.project.wishvault.ui.components.priorityColor
import com.sbdev.project.wishvault.ui.components.priorityLabel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.LocalDate
import javax.inject.Inject

data class StatsUiState(
    val allLists: Boolean = false,
    val listName: String = "",
    val stats: WishlistStats? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class StatsViewModel @Inject constructor(
    items: WishItemRepository,
    lists: WishlistRepository,
    settings: SettingsRepository,
) : ViewModel() {

    private val allLists = MutableStateFlow(false)

    private val source = combine(allLists, settings.settings) { all, s -> all to s.selectedListId }
        .flatMapLatest { (all, listId) -> if (all) items.observeAllItems() else items.observeItems(listId) }

    val state: StateFlow<StatsUiState> = combine(allLists, source, lists.observeLists(), settings.settings) { all, list, summaries, s ->
        val current = summaries.firstOrNull { it.wishlist.id == s.selectedListId }?.wishlist
        StatsUiState(
            allLists = all,
            listName = current?.let { "${it.emoji} ${it.name}" }.orEmpty(),
            stats = computeStats(list, LocalDate.now(), s.currencyCode),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsUiState())

    fun setAllLists(value: Boolean) = allLists.update { value }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsRoot(onBack: () -> Unit, viewModel: StatsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_stats)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) }
                },
            )
        },
    ) { padding ->
        val stats = state.stats ?: return@Scaffold
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !state.allLists,
                    onClick = { viewModel.setAllLists(false) },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                ) { Text(state.listName, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                SegmentedButton(
                    selected = state.allLists,
                    onClick = { viewModel.setAllLists(true) },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                ) { Text(stringResource(R.string.all_lists)) }
            }

            if (stats.pendingCount == 0 && stats.purchasedCount == 0) {
                EmptyState(
                    Icons.Outlined.Insights,
                    stringResource(R.string.stats_empty_title),
                    stringResource(R.string.stats_empty_message),
                    Modifier.height(360.dp),
                )
                return@Column
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(stringResource(R.string.stat_wishlist_total), money(stats.pendingTotal),
                    stringResource(R.string.stat_items, stats.pendingCount), Modifier.weight(1f), highlight = true)
                StatTile(stringResource(R.string.stat_purchased), money(stats.purchasedTotal),
                    stringResource(R.string.stat_items, stats.purchasedCount), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(stringResource(R.string.stat_this_month), money(stats.spentThisMonth), null, Modifier.weight(1f))
                StatTile(stringResource(R.string.stat_this_year), money(stats.spentThisYear), null, Modifier.weight(1f))
            }
            if (stats.pendingCount > 0) {
                StatTile(stringResource(R.string.stat_average), money(stats.averagePrice), null, Modifier.fillMaxWidth())
            }

            if (stats.byCategory.isNotEmpty()) {
                SectionCard(stringResource(R.string.stat_by_category)) {
                    stats.byCategory.forEach { row ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                            CategoryIcon(row.category, size = 32.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row {
                                    Text(row.category.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    Text(money(row.total), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                }
                                Spacer(Modifier.height(4.dp))
                                Bar(row.share, Color(row.category.color))
                            }
                        }
                    }
                }

                SectionCard(stringResource(R.string.stat_by_priority)) {
                    // Bars compare amounts in the app currency; the text shows every currency.
                    val appCurrency = LocalCurrency.current
                    val max = stats.byPriority.values.maxOfOrNull { it.amountIn(appCurrency) }?.takeIf { it > 0 } ?: 1.0
                    Priority.entries.reversed().forEach { p ->
                        val total = stats.byPriority[p] ?: Totals.Zero
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                            Text(priorityLabel(p), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(72.dp))
                            Box(Modifier.weight(1f)) { Bar((total.amountIn(appCurrency) / max).toFloat(), priorityColor(p)) }
                            Text(
                                money(total),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            }

            if (stats.upcoming.isNotEmpty()) {
                SectionCard(stringResource(R.string.stat_upcoming)) {
                    stats.upcoming.forEach { ItemRow(it, Dates.formatDate(it.targetDate!!)) }
                }
            }
            if (stats.atTargetPrice.isNotEmpty()) {
                SectionCard(stringResource(R.string.stat_at_target)) {
                    stats.atTargetPrice.forEach { ItemRow(it, money(it)) }
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, caption: String?, modifier: Modifier = Modifier, highlight: Boolean = false) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = if (highlight) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (caption != null) Text(caption, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 8.dp))
            content()
        }
    }
}

@Composable
private fun Bar(fraction: Float, color: Color) {
    Box(
        Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(color))
    }
}

@Composable
private fun ItemRow(item: WishItem, trailing: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(item.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(trailing, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
