package com.sbdev.project.wishvault.data.mapper

import com.sbdev.project.wishvault.core.ColorUtils
import com.sbdev.project.wishvault.data.local.CategoryEntity
import com.sbdev.project.wishvault.data.local.PriceHistoryEntity
import com.sbdev.project.wishvault.data.local.WishItemEntity
import com.sbdev.project.wishvault.data.local.WishItemWithCategory
import com.sbdev.project.wishvault.data.local.WishlistEntity
import com.sbdev.project.wishvault.data.local.WishlistSummaryRow
import com.sbdev.project.wishvault.domain.model.Category
import com.sbdev.project.wishvault.domain.model.PricePoint
import com.sbdev.project.wishvault.domain.model.Priority
import com.sbdev.project.wishvault.domain.model.SyncStatus
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.domain.model.Wishlist
import com.sbdev.project.wishvault.domain.model.WishlistSummary
import com.sbdev.project.wishvault.domain.model.Totals
import com.sbdev.project.wishvault.domain.model.StockStatus

/** Shown if an item somehow points at a category that no longer exists. */
val UnknownCategory = Category(id = -1, name = "Uncategorized", color = ColorUtils.parse("#b0bec5"), iconKey = "other")

fun CategoryEntity.toDomain() = Category(
    id = id ?: 0,
    name = name,
    color = color,
    iconKey = icon,
)

/** A locally edited category: always [SyncStatus.PENDING]. */
fun Category.toEntity(uuid: String, createdAt: Long, updatedAt: Long) = CategoryEntity(
    id = id.takeIf { it > 0 },
    uuid = uuid,
    name = name,
    color = color,
    background = ColorUtils.surfaceFor(color),
    icon = iconKey,
    createdAt = createdAt,
    updatedAt = updatedAt,
    syncStatus = SyncStatus.PENDING.name,
)

fun WishItemWithCategory.toDomain() = WishItem(
    id = item.id ?: 0,
    listId = item.listId,
    name = item.name,
    price = item.price,
    category = category?.toDomain() ?: UnknownCategory.copy(id = item.categoryId),
    note = item.note,
    link = item.link,
    priority = Priority.from(item.priority),
    isPurchased = item.isPurchased,
    purchasedAt = item.purchasedAt,
    createdAt = item.createdAt,
    updatedAt = item.updatedAt,
    targetDate = item.targetDate,
    targetPrice = item.targetPrice,
    imageUrl = item.imageUrl,
    initialPrice = item.initialPrice,
    previousPrice = item.previousPrice,
    currency = item.currency,
    normalizedUrl = item.normalizedUrl,
    productHash = item.productHash,
    hasUnreadDrop = item.hasUnreadDrop,
    isAlertDismissed = item.isAlertDismissed,
    lastCheckedAt = item.lastCheckedAt,
    stockStatus = StockStatus.fromName(item.stockStatus),
    goneSince = item.goneSince,
    priceUpdatedAt = item.priceUpdatedAt,
    syncStatus = SyncStatus.fromName(item.syncStatus),
)

/** [uuid] is the item's server ID: the existing one when updating, a new one when inserting. */
fun WishItem.toEntity(uuid: String) = WishItemEntity(
    id = id.takeIf { it > 0 },
    uuid = uuid,
    name = name,
    price = price,
    categoryId = category.id,
    note = note,
    link = link,
    listId = listId,
    priority = priority.value,
    isPurchased = isPurchased,
    purchasedAt = purchasedAt,
    createdAt = createdAt,
    updatedAt = updatedAt,
    targetDate = targetDate,
    targetPrice = targetPrice,
    imageUrl = imageUrl,
    initialPrice = initialPrice,
    previousPrice = previousPrice,
    currency = currency,
    normalizedUrl = normalizedUrl,
    productHash = productHash,
    hasUnreadDrop = hasUnreadDrop,
    isAlertDismissed = isAlertDismissed,
    lastCheckedAt = lastCheckedAt,
    syncStatus = syncStatus.name,
    stockStatus = stockStatus?.name,
    goneSince = goneSince,
    priceUpdatedAt = priceUpdatedAt,
)

fun WishlistEntity.toDomain() = Wishlist(id, name, emoji, createdAt, sortIndex)

/** A locally edited list: always [SyncStatus.PENDING]. */
fun Wishlist.toEntity(uuid: String, updatedAt: Long) = WishlistEntity(
    id = id,
    uuid = uuid,
    name = name,
    emoji = emoji,
    createdAt = createdAt,
    updatedAt = updatedAt,
    sortIndex = sortIndex,
    syncStatus = SyncStatus.PENDING.name,
)

fun WishlistSummaryRow.toDomain(pendingTotal: Totals) = WishlistSummary(list.toDomain(), pendingCount, pendingTotal)

fun PriceHistoryEntity.toDomain() = PricePoint(id, itemId, price, recordedAt)

fun PricePoint.toEntity() = PriceHistoryEntity(id, itemId, price, recordedAt)
