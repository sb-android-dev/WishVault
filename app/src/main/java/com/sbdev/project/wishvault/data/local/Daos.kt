package com.sbdev.project.wishvault.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface WishItemDao {

    @Transaction
    @Query("SELECT * FROM wish_list_items WHERE list_id = :listId")
    fun observeByList(listId: Long): Flow<List<WishItemWithCategory>>

    @Transaction
    @Query("SELECT * FROM wish_list_items")
    fun observeAll(): Flow<List<WishItemWithCategory>>

    @Transaction
    @Query("SELECT * FROM wish_list_items")
    suspend fun getAll(): List<WishItemWithCategory>

    @Transaction
    @Query("SELECT * FROM wish_list_items WHERE id = :id")
    fun observe(id: Long): Flow<WishItemWithCategory?>

    @Transaction
    @Query("SELECT * FROM wish_list_items WHERE id = :id")
    suspend fun get(id: Long): WishItemWithCategory?

    @Query("SELECT * FROM wish_list_items WHERE id = :id")
    suspend fun getEntity(id: Long): WishItemEntity?

    @Query("SELECT uuid FROM wish_list_items WHERE list_id = :listId")
    suspend fun getUuidsByList(listId: Long): List<String>

    @Query("SELECT * FROM wish_list_items WHERE is_purchased = 0 AND target_date IS NOT NULL")
    suspend fun getPendingWithTargetDate(): List<WishItemEntity>

    @Insert
    suspend fun insert(item: WishItemEntity): Long

    @Insert
    suspend fun insertAll(items: List<WishItemEntity>)

    @Update
    suspend fun update(item: WishItemEntity)

    @Query("DELETE FROM wish_list_items WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM wish_list_items WHERE list_id = :listId")
    suspend fun deleteByList(listId: Long)

    @Query("DELETE FROM wish_list_items")
    suspend fun deleteAll()

    @Query("UPDATE wish_list_items SET is_purchased = :purchased, purchased_at = :purchasedAt, updated_at = :now, sync_status = 'PENDING' WHERE id = :id")
    suspend fun setPurchased(id: Long, purchased: Boolean, purchasedAt: Long?, now: Long)

    @Query("UPDATE wish_list_items SET list_id = :listId, updated_at = :now, sync_status = 'PENDING' WHERE id = :id")
    suspend fun moveToList(id: Long, listId: Long, now: Long)

    @Query(
        "UPDATE wish_list_items SET normalized_url = :normalizedUrl, product_hash = :productHash, " +
            "updated_at = :now, sync_status = 'PENDING' WHERE id = :id AND item_link = :expectedLink"
    )
    suspend fun updateLinkIdentity(id: Long, expectedLink: String, normalizedUrl: String?, productHash: String?, now: Long): Int

    @Transaction
    @Query(
        "SELECT * FROM wish_list_items WHERE is_purchased = 0 AND normalized_url IS NOT NULL " +
            "AND (last_checked_at IS NULL OR last_checked_at < :checkedBefore) " +
            "AND (:onlyServerBlocked = 0 OR server_check_blocked = 1) " +
            "AND (stock_status IS NULL OR stock_status != 'GONE') " +
            "ORDER BY CASE WHEN last_checked_at IS NULL THEN 0 ELSE 1 END, last_checked_at ASC LIMIT :limit"
    )
    suspend fun getDueForPriceCheck(checkedBefore: Long, limit: Int, onlyServerBlocked: Boolean): List<WishItemWithCategory>

    /** Stock bookkeeping from a price check: not a user edit, so the sync status stays. */
    @Query("UPDATE wish_list_items SET stock_status = :status, gone_since = :goneSince WHERE id = :id")
    suspend fun setStock(id: Long, status: String?, goneSince: Long?)

    @Transaction
    @Query("SELECT * FROM wish_list_items WHERE product_hash = :productHash")
    suspend fun getByProductHash(productHash: String): List<WishItemWithCategory>

    @Query("UPDATE wish_list_items SET has_unread_drop = 0, sync_status = 'PENDING' WHERE id = :id AND has_unread_drop = 1")
    suspend fun markDropSeen(id: Long)

    @Query("UPDATE wish_list_items SET is_alert_dismissed = :dismissed, sync_status = 'PENDING' WHERE id = :id")
    suspend fun setAlertDismissed(id: Long, dismissed: Boolean)

    @Query("UPDATE wish_list_items SET last_checked_at = :checkedAt WHERE id = :id")
    suspend fun setLastChecked(id: Long, checkedAt: Long)

    @Query("SELECT id, item_link AS link, normalized_url AS normalizedUrl FROM wish_list_items WHERE item_link != ''")
    suspend fun getLinks(): List<ItemLinkRow>

    @Query("UPDATE wish_list_items SET item_category = :toId, updated_at = :now, sync_status = 'PENDING' WHERE item_category = :fromId")
    suspend fun reassignCategory(fromId: Long, toId: Long, now: Long)

    // --- Sync ---

    @Query(
        "SELECT i.*, l.uuid AS list_uuid, c.uuid AS category_uuid FROM wish_list_items i " +
            "LEFT JOIN wishlists l ON l.id = i.list_id LEFT JOIN category_items c ON c.id = i.item_category " +
            "WHERE i.sync_status = 'PENDING' ORDER BY i.id"
    )
    suspend fun getPendingForUpload(): List<PendingItemRow>

    @Query("SELECT * FROM wish_list_items WHERE uuid = :uuid")
    suspend fun getByUuid(uuid: String): WishItemEntity?

    @Query("SELECT id FROM wish_list_items WHERE uuid IN (:uuids)")
    suspend fun getIdsByUuids(uuids: List<String>): List<Long>

    /** Marks an uploaded item synced unless it was edited after [updatedAt] was read. */
    @Query(
        "UPDATE wish_list_items SET sync_status = 'SYNCED' " +
            "WHERE id = :id AND updated_at = :updatedAt AND price_updated_at = :priceUpdatedAt"
    )
    suspend fun markSynced(id: Long, updatedAt: Long, priceUpdatedAt: Long)

    @Query("SELECT * FROM wish_list_items WHERE sync_status = 'PENDING' ORDER BY id")
    suspend fun getPending(): List<WishItemEntity>

    @Query("UPDATE wish_list_items SET uuid = :uuid WHERE id = :id")
    suspend fun setUuid(id: Long, uuid: String)

    /** Items whose photo is stored only on this phone (picked or taken in the app). */
    @Query("SELECT COUNT(*) FROM wish_list_items WHERE image_url LIKE 'file:%' OR image_url LIKE 'content:%'")
    suspend fun countLocalPhotos(): Int

    /** A price drop reported by the server (push): not marked for upload, the server has it. */
    @Query(
        "UPDATE wish_list_items SET item_price = :newPrice, previous_price = :previousPrice, has_unread_drop = 1, " +
            "is_alert_dismissed = 0, last_checked_at = :checkedAt, " +
            "price_updated_at = MAX(price_updated_at, :checkedAt) WHERE id = :id"
    )
    suspend fun applyPushedDrop(id: Long, newPrice: Double, previousPrice: Double, checkedAt: Long)

    /** Moves items without marking them for upload (the server already has the move). */
    @Query("UPDATE wish_list_items SET item_category = :toId WHERE item_category = :fromId")
    suspend fun moveCategoryLocally(fromId: Long, toId: Long)
}

