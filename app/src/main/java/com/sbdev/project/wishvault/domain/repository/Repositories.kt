package com.sbdev.project.wishvault.domain.repository

import com.sbdev.project.wishvault.domain.pricecheck.StockSeen
import com.sbdev.project.wishvault.product.price.PriceChange
import android.net.Uri
import com.sbdev.project.wishvault.domain.model.AppSettings
import com.sbdev.project.wishvault.domain.model.Category
import com.sbdev.project.wishvault.domain.model.DeletedItem
import com.sbdev.project.wishvault.domain.model.PricePoint
import com.sbdev.project.wishvault.domain.model.SortOrder
import com.sbdev.project.wishvault.domain.model.ThemeMode
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.domain.model.Wishlist
import com.sbdev.project.wishvault.domain.model.WishlistSummary
import com.sbdev.project.wishvault.domain.url.LinkIdentity
import kotlinx.coroutines.flow.Flow

interface WishItemRepository {
    fun observeItems(listId: Long): Flow<List<WishItem>>
    fun observeAllItems(): Flow<List<WishItem>>
    fun observeItem(id: Long): Flow<WishItem?>
    suspend fun getItem(id: Long): WishItem?

    /** Inserts or updates; records a price-history entry when the price is new or changed. Returns the id. */
    suspend fun upsert(item: WishItem): Long
    suspend fun delete(id: Long): DeletedItem?
    suspend fun restore(deleted: DeletedItem)
    suspend fun setPurchased(id: Long, purchased: Boolean)
    suspend fun moveToList(id: Long, listId: Long)

    fun observePriceHistory(itemId: Long): Flow<List<PricePoint>>

    /**
     * Stores a resolved product identity, but only if the item's link is still [expectedLink]
     * (so a result for an edited link is discarded). Returns whether it was stored.
     */
    suspend fun updateLinkIdentity(id: Long, expectedLink: String, identity: LinkIdentity): Boolean

    /**
     * Ids of items whose short link still needs resolving. With [includeUnresolvedShortHashes],
     * also items that only got a hash of the short link itself (e.g. migrated before resolution
     * existed).
     */
    suspend fun itemsNeedingLinkResolution(includeUnresolvedShortHashes: Boolean): List<Long>

    /** Unpurchased items with a product link that weren't price-checked since [checkedBefore], oldest first. */
    /** @param onlyServerBlocked only items the server can't check itself (see `server_check_blocked`). */
    suspend fun itemsDueForPriceCheck(checkedBefore: Long, limit: Int, onlyServerBlocked: Boolean = false): List<WishItem>

    /**
     * Applies a price check: on a change the price, previous price and history are updated; a drop
     * raises an unread alert, a rise clears it. [newPrice] null means the price couldn't be read.
     */
    suspend fun recordPriceCheck(id: Long, newPrice: Double?, checkedAt: Long): PriceChange

    /** Applies what a price check saw of the product's stock (see `StockRules`). */
    suspend fun recordStock(id: Long, seen: StockSeen, checkedAt: Long)

    /** Items whose link identifies the same product (see `ProductUrlNormalizer`). */
    suspend fun findByProductHash(productHash: String): List<WishItem>

    /** The user has seen the current price drop (opened the deal or the item). */
    suspend fun markDropSeen(id: Long)

    /** Hide the current price-drop alert; [restoreDropAlert] undoes it. */
    suspend fun dismissDropAlert(id: Long)
    suspend fun restoreDropAlert(id: Long)
}

interface CategoryRepository {
    fun observeCategories(): Flow<List<Category>>
    fun observeItemCounts(): Flow<Map<Long, Int>>
    suspend fun upsert(category: Category): Long

    /** Deletes [category], moving its items to [reassignToId]. */
    suspend fun delete(category: Category, reassignToId: Long)
}

interface WishlistRepository {
    fun observeLists(): Flow<List<WishlistSummary>>
    fun observeList(id: Long): Flow<Wishlist?>
    suspend fun upsert(list: Wishlist): Long

    /** Deletes the list and all its items. The default list cannot be deleted. */
    suspend fun delete(id: Long)
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setDynamicColor(enabled: Boolean)
    suspend fun setCurrency(code: String)
    suspend fun setSelectedList(id: Long)
    suspend fun setSortOrder(order: SortOrder)
    suspend fun setGridLayout(enabled: Boolean)
}

interface BackupRepository {
    suspend fun exportJson(target: Uri): Result<Int>
    suspend fun importJson(source: Uri): Result<Int>
    suspend fun exportCsv(target: Uri): Result<Int>
}
