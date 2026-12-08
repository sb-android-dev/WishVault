package com.sbdev.project.wishvault.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sbdev.project.wishvault.R
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.ui.components.ItemThumbnail
import com.sbdev.project.wishvault.ui.components.money

/**
 * Price-drop alerts at the top of Home: a single banner, or a snapping carousel for several drops.
 */
@Composable
fun PriceDropAlerts(
    drops: List<WishItem>,
    onOpenItem: (WishItem) -> Unit,
    onViewDeal: (WishItem) -> Unit,
    onDismiss: (WishItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (drops.isEmpty()) return
    if (drops.size == 1) {
        PriceDropCard(
            item = drops.single(),
            position = null,
            onOpen = onOpenItem,
            onViewDeal = onViewDeal,
            onDismiss = onDismiss,
            modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        return
    }
    val listState = rememberLazyListState()
    LazyRow(
        state = listState,
        flingBehavior = rememberSnapFlingBehavior(listState),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        itemsIndexed(drops, key = { _, item -> item.id }) { index, item ->
            PriceDropCard(
                item = item,
                position = index + 1 to drops.size,
                onOpen = onOpenItem,
                onViewDeal = onViewDeal,
                onDismiss = onDismiss,
                modifier = Modifier.fillParentMaxWidth(0.88f).animateItem(),
            )
        }
    }
}

@Composable
private fun PriceDropCard(
    item: WishItem,
    position: Pair<Int, Int>?,
    onOpen: (WishItem) -> Unit,
    onViewDeal: (WishItem) -> Unit,
    onDismiss: (WishItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val previous = item.previousPrice ?: return
    val percent = item.priceDropPercent ?: return
    val saving = item.priceDrop ?: return

    Card(
        onClick = { onOpen(item) },
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.TrendingDown, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.drop_alert_title), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(
                        stringResource(R.string.drop_alert_percent, percent),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                if (position != null) {
                    Text(
                        stringResource(R.string.drop_alert_position, position.first, position.second),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                IconButton(onClick = { onDismiss(item) }) {
                    Icon(Icons.Filled.Close, stringResource(R.string.drop_alert_dismiss))
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 12.dp)) {
                ItemThumbnail(item.imageUrl, item.category, size = 64.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        item.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.size(4.dp))
                    val wasText = stringResource(R.string.drop_alert_was, money(item, previous))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(money(item), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            money(item, previous),
                            style = MaterialTheme.typography.bodyMedium,
                            textDecoration = TextDecoration.LineThrough,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f),
                            modifier = Modifier.semantics { contentDescription = wasText },
                        )
                    }
                    Text(
                        stringResource(R.string.drop_alert_savings, money(item, saving)),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            Button(
                onClick = { onViewDeal(item) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier.padding(top = 12.dp, end = 12.dp).fillMaxWidth(),
            ) {
                Text(stringResource(R.string.drop_alert_view_deal))
                Spacer(Modifier.width(8.dp))
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp))
            }
        }
    }
}