@Dao
interface PriceHistoryDao {
    @Query("SELECT * FROM price_history WHERE item_id = :itemId ORDER BY recorded_at ASC, id ASC")
    fun observe(itemId: Long): Flow<List<PriceHistoryEntity>>

    @Query("SELECT * FROM price_history WHERE item_id = :itemId ORDER BY recorded_at ASC, id ASC")
    suspend fun get(itemId: Long): List<PriceHistoryEntity>

    @Query("SELECT * FROM price_history")
    suspend fun getAll(): List<PriceHistoryEntity>

    @Insert
    suspend fun insert(entry: PriceHistoryEntity)

    @Insert
    suspend fun insertAll(entries: List<PriceHistoryEntity>)

    @Query("DELETE FROM price_history")
    suspend fun deleteAll()

    @Query("DELETE FROM price_history WHERE item_id = :itemId")
    suspend fun deleteForItem(itemId: Long)
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM category_items ORDER BY id ASC")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM category_items ORDER BY id ASC")
    suspend fun getAll(): List<CategoryEntity>

    @Query("SELECT item_category AS category_id, COUNT(*) AS count FROM wish_list_items GROUP BY item_category")
    fun observeCounts(): Flow<List<CategoryCountRow>>

    @Query("SELECT * FROM category_items WHERE id = :id")
    suspend fun getEntity(id: Long): CategoryEntity?

    @Insert
    suspend fun insert(category: CategoryEntity): Long

    @Update
    suspend fun update(category: CategoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(categories: List<CategoryEntity>)

    @Query("DELETE FROM category_items WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM category_items")
    suspend fun deleteAll()

    // --- Sync ---

    @Query("SELECT * FROM category_items WHERE sync_status = 'PENDING' ORDER BY id")
    suspend fun getPending(): List<CategoryEntity>

    @Query("SELECT * FROM category_items WHERE uuid = :uuid")
    suspend fun getByUuid(uuid: String): CategoryEntity?

    @Query("SELECT id FROM category_items WHERE id != :excludeId ORDER BY id LIMIT 1")
    suspend fun firstIdOtherThan(excludeId: Long): Long?

    @Query("UPDATE category_items SET sync_status = 'SYNCED' WHERE id = :id AND updated_at = :updatedAt")
    suspend fun markSynced(id: Long, updatedAt: Long)

    @Query("UPDATE category_items SET uuid = :uuid WHERE id = :id")
    suspend fun setUuid(id: Long, uuid: String)
}

