package com.sbdev.example.mywishlist.domain

import com.sbdev.example.mywishlist.domain.model.Category
import com.sbdev.example.mywishlist.domain.model.Priority
import com.sbdev.example.mywishlist.domain.model.WishItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class CategoryTotal(val category: Category, val total: Double, val count: Int, val share: Float)

data class WishlistStats(
    val pendingTotal: Double,
    val pendingCount: Int,
    val purchasedTotal: Double,
    val purchasedCount: Int,
    val spentThisMonth: Double,
    val spentThisYear: Double,
    val averagePrice: Double,
    val byCategory: List<CategoryTotal>,
    val byPriority: Map<Priority, Double>,
    val upcoming: List<WishItem>,
    val atTargetPrice: List<WishItem>,
)

fun computeStats(items: List<WishItem>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): WishlistStats {
    val pending = items.filterNot { it.isPurchased }
    val purchased = items.filter { it.isPurchased }
    val pendingTotal = pending.sumOf { it.price }

    fun purchaseDate(item: WishItem) = item.purchasedAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }

    val byCategory = pending.groupBy { it.category.id }
        .map { (_, group) ->
            val total = group.sumOf { it.price }
            CategoryTotal(
                category = group.first().category,
                total = total,
                count = group.size,
                share = if (pendingTotal > 0) (total / pendingTotal).toFloat() else 0f,
            )
        }
        .sortedByDescending { it.total }

    val todayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()

    return WishlistStats(
        pendingTotal = pendingTotal,
        pendingCount = pending.size,
        purchasedTotal = purchased.sumOf { it.price },
        purchasedCount = purchased.size,
        spentThisMonth = purchased.filter { d -> purchaseDate(d)?.let { it.year == today.year && it.month == today.month } == true }
            .sumOf { it.price },
        spentThisYear = purchased.filter { d -> purchaseDate(d)?.year == today.year }.sumOf { it.price },
        averagePrice = if (pending.isEmpty()) 0.0 else pendingTotal / pending.size,
        byCategory = byCategory,
        byPriority = Priority.entries.associateWith { p -> pending.filter { it.priority == p }.sumOf { it.price } },
        upcoming = pending.filter { it.targetDate != null && it.targetDate >= todayStart }
            .sortedBy { it.targetDate }
            .take(5),
        atTargetPrice = pending.filter { it.isAtTargetPrice },
    )
}
