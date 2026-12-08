package com.sbdev.project.wishvault.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.ChildFriendly
import androidx.compose.material.icons.outlined.Chair
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Diamond
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Kitchen
import androidx.compose.material.icons.outlined.LocalGroceryStore
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.Redeem
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material.icons.outlined.Toys
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Microwave
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.sbdev.project.wishvault.R
import com.sbdev.project.wishvault.core.Money
import com.sbdev.project.wishvault.domain.model.Category
import com.sbdev.project.wishvault.domain.model.Priority
import com.sbdev.project.wishvault.domain.model.Totals
import com.sbdev.project.wishvault.domain.model.WishItem

/** The user's chosen currency code, provided at the root. */
val LocalCurrency = compositionLocalOf { "INR" }

@Composable
fun money(amount: Double): String = Money.format(amount, LocalCurrency.current)

/** [amount] in [currency] (an item's own; null: the app's). */
@Composable
fun money(amount: Double, currency: String?): String = Money.format(amount, currency ?: LocalCurrency.current)

/** [item]'s price-like [amount], in the item's currency. */
@Composable
fun money(item: WishItem, amount: Double = item.price): String = money(amount, item.currency)

/** Totals per currency, e.g. "₹12,500 + $40". */
@Composable
fun money(totals: Totals): String = Money.formatAll(totals.inCurrencies(LocalCurrency.current))

object CategoryIcons {
    val all: Map<String, ImageVector> = linkedMapOf(
        "grocery" to Icons.Outlined.LocalGroceryStore,
        "mobile" to Icons.Outlined.Smartphone,
        "fashion" to Icons.Outlined.Checkroom,
        "beauty" to Icons.Outlined.Spa,
        "electronics" to Icons.Outlined.Devices,
        "appliances" to Icons.Outlined.Microwave,
        "home" to Icons.Outlined.Home,
        "sports" to Icons.Outlined.SportsSoccer,
        "toys" to Icons.Outlined.Toys,
        "books" to Icons.AutoMirrored.Outlined.MenuBook,
        "travel" to Icons.Outlined.Flight,
        "gaming" to Icons.Outlined.SportsEsports,
        "music" to Icons.Outlined.Headphones,
        "kitchen" to Icons.Outlined.Kitchen,
        "furniture" to Icons.Outlined.Chair,
        "health" to Icons.Outlined.HealthAndSafety,
        "jewelry" to Icons.Outlined.Diamond,
        "car" to Icons.Outlined.DirectionsCar,
        "pets" to Icons.Outlined.Pets,
        "baby" to Icons.Outlined.ChildFriendly,
        "tools" to Icons.Outlined.Build,
        "gift" to Icons.Outlined.Redeem,
        "other" to Icons.Outlined.Category,
    )

    fun of(key: String): ImageVector = all[key] ?: Icons.Outlined.Category
}

@Composable
fun CategoryIcon(category: Category, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val color = Color(category.color)
    Box(
        modifier = modifier.size(size).clip(CircleShape).background(color.copy(alpha = 0.22f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = CategoryIcons.of(category.iconKey),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
            modifier = Modifier.size(size * 0.55f),
        )
    }
}

/** Item photo if available, otherwise the category icon. */
@Composable
fun ItemThumbnail(imageUrl: String?, category: Category, modifier: Modifier = Modifier, size: Dp = 56.dp) {
    PhotoWithFallback(
        imageUrl, category, iconSize = size * 0.5f, contentDescription = null,
        modifier = modifier.size(size).clip(RoundedCornerShape(12.dp)),
    )
}

/** Item photo filling [modifier] (e.g. a square grid cell); the category icon when there's none. */
@Composable
fun ItemImage(
    imageUrl: String?,
    category: Category,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    iconSize: Dp = 48.dp,
) {
    PhotoWithFallback(imageUrl, category, iconSize, contentDescription, modifier)
}

/**
 * The photo over a tinted category placeholder. The placeholder shows while the photo loads (cached
 * photos appear at once) and stays when the URL is broken, or the device is offline with nothing cached.
 * Plain [AsyncImage] rather than `SubcomposeAsyncImage`, which is slow inside lazy lists.
 */
@Composable
private fun PhotoWithFallback(
    imageUrl: String?,
    category: Category,
    iconSize: Dp,
    contentDescription: String?,
    modifier: Modifier,
) {
    var loaded by remember(imageUrl) { mutableStateOf(false) }
    val background = if (loaded) MaterialTheme.colorScheme.surfaceContainerLowest else Color(category.color).copy(alpha = 0.22f)
    Box(modifier.background(background)) {
        if (!loaded) {
            Icon(
                CategoryIcons.of(category.iconKey), null,
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                modifier = Modifier.size(iconSize).align(Alignment.Center),
            )
        }
        if (!imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = imageUrl,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
                onState = { loaded = it is AsyncImagePainter.State.Success },
            )
        }
    }
}

@Composable
fun priorityLabel(priority: Priority): String = when (priority) {
    Priority.LOW -> stringResource(R.string.priority_low)
    Priority.MEDIUM -> stringResource(R.string.priority_medium)
    Priority.HIGH -> stringResource(R.string.priority_high)
}

@Composable
fun priorityColor(priority: Priority): Color = when (priority) {
    Priority.LOW -> MaterialTheme.colorScheme.outline
    Priority.MEDIUM -> MaterialTheme.colorScheme.secondary
    Priority.HIGH -> MaterialTheme.colorScheme.error
}

@Composable
fun SmallBadge(text: String, container: Color, content: Color, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Surface(color = container, contentColor = content, shape = RoundedCornerShape(6.dp), modifier = modifier) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (icon != null) Icon(icon, null, modifier = Modifier.size(12.dp))
            Text(text, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, message: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 16.dp),
            textAlign = TextAlign.Center,
        )
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
