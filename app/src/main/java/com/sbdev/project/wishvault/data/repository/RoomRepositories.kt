package com.sbdev.project.wishvault.data.repository

import com.sbdev.project.wishvault.domain.model.StockStatus
import com.sbdev.project.wishvault.domain.pricecheck.StockRules
import com.sbdev.project.wishvault.domain.pricecheck.StockSeen
import com.sbdev.project.wishvault.product.price.PriceChange
import com.sbdev.project.wishvault.product.price.PriceCheckRules
import com.sbdev.project.wishvault.product.url.ProductUrlNormalizer
import androidx.room.withTransaction
import com.sbdev.project.wishvault.data.local.PendingDeletionEntity
import com.sbdev.project.wishvault.data.local.PriceHistoryEntity
import com.sbdev.project.wishvault.data.local.SyncEntityType
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import com.sbdev.project.wishvault.data.local.newSyncId
import com.sbdev.project.wishvault.data.mapper.toDomain
import com.sbdev.project.wishvault.data.mapper.toEntity
import com.sbdev.project.wishvault.domain.model.Category
import com.sbdev.project.wishvault.domain.model.DeletedItem
import com.sbdev.project.wishvault.domain.model.InvalidItemException
import com.sbdev.project.wishvault.domain.model.PricePoint
import com.sbdev.project.wishvault.domain.model.SyncStatus
import com.sbdev.project.wishvault.domain.url.LinkIdentity
import com.sbdev.project.wishvault.domain.url.LinkResolutionScheduler
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.domain.model.Wishlist
import com.sbdev.project.wishvault.domain.model.WishlistSummary
import com.sbdev.project.wishvault.domain.model.Totals
import com.sbdev.project.wishvault.domain.repository.CategoryRepository
import com.sbdev.project.wishvault.domain.repository.WishItemRepository
import com.sbdev.project.wishvault.domain.repository.WishlistRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomWishItemRepository @Inject constructor(
    private val db: WishlistDatabase,
    private val clock: Clock,
    private val linkResolution: LinkResolutionScheduler,
) : WishItemRepository {

    private val itemDao = db.itemDao
    private val historyDao = db.priceHistoryDao

    override fun observeItems(listId: Long): Flow<List<WishItem>> =
        itemDao.observeByList(listId).map { rows -> rows.map { it.toDomain() } }

    override fun observeAllItems(): Flow<List<WishItem>> =
        itemDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override fun observeItem(id: Long): Flow<WishItem?> = itemDao.observe(id).map { it?.toDomain() }

    override suspend fun getItem(id: Long): WishItem? = itemDao.get(id)?.toDomain()

    override suspend fun upsert(item: WishItem): Long {
        if (item.name.isBlank()) throw InvalidItemException("Name can't be empty")
        if (item.price < 0) throw InvalidItemException("Price can't be negative")

        val now = clock.now()
        val savedId = db.withTransaction {
            val existing = item.id.takeIf { it > 0 }?.let { itemDao.getEntity(it) }
            if (existing == null) {
                val identity = LinkIdentity.of(item.link)
                val new = item.copy(
                    id = 0,
                    createdAt = now,
                    updatedAt = now,
                    priceUpdatedAt = now,
                    initialPrice = item.price,
                    previousPrice = null,
                    normalizedUrl = identity.normalizedUrl,
                    productHash = identity.productHash,
                    syncStatus = SyncStatus.PENDING,
                )
                val id = itemDao.insert(new.toEntity(newSyncId()))
                historyDao.insert(PriceHistoryEntity(itemId = id, price = item.price, recordedAt = now))
                id
            } else {
                val identity = if (existing.link != item.link || existing.normalizedUrl == null) {
                    LinkIdentity.of(item.link)
                } else {
                    LinkIdentity(existing.normalizedUrl, existing.productHash)
                }
                val updated = item.copy(
                    createdAt = existing.createdAt,
                    updatedAt = now,
                    initialPrice = existing.initialPrice,
                    previousPrice = if (existing.price != item.price) existing.price else existing.previousPrice,
                    // A price the user typed wins over the checks' until then; otherwise keep theirs.
                    priceUpdatedAt = if (existing.price != item.price) now else existing.priceUpdatedAt,
                    currency = item.currency ?: existing.currency,
                    normalizedUrl = identity.normalizedUrl,
                    productHash = identity.productHash,
                    // Owned by background price checks; never overwrite them from a possibly stale copy.
                    hasUnreadDrop = existing.hasUnreadDrop,
                    isAlertDismissed = existing.isAlertDismissed,
                    lastCheckedAt = existing.lastCheckedAt,
                    // Stock belongs to the product the link points at: a new link starts unknown.
                    stockStatus = if (existing.link != item.link) null else StockStatus.fromName(existing.stockStatus),
                    goneSince = if (existing.link != item.link) null else existing.goneSince,
                    syncStatus = SyncStatus.PENDING,
                )
                itemDao.update(updated.toEntity(existing.uuid))
                if (existing.price != item.price) {
                    historyDao.insert(PriceHistoryEntity(itemId = item.id, price = item.price, recordedAt = now))
                }
                item.id
            }
        }
        scheduleResolutionIfPending(savedId)
        return savedId
    }

    override suspend fun delete(id: Long): DeletedItem? = db.withTransaction {
        val row = itemDao.get(id) ?: return@withTransaction null
        val history = historyDao.get(id).map { it.toDomain() }
        itemDao.delete(id) // price history is removed by the FK cascade
        db.syncDao.addDeletions(listOf(PendingDeletionEntity(SyncEntityType.ITEM.name, row.item.uuid, clock.now())))
        DeletedItem(row.toDomain(), history)
    }

    /**
     * Undo of [delete]. The item comes back under a new server ID: the old one may already be
     * deleted on the server, and a tombstone there is final.
     */
    override suspend fun restore(deleted: DeletedItem) {
        val id = db.withTransaction {
            val restored = deleted.item.copy(updatedAt = clock.now(), syncStatus = SyncStatus.PENDING)
            val id = itemDao.insert(restored.toEntity(newSyncId()))
            historyDao.insertAll(deleted.history.map { it.copy(id = 0, itemId = id).toEntity() })
            id
        }
        scheduleResolutionIfPending(id)
    }

    override suspend fun updateLinkIdentity(id: Long, expectedLink: String, identity: LinkIdentity): Boolean =
        itemDao.updateLinkIdentity(id, expectedLink, identity.normalizedUrl, identity.productHash, clock.now()) > 0

    override suspend fun itemsNeedingLinkResolution(includeUnresolvedShortHashes: Boolean): List<Long> =
        itemDao.getLinks().filter { row ->
            ProductUrlNormalizer.isShortLink(row.link) && (
                row.normalizedUrl == null ||
                    (includeUnresolvedShortHashes && ProductUrlNormalizer.isShortLink(row.normalizedUrl))
                )
        }.map { it.id }

    override suspend fun itemsDueForPriceCheck(checkedBefore: Long, limit: Int, onlyServerBlocked: Boolean): List<WishItem> =
        itemDao.getDueForPriceCheck(checkedBefore, limit, onlyServerBlocked).map { it.toDomain() }

    override suspend fun recordPriceCheck(id: Long, newPrice: Double?, checkedAt: Long): PriceChange =
        db.withTransaction {
            val entity = itemDao.getEntity(id) ?: return@withTransaction PriceChange.NOT_FOUND
            val change = PriceCheckRules.evaluate(entity.price, newPrice)
            when (change) {
                PriceChange.NOT_FOUND, PriceChange.UNCHANGED -> itemDao.setLastChecked(id, checkedAt)
                PriceChange.DROPPED, PriceChange.INCREASED -> {
                    val dropped = change == PriceChange.DROPPED
                    itemDao.update(
                        entity.copy(
                            price = newPrice!!,
                            previousPrice = entity.price,
                            lastCheckedAt = checkedAt,
                            // Only the price fields' time: the user's fields keep their own, so an
                            // edit on another device made before this check still wins them.
                            priceUpdatedAt = maxOf(entity.priceUpdatedAt, checkedAt),
                            // A new drop is unread and shows again even if an earlier one was dismissed;
                            // a rise makes any unread drop alert stale.
                            hasUnreadDrop = dropped,
                            isAlertDismissed = if (dropped) false else entity.isAlertDismissed,
                            syncStatus = SyncStatus.PENDING.name,
                        )
                    )
                    historyDao.insert(PriceHistoryEntity(itemId = id, price = newPrice, recordedAt = checkedAt))
                }
            }
            change
        }

    override suspend fun recordStock(id: Long, seen: StockSeen, checkedAt: Long) = db.withTransaction {
        val entity = itemDao.getEntity(id) ?: return@withTransaction
        val (status, goneSince) = StockRules.next(StockStatus.fromName(entity.stockStatus), entity.goneSince, seen, checkedAt)
        if (status?.name != entity.stockStatus || goneSince != entity.goneSince) itemDao.setStock(id, status?.name, goneSince)
    }

    override suspend fun findByProductHash(productHash: String): List<WishItem> =
        itemDao.getByProductHash(productHash).map { it.toDomain() }

    override suspend fun markDropSeen(id: Long) = itemDao.markDropSeen(id)

    override suspend fun dismissDropAlert(id: Long) = itemDao.setAlertDismissed(id, true)

    override suspend fun restoreDropAlert(id: Long) = itemDao.setAlertDismissed(id, false)

    private suspend fun scheduleResolutionIfPending(id: Long) {
        val entity = itemDao.getEntity(id) ?: return
        if (entity.normalizedUrl == null && ProductUrlNormalizer.isShortLink(entity.link)) linkResolution.schedule(id)
    }

    override suspend fun setPurchased(id: Long, purchased: Boolean) {
        val now = clock.now()
        itemDao.setPurchased(id, purchased, if (purchased) now else null, now)
    }

    override suspend fun moveToList(id: Long, listId: Long) {
        itemDao.moveToList(id, listId, clock.now())
    }

    override fun observePriceHistory(itemId: Long): Flow<List<PricePoint>> =
        historyDao.observe(itemId).map { rows -> rows.map { it.toDomain() } }
}

