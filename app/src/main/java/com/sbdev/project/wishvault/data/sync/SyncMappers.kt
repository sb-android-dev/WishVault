package com.sbdev.project.wishvault.data.sync

import com.sbdev.project.wishvault.data.local.CategoryEntity
import com.sbdev.project.wishvault.data.local.WishItemEntity
import com.sbdev.project.wishvault.data.local.WishlistEntity
import com.sbdev.project.wishvault.data.remote.CategoryBody
import com.sbdev.project.wishvault.data.remote.CategoryDto
import com.sbdev.project.wishvault.data.remote.ItemBody
import com.sbdev.project.wishvault.data.remote.ItemDto
import com.sbdev.project.wishvault.data.remote.WishlistBody
import com.sbdev.project.wishvault.data.remote.WishlistDto
import com.sbdev.project.wishvault.domain.model.SyncStatus
import com.sbdev.project.wishvault.domain.url.LinkIdentity

/*
 * Local rows <-> API bodies and DTOs. Outgoing values are kept inside the server's validation
 * limits (see backend SyncValidator) so an odd local value can't block a row from syncing forever.
 */

internal object SyncLimits {
    /** 2000-01-01; the server rejects earlier timestamps. */
    const val MIN_TIME = 946_684_800_000L
    const val MAX_TIME = 4_102_444_800_000L
    const val LIST_NAME = 100
    const val EMOJI = 16
    const val CATEGORY_NAME = 100
    const val ICON = 64
    const val ITEM_NAME = 500
    const val NOTE = 5_000
    const val URL = 4_000
    const val CURRENCY = 10
    const val MAX_PRICE = 10_000_000_000.0
}

private fun time(millis: Long): Long = millis.coerceIn(SyncLimits.MIN_TIME, SyncLimits.MAX_TIME)
private fun optionalTime(millis: Long?): Long? = millis?.takeIf { it in SyncLimits.MIN_TIME..SyncLimits.MAX_TIME }
private fun String.clip(max: Int): String = trim().take(max)
private fun Double.validPrice(): Double? = takeIf { it.isFinite() && it >= 0 && it < SyncLimits.MAX_PRICE }

/** Only web images are shared; a photo stored on this phone stays local. */
internal fun isWebImage(url: String?): Boolean = url != null && (url.startsWith("https://") || url.startsWith("http://"))

internal fun WishlistEntity.toBody() = WishlistBody(
    name = name.clip(SyncLimits.LIST_NAME),
    emoji = emoji.clip(SyncLimits.EMOJI),
    sortIndex = sortIndex,
    createdAt = time(createdAt),
    updatedAt = time(updatedAt),
)

internal fun CategoryEntity.toBody() = CategoryBody(
    name = name.clip(SyncLimits.CATEGORY_NAME),
    color = color,
    background = background,
    icon = icon.clip(SyncLimits.ICON).ifEmpty { "other" },
    createdAt = time(createdAt),
    updatedAt = time(updatedAt),
)

internal fun WishItemEntity.toBody(listUuid: String, categoryUuid: String?): ItemBody {
    val current = price.validPrice()
    val target = targetPrice?.validPrice()
    return ItemBody(
        listId = listUuid,
        categoryId = categoryUuid,
        name = name.clip(SyncLimits.ITEM_NAME),
        note = note.clip(SyncLimits.NOTE),
        url = link.clip(SyncLimits.URL).ifEmpty { null },
        normalizedUrl = normalizedUrl?.clip(SyncLimits.URL)?.ifEmpty { null },
        productHash = productHash?.takeIf { it.length <= 64 },
        imageUrl = imageUrl?.takeIf { isWebImage(it) && it.length <= SyncLimits.URL },
        priority = priority.coerceIn(0, 10),
        currentPrice = current,
        initialPrice = initialPrice.validPrice(),
        previousPrice = previousPrice?.validPrice(),
        targetPrice = target,
        currency = currency?.clip(SyncLimits.CURRENCY)?.ifEmpty { null },
        status = if (current != null && target != null && current <= target) "TARGET_REACHED" else "ACTIVE",
        isPurchased = isPurchased,
        purchasedAt = optionalTime(purchasedAt),
        targetDate = optionalTime(targetDate),
        createdAt = time(createdAt),
        updatedAt = time(updatedAt),
        priceUpdatedAt = time(priceUpdatedAt),
    )
}

