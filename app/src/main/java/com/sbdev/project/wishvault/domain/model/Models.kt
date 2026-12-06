package com.sbdev.project.wishvault.domain.model

enum class Priority(val value: Int) {
    LOW(0), MEDIUM(1), HIGH(2);

    companion object {
        fun from(value: Int): Priority = entries.firstOrNull { it.value == value } ?: MEDIUM
    }
}

data class Category(
    val id: Long = 0,
    val name: String,
    /** ARGB color int. */
    val color: Int,
    /** Key into the app's icon set; see `CategoryIcons`. */
    val iconKey: String,
)

data class Wishlist(
    val id: Long = 0,
    val name: String,
    val emoji: String = DEFAULT_EMOJI,
    val createdAt: Long = System.currentTimeMillis(),
    val sortIndex: Int = 0,
) {
    companion object {
        const val DEFAULT_ID = 1L
        const val DEFAULT_EMOJI = "🎁"
    }
}

data class WishlistSummary(
    val wishlist: Wishlist,
    val pendingCount: Int,
    val pendingTotal: Totals,
)

/** Whether an item's product can be bought, as the price checks found. */
enum class StockStatus {
    IN_STOCK,
    OUT_OF_STOCK,

    /** The link is dead (confirmed by two checks a day apart): no longer checked until it changes. */
    GONE;

    companion object {
        fun fromName(name: String?): StockStatus? = entries.firstOrNull { it.name == name }
    }
}

/** Cloud-sync state of a local record (Phase 3). Any local change makes a record [PENDING]. */
enum class SyncStatus {
    PENDING, SYNCED;

    companion object {
        fun fromName(name: String?): SyncStatus = entries.firstOrNull { it.name == name } ?: PENDING
    }
}

data class WishItem(
    val id: Long = 0,
    val listId: Long = Wishlist.DEFAULT_ID,
    val name: String,
    /** Current price (stored in the legacy `item_price` column). */
    val price: Double,
    val category: Category,
    val note: String = "",
    val link: String = "",
    val priority: Priority = Priority.MEDIUM,
    val isPurchased: Boolean = false,
    val purchasedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    /** Epoch millis of the target day (local midnight), or null. */
    val targetDate: Long? = null,
    val targetPrice: Double? = null,
    /** Remote URL or local `file://` / `content://` URI. */
    val imageUrl: String? = null,
    /** Price when the item was added. */
    val initialPrice: Double = price,
    /** Price before the most recent change, or null if it never changed. */
    val previousPrice: Double? = null,
    /** ISO 4217 code the prices are in; null means "the app's currency setting". */
    val currency: String? = null,
    /** Cleaned product link (see `ProductUrlNormalizer`); null until computed or resolved. */
    val normalizedUrl: String? = null,
    /** SHA-256 product identity used for deduplication; null until computed or resolved. */
    val productHash: String? = null,
    /** A tracked price drop the user hasn't looked at yet. */
    val hasUnreadDrop: Boolean = false,
    /** The user dismissed the current price-drop alert. */
    val isAlertDismissed: Boolean = false,
    /** Last automated price check, or null if never checked. */
    val lastCheckedAt: Long? = null,
    /** Whether the product can be bought, as the price checks last found; null: not known. */
    val stockStatus: StockStatus? = null,
    /** First of the dead-link reads not yet confirmed (see `StockRules`); null: none. */
    val goneSince: Long? = null,
    /** Edit time of the price fields; [updatedAt] covers the rest (they sync apart). */
    val priceUpdatedAt: Long = updatedAt,
    val syncStatus: SyncStatus = SyncStatus.PENDING,
) {
    val isAtTargetPrice: Boolean get() = targetPrice != null && price <= targetPrice

    /** Amount saved since the previous price, or null if the price didn't drop. */
    val priceDrop: Double? get() = previousPrice?.let { it - price }?.takeIf { it > 0.005 }

    /** Whole-percent drop from the previous price (at least 1 for any real drop), or null. */
    val priceDropPercent: Int?
        get() {
            val previous = previousPrice ?: return null
            val drop = priceDrop ?: return null
            return ((drop / previous) * 100).toInt().coerceAtLeast(1)
        }

    /** Show this item in the price-drop alert card. */
    val hasActiveDropAlert: Boolean
        get() = !isPurchased && hasUnreadDrop && !isAlertDismissed && priceDrop != null
}

data class PricePoint(
    val id: Long = 0,
    val itemId: Long,
    val price: Double,
    val recordedAt: Long,
)

/** Everything needed to undo a delete, including price history lost to the cascade. */
data class DeletedItem(val item: WishItem, val history: List<PricePoint>)

enum class StatusFilter { ACTIVE, PURCHASED, ALL }

enum class SortOrder {
    NEWEST, OLDEST, PRICE_LOW_HIGH, PRICE_HIGH_LOW, PRIORITY, NAME, TARGET_DATE;

    companion object {
        fun fromName(name: String?): SortOrder = entries.firstOrNull { it.name == name } ?: NEWEST
    }
}

data class ItemQuery(
    val search: String = "",
    val categoryIds: Set<Long> = emptySet(),
    val status: StatusFilter = StatusFilter.ACTIVE,
    val sort: SortOrder = SortOrder.NEWEST,
    /** [com.sbdev.project.wishvault.domain.StoreInfo.key]s to show; empty = all stores. */
    val storeKeys: Set<String> = emptySet(),
) {
    val hasFilters: Boolean get() = search.isNotBlank() || categoryIds.isNotEmpty() || storeKeys.isNotEmpty()
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val currencyCode: String = "INR",
    val selectedListId: Long = Wishlist.DEFAULT_ID,
    val sortOrder: SortOrder = SortOrder.NEWEST,
    /** Show Home as a two-column grid instead of a list. */
    val gridLayout: Boolean = false,
)

class InvalidItemException(message: String) : Exception(message)
