package com.sbdev.example.mywishlist.domain

import com.sbdev.example.mywishlist.domain.model.ItemQuery
import com.sbdev.example.mywishlist.domain.model.SortOrder
import com.sbdev.example.mywishlist.domain.model.StatusFilter
import com.sbdev.example.mywishlist.domain.model.WishItem

/**
 * Applies search, category, status filters and sort order. Search and category filters combine
 * (the old app applied only one of them at a time).
 */
fun List<WishItem>.applyQuery(query: ItemQuery): List<WishItem> {
    val term = query.search.trim()
    val filtered = filter { item ->
        val statusOk = when (query.status) {
            StatusFilter.ACTIVE -> !item.isPurchased
            StatusFilter.PURCHASED -> item.isPurchased
            StatusFilter.ALL -> true
        }
        val categoryOk = query.categoryIds.isEmpty() || item.category.id in query.categoryIds
        val storeOk = query.storeKeys.isEmpty() || StoreInfo.of(item)?.key in query.storeKeys
        val searchOk = term.isEmpty() ||
            item.name.contains(term, ignoreCase = true) ||
            item.note.contains(term, ignoreCase = true)
        statusOk && categoryOk && storeOk && searchOk
    }
    return filtered.sortedWith(query.sort.comparator())
}

fun SortOrder.comparator(): Comparator<WishItem> = when (this) {
    SortOrder.NEWEST -> compareByDescending<WishItem> { it.createdAt }.thenByDescending { it.id }
    SortOrder.OLDEST -> compareBy<WishItem> { it.createdAt }.thenBy { it.id }
    SortOrder.PRICE_LOW_HIGH -> compareBy { it.price }
    SortOrder.PRICE_HIGH_LOW -> compareByDescending { it.price }
    SortOrder.PRIORITY -> compareByDescending<WishItem> { it.priority.value }.thenByDescending { it.createdAt }
    SortOrder.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
    // Items without a target date go last.
    SortOrder.TARGET_DATE -> compareBy<WishItem, Long?>(nullsLast()) { it.targetDate }.thenBy { it.name }
}