@Singleton
class RoomCategoryRepository @Inject constructor(
    private val db: WishlistDatabase,
    private val clock: Clock,
) : CategoryRepository {

    override fun observeCategories(): Flow<List<Category>> =
        db.categoryDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override fun observeItemCounts(): Flow<Map<Long, Int>> =
        db.categoryDao.observeCounts().map { rows -> rows.associate { it.categoryId to it.count } }

    override suspend fun upsert(category: Category): Long {
        require(category.name.isNotBlank()) { "Category name can't be empty" }
        val trimmed = category.copy(name = category.name.trim())
        val now = clock.now()
        return db.withTransaction {
            val existing = category.id.takeIf { it > 0 }?.let { db.categoryDao.getEntity(it) }
            if (existing == null) {
                db.categoryDao.insert(trimmed.copy(id = 0).toEntity(newSyncId(), createdAt = now, updatedAt = now))
            } else {
                db.categoryDao.update(trimmed.toEntity(existing.uuid, createdAt = existing.createdAt, updatedAt = now))
                category.id
            }
        }
    }

    override suspend fun delete(category: Category, reassignToId: Long) {
        require(category.id != reassignToId) { "Can't move items into the category being deleted" }
        val now = clock.now()
        db.withTransaction {
            val existing = db.categoryDao.getEntity(category.id) ?: return@withTransaction
            db.itemDao.reassignCategory(category.id, reassignToId, now)
            db.categoryDao.delete(category.id)
            db.syncDao.addDeletions(listOf(PendingDeletionEntity(SyncEntityType.CATEGORY.name, existing.uuid, now)))
        }
    }
}