/** The server's list as a local row; [local] is the existing row with the same uuid, if any. */
internal fun WishlistDto.toEntity(local: WishlistEntity?) = WishlistEntity(
    id = local?.id ?: 0,
    uuid = id,
    name = name,
    emoji = emoji,
    createdAt = createdAt,
    updatedAt = updatedAt,
    sortIndex = sortIndex,
    syncStatus = SyncStatus.SYNCED.name,
)

internal fun CategoryDto.toEntity(local: CategoryEntity?) = CategoryEntity(
    id = local?.id,
    uuid = id,
    name = name,
    color = color,
    background = background,
    icon = icon,
    createdAt = createdAt,
    updatedAt = updatedAt,
    syncStatus = SyncStatus.SYNCED.name,
)

/**
 * The server's item as a local row. Fields the server doesn't have (local photo, alert flags)
 * come from [local].
 */
internal fun ItemDto.toEntity(local: WishItemEntity?, listId: Long, categoryId: Long): WishItemEntity {
    val price = currentPrice ?: local?.price ?: 0.0
    val link = url.orEmpty()
    val identity = if (normalizedUrl == null && productHash == null && link.isNotEmpty()) LinkIdentity.of(link) else null
    return WishItemEntity(
        id = local?.id,
        uuid = id,
        name = name,
        price = price,
        categoryId = categoryId,
        note = note,
        link = link,
        listId = listId,
        priority = priority.coerceIn(0, 2),
        isPurchased = isPurchased,
        purchasedAt = purchasedAt,
        createdAt = createdAt,
        updatedAt = updatedAt,
        targetDate = targetDate,
        targetPrice = targetPrice,
        imageUrl = imageUrl ?: local?.imageUrl?.takeUnless { isWebImage(it) },
        initialPrice = initialPrice ?: price,
        previousPrice = previousPrice,
        currency = currency,
        normalizedUrl = identity?.normalizedUrl ?: normalizedUrl,
        productHash = identity?.productHash ?: productHash,
        hasUnreadDrop = local?.hasUnreadDrop ?: false,
        isAlertDismissed = local?.isAlertDismissed ?: false,
        lastCheckedAt = listOfNotNull(local?.lastCheckedAt, lastCheckedAt).maxOrNull(),
        syncStatus = SyncStatus.SYNCED.name,
        serverCheckBlocked = checkBlocked,
        stockStatus = stockStatus,
        // A dead-link doubt is the phone's own; the server's confirmed GONE clears it.
        goneSince = local?.goneSince?.takeIf { stockStatus != "GONE" },
        priceUpdatedAt = priceUpdatedAt ?: updatedAt,
    )
}

/** This row with [local]'s user fields (everything but the price fields): the local edit is newer. */
internal fun WishItemEntity.withUserFieldsOf(local: WishItemEntity): WishItemEntity {
    val sameProduct = local.link == link
    return copy(
        name = local.name,
        categoryId = local.categoryId,
        note = local.note,
        link = local.link,
        listId = local.listId,
        priority = local.priority,
        isPurchased = local.isPurchased,
        purchasedAt = local.purchasedAt,
        createdAt = local.createdAt,
        updatedAt = local.updatedAt,
        targetDate = local.targetDate,
        targetPrice = local.targetPrice,
        imageUrl = local.imageUrl,
        currency = local.currency,
        normalizedUrl = local.normalizedUrl,
        productHash = local.productHash,
        // A link changed here points at another product: the server's stock is the old one's.
        stockStatus = if (sameProduct) stockStatus else local.stockStatus,
        goneSince = if (sameProduct) goneSince else local.goneSince,
    )
}

/** This row with [local]'s price fields: the local price is newer. */
internal fun WishItemEntity.withPriceFieldsOf(local: WishItemEntity): WishItemEntity = copy(
    price = local.price,
    initialPrice = local.initialPrice,
    previousPrice = local.previousPrice,
    priceUpdatedAt = local.priceUpdatedAt,
    hasUnreadDrop = local.hasUnreadDrop,
    isAlertDismissed = local.isAlertDismissed,
)