@Dao
interface WishlistDao {
    @Query(
        """
        SELECT w.*,
               COALESCE(SUM(CASE WHEN i.is_purchased = 0 THEN 1 ELSE 0 END), 0) AS pending_count
        FROM wishlists w LEFT JOIN wish_list_items i ON i.list_id = w.id
        GROUP BY w.id
        ORDER BY w.sort_index ASC, w.id ASC
        """
    )
    fun observeSummaries(): Flow<List<WishlistSummaryRow>>

    /** Each list's pending total per item currency (null: the app's), for [observeSummaries]. */
    @Query(
        """
        SELECT list_id, currency, SUM(item_price) AS total FROM wish_list_items
        WHERE is_purchased = 0 GROUP BY list_id, currency
        """
    )
    fun observePendingTotals(): Flow<List<ListCurrencyTotalRow>>

    @Query("SELECT * FROM wishlists WHERE id = :id")
    fun observe(id: Long): Flow<WishlistEntity?>

    @Query("SELECT * FROM wishlists ORDER BY sort_index ASC, id ASC")
    suspend fun getAll(): List<WishlistEntity>

    @Query("SELECT COALESCE(MAX(sort_index), -1) + 1 FROM wishlists")
    suspend fun nextSortIndex(): Int

    @Query("SELECT * FROM wishlists WHERE id = :id")
    suspend fun getEntity(id: Long): WishlistEntity?

    @Insert
    suspend fun insert(list: WishlistEntity): Long

    @Update
    suspend fun update(list: WishlistEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(lists: List<WishlistEntity>)

    @Query("DELETE FROM wishlists WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM wishlists")
    suspend fun deleteAll()

    // --- Sync ---

    @Query("SELECT * FROM wishlists WHERE sync_status = 'PENDING' ORDER BY id")
    suspend fun getPending(): List<WishlistEntity>

    @Query("SELECT * FROM wishlists WHERE uuid = :uuid")
    suspend fun getByUuid(uuid: String): WishlistEntity?

    @Query("UPDATE wishlists SET sync_status = 'SYNCED' WHERE id = :id AND updated_at = :updatedAt")
    suspend fun markSynced(id: Long, updatedAt: Long)

    @Query("UPDATE wishlists SET uuid = :uuid WHERE id = :id")
    suspend fun setUuid(id: Long, uuid: String)
}

@Dao
interface SyncDao {
    /** Re-deleting the same row keeps the latest time. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addDeletions(deletions: List<PendingDeletionEntity>)

    @Query("SELECT * FROM pending_deletions ORDER BY deleted_at ASC")
    suspend fun getDeletions(): List<PendingDeletionEntity>

    @Query("SELECT * FROM pending_deletions WHERE entity_type = :entityType AND uuid = :uuid")
    suspend fun getDeletion(entityType: String, uuid: String): PendingDeletionEntity?

    @Query("DELETE FROM pending_deletions WHERE entity_type = :entityType AND uuid = :uuid")
    suspend fun removeDeletion(entityType: String, uuid: String)

    /**
     * Time of the newest change waiting for upload, or null when there is none. Grows with every
     * local edit (which sets `updated_at`), so a rise means "something new to upload".
     */
    @Query(
        """
        SELECT MAX(t) FROM (
            SELECT MAX(updated_at) AS t FROM wish_list_items WHERE sync_status = 'PENDING'
            UNION ALL SELECT MAX(updated_at) FROM category_items WHERE sync_status = 'PENDING'
            UNION ALL SELECT MAX(updated_at) FROM wishlists WHERE sync_status = 'PENDING'
            UNION ALL SELECT MAX(deleted_at) FROM pending_deletions
        )
        """
    )
    fun observeLatestPendingChange(): Flow<Long?>

    @Insert
    suspend fun addObservation(observation: PendingPriceObservationEntity)

    @Query("SELECT * FROM pending_price_observations ORDER BY id ASC LIMIT :limit")
    suspend fun getObservations(limit: Int): List<PendingPriceObservationEntity>

    @Query("DELETE FROM pending_price_observations WHERE id IN (:ids)")
    suspend fun removeObservations(ids: List<Long>)

    @Query("DELETE FROM pending_price_observations")
    suspend fun clearObservations()

    @Query("SELECT * FROM sync_state WHERE id = 0")
    suspend fun getState(): SyncStateEntity?

    @Upsert
    suspend fun setState(state: SyncStateEntity)

    /** Local changes not yet uploaded: pending rows plus pending deletions. */
    @Query(
        """
        SELECT (SELECT COUNT(*) FROM wish_list_items WHERE sync_status = 'PENDING')
             + (SELECT COUNT(*) FROM category_items WHERE sync_status = 'PENDING')
             + (SELECT COUNT(*) FROM wishlists WHERE sync_status = 'PENDING')
             + (SELECT COUNT(*) FROM pending_deletions)
        """
    )
    suspend fun countPending(): Int

    @Query("DELETE FROM pending_deletions")
    suspend fun clearDeletions()

    @Query("DELETE FROM sync_state")
    suspend fun clearState()
}
