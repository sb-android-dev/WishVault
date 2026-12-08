package com.sbdev.project.wishvault.domain

import com.sbdev.project.wishvault.domain.model.Category
import com.sbdev.project.wishvault.domain.model.Priority
import com.sbdev.project.wishvault.domain.model.Totals
import com.sbdev.project.wishvault.domain.model.WishItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** [share]: of the pending total in the app currency (the bars can't mix currencies). */
data class CategoryTotal(val category: Category, val total: Totals, val count: Int, val share: Float)

/** Totals are per currency; bar lengths compare amounts in the app currency only. */
data class WishlistStats(
    val pendingTotal: Totals,
    val pendingCount: Int,
    val purchasedTotal: Totals,
    val purchasedCount: Int,
    val spentThisMonth: Totals,
    val spentThisYear: Totals,
    /** The average pending price in each currency. */
    val averagePrice: Totals,
    val byCategory: List<CategoryTotal>,
    val byPriority: Map<Priority, Totals>,
    val upcoming: List<WishItem>,
    val atTargetPrice: List<WishItem>,
)

fun computeStats(
    items: List<WishItem>,
    today: LocalDate,
    appCurrency: String,
    zone: ZoneId = ZoneId.systemDefault(),
): WishlistStats {
    val pending = items.filterNot { it.isPurchased }
    val purchased = items.filter { it.isPurchased }
    val pendingTotal = Totals.of(pending)
    val pendingInApp = pendingTotal.amountIn(appCurrency)

    fun purchaseDate(item: WishItem) = item.purchasedAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }

    val byCategory = pending.groupBy { it.category.id }
        .map { (_, group) ->
            val total = Totals.of(group)
            CategoryTotal(
                category = group.first().category,
                total = total,
                count = group.size,
                share = if (pendingInApp > 0) (total.amountIn(appCurrency) / pendingInApp).toFloat() else 0f,
            )
        }
        .sortedWith(compareByDescending<CategoryTotal> { it.total.amountIn(appCurrency) }.thenByDescending { it.count })

    val todayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()

    return WishlistStats(
        pendingTotal = pendingTotal,
        pendingCount = pending.size,
        purchasedTotal = Totals.of(purchased),
        purchasedCount = purchased.size,
        spentThisMonth = Totals.of(purchased.filter { d -> purchaseDate(d)?.let { it.year == today.year && it.month == today.month } == true }),
        spentThisYear = Totals.of(purchased.filter { d -> purchaseDate(d)?.year == today.year }),
        // Keyed by the resolved code: averages, unlike sums, can't be merged afterwards.
        averagePrice = Totals(pending.groupBy<WishItem, String?> { it.currency ?: appCurrency }.mapValues { (_, group) -> group.sumOf { it.price } / group.size }),
        byCategory = byCategory,
        byPriority = Priority.entries.associateWith { p -> Totals.of(pending.filter { it.priority == p }) },
        upcoming = pending.filter { it.targetDate != null && it.targetDate >= todayStart }
            .sortedBy { it.targetDate }
            .take(5),
        atTargetPrice = pending.filter { it.isAtTargetPrice },
    )
}