@Singleton
class RoomWishlistRepository @Inject constructor(
    private val db: WishlistDatabase,
    private val clock: Clock,
) : WishlistRepository {

    override fun observeLists(): Flow<List<WishlistSummary>> =
        combine(db.wishlistDao.observeSummaries(), db.wishlistDao.observePendingTotals()) { rows, totals ->
            val byList = totals.groupBy { it.listId }
                .mapValues { (_, list) -> Totals(list.associate { it.currency to it.total }) }
            rows.map { it.toDomain(byList[it.list.id] ?: Totals.Zero) }
        }

    override fun observeList(id: Long): Flow<Wishlist?> = db.wishlistDao.observe(id).map { it?.toDomain() }

    override suspend fun upsert(list: Wishlist): Long {
        require(list.name.isNotBlank()) { "List name can't be empty" }
        val trimmed = list.copy(name = list.name.trim())
        val now = clock.now()
        return db.withTransaction {
            val existing = list.id.takeIf { it > 0 }?.let { db.wishlistDao.getEntity(it) }
            if (existing == null) {
                val index = db.wishlistDao.nextSortIndex()
                db.wishlistDao.insert(trimmed.copy(id = 0, sortIndex = index).toEntity(newSyncId(), updatedAt = now))
            } else {
                db.wishlistDao.update(trimmed.copy(createdAt = existing.createdAt).toEntity(existing.uuid, updatedAt = now))
                list.id
            }
        }
    }

    /** Deletes the list and its items; each delete is recorded for upload. */
    override suspend fun delete(id: Long) {
        require(id != Wishlist.DEFAULT_ID) { "The default list can't be deleted" }
        val now = clock.now()
        db.withTransaction {
            val existing = db.wishlistDao.getEntity(id) ?: return@withTransaction
            val deletions = db.itemDao.getUuidsByList(id).map { PendingDeletionEntity(SyncEntityType.ITEM.name, it, now) } +
                PendingDeletionEntity(SyncEntityType.LIST.name, existing.uuid, now)
            db.itemDao.deleteByList(id)
            db.wishlistDao.delete(id)
            db.syncDao.addDeletions(deletions)
        }
    }
}

/** Indirection over the system clock so repositories are testable. */
fun interface Clock {
    fun now(): Long
}
