package com.sbdev.example.mywishlist.data.mapper

import com.sbdev.example.mywishlist.core.ColorUtils
import com.sbdev.example.mywishlist.data.local.CategoryEntity
import com.sbdev.example.mywishlist.data.local.PriceHistoryEntity
import com.sbdev.example.mywishlist.data.local.WishItemEntity
import com.sbdev.example.mywishlist.data.local.WishItemWithCategory
import com.sbdev.example.mywishlist.data.local.WishlistEntity
import com.sbdev.example.mywishlist.data.local.WishlistSummaryRow
import com.sbdev.example.mywishlist.domain.model.Category
import com.sbdev.example.mywishlist.domain.model.PricePoint
import com.sbdev.example.mywishlist.domain.model.Priority
import com.sbdev.example.mywishlist.domain.model.WishItem
import com.sbdev.example.mywishlist.domain.model.Wishlist
import com.sbdev.example.mywishlist.domain.model.WishlistSummary

/** Shown if an item somehow points at a category that no longer exists. */
val UnknownCategory = Category(id = -1, name = "Uncategorized", color = ColorUtils.parse("#b0bec5"), iconKey = "other")

fun CategoryEntity.toDomain() = Category(
    id = id ?: 0,
    name = name,
    color = color,
    iconKey = icon,
)

fun Category.toEntity() = CategoryEntity(
    id = id.takeIf { it > 0 },
    name = name,
    color = color,
    background = ColorUtils.surfaceFor(color),
    icon = iconKey,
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
)

fun WishItem.toEntity() = WishItemEntity(
    id = id.takeIf { it > 0 },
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
)

fun WishlistEntity.toDomain() = Wishlist(id, name, emoji, createdAt, sortIndex)

fun Wishlist.toEntity() = WishlistEntity(id, name, emoji, createdAt, sortIndex)

fun WishlistSummaryRow.toDomain() = WishlistSummary(list.toDomain(), pendingCount, pendingTotal)

fun PriceHistoryEntity.toDomain() = PricePoint(id, itemId, price, recordedAt)

fun PricePoint.toEntity() = PriceHistoryEntity(id, itemId, price, recordedAt)
