package com.sbdev.example.mywishlist.domain.model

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
    val pendingTotal: Double,
)

data class WishItem(
    val id: Long = 0,
    val listId: Long = Wishlist.DEFAULT_ID,
    val name: String,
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
) {
    val isAtTargetPrice: Boolean get() = targetPrice != null && price <= targetPrice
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
) {
    val hasFilters: Boolean get() = search.isNotBlank() || categoryIds.isNotEmpty()
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val currencyCode: String = "INR",
    val selectedListId: Long = Wishlist.DEFAULT_ID,
    val sortOrder: SortOrder = SortOrder.NEWEST,
)

class InvalidItemException(message: String) : Exception(message)
