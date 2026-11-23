package com.sbdev.example.mywishlist

import com.sbdev.example.mywishlist.domain.model.DeletedItem
import com.sbdev.example.mywishlist.domain.model.PricePoint
import com.sbdev.example.mywishlist.domain.model.WishItem
import com.sbdev.example.mywishlist.domain.pricecheck.PriceChange
import com.sbdev.example.mywishlist.domain.repository.WishItemRepository
import com.sbdev.example.mywishlist.domain.url.LinkIdentity
import kotlinx.coroutines.flow.Flow

/** Base for test fakes: every member fails unless a test overrides the ones it needs. */
open class StubWishItemRepository : WishItemRepository {
    override fun observeItems(listId: Long): Flow<List<WishItem>> = unused()
    override fun observeAllItems(): Flow<List<WishItem>> = unused()
    override fun observeItem(id: Long): Flow<WishItem?> = unused()
    override suspend fun getItem(id: Long): WishItem? = unused()
    override suspend fun upsert(item: WishItem): Long = unused()
    override suspend fun delete(id: Long): DeletedItem? = unused()
    override suspend fun restore(deleted: DeletedItem): Unit = unused()
    override suspend fun setPurchased(id: Long, purchased: Boolean): Unit = unused()
    override suspend fun moveToList(id: Long, listId: Long): Unit = unused()
    override fun observePriceHistory(itemId: Long): Flow<List<PricePoint>> = unused()
    override suspend fun updateLinkIdentity(id: Long, expectedLink: String, identity: LinkIdentity): Boolean = unused()
    override suspend fun itemsNeedingLinkResolution(includeUnresolvedShortHashes: Boolean): List<Long> = unused()
    override suspend fun itemsDueForPriceCheck(checkedBefore: Long, limit: Int): List<WishItem> = unused()
    override suspend fun recordPriceCheck(id: Long, newPrice: Double?, checkedAt: Long): PriceChange = unused()
    override suspend fun findByProductHash(productHash: String): List<WishItem> = unused()
    override suspend fun markDropSeen(id: Long): Unit = unused()
    override suspend fun dismissDropAlert(id: Long): Unit = unused()
    override suspend fun restoreDropAlert(id: Long): Unit = unused()

    private fun unused(): Nothing = error("Not used by this test")
}
