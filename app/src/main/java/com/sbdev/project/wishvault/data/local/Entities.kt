package com.sbdev.project.wishvault.data.local

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/*
 * NOTE: `wish_list_items` and `category_items` were created by earlier app versions with a
 * nullable `id` primary key. The nullability must stay as-is or Room's schema validation fails
 * after migrating an existing database.
 */

@Entity(
    tableName = "wish_list_items",
    indices = [Index("list_id"), Index("product_hash"), Index(value = ["uuid"], unique = true)],
)
data class WishItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long? = null,
    /** Stable ID shared with the server (the local [id] differs per device). */
    @ColumnInfo(name = "uuid") val uuid: String,
    @ColumnInfo(name = "item_name") val name: String,
    @ColumnInfo(name = "item_price") val price: Double,
    @ColumnInfo(name = "item_category") val categoryId: Long,
    @ColumnInfo(name = "item_note") val note: String,
    @ColumnInfo(name = "item_link") val link: String,
    @ColumnInfo(name = "list_id") val listId: Long,
    @ColumnInfo(name = "priority") val priority: Int,
    @ColumnInfo(name = "is_purchased") val isPurchased: Boolean,
    @ColumnInfo(name = "purchased_at") val purchasedAt: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "target_date") val targetDate: Long?,
    @ColumnInfo(name = "target_price") val targetPrice: Double?,
    @ColumnInfo(name = "image_url") val imageUrl: String?,
    @ColumnInfo(name = "initial_price") val initialPrice: Double,
    @ColumnInfo(name = "previous_price") val previousPrice: Double?,
    @ColumnInfo(name = "currency") val currency: String?,
    @ColumnInfo(name = "normalized_url") val normalizedUrl: String?,
    @ColumnInfo(name = "product_hash") val productHash: String?,
    @ColumnInfo(name = "has_unread_drop") val hasUnreadDrop: Boolean,
    @ColumnInfo(name = "is_alert_dismissed") val isAlertDismissed: Boolean,
    @ColumnInfo(name = "last_checked_at") val lastCheckedAt: Long?,
    /** [com.sbdev.project.wishvault.domain.model.SyncStatus] name. */
    @ColumnInfo(name = "sync_status") val syncStatus: String,
    /**
     * The server can't read this item's page (the shop blocks it), so the phone checks it
     * itself while signed in. Comes from sync; v9.
     */
    @ColumnInfo(name = "server_check_blocked", defaultValue = "0") val serverCheckBlocked: Boolean = false,
    /** [com.sbdev.project.wishvault.domain.model.StockStatus] name, or null; v11. */
    @ColumnInfo(name = "stock_status") val stockStatus: String? = null,
    /** First unconfirmed dead-link read (phone only); v11. */
    @ColumnInfo(name = "gone_since") val goneSince: Long? = null,
    /**
     * Edit time of the price fields (price, initial and previous price), which sync apart from
     * the rest: [updatedAt] is the user's fields' edit time. v11.
     */
    @ColumnInfo(name = "price_updated_at", defaultValue = "0") val priceUpdatedAt: Long,
)

@Entity(tableName = "category_items", indices = [Index(value = ["uuid"], unique = true)])
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long? = null,
    @ColumnInfo(name = "uuid") val uuid: String,
    @ColumnInfo(name = "item_name") val name: String,
    @ColumnInfo(name = "item_color") val color: Int,
    @ColumnInfo(name = "item_background") val background: Int,
    @ColumnInfo(name = "item_icon") val icon: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "sync_status") val syncStatus: String,
)

@Entity(tableName = "wishlists", indices = [Index(value = ["uuid"], unique = true)])
data class WishlistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "uuid") val uuid: String,
    val name: String,
    val emoji: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "sort_index") val sortIndex: Int,
    @ColumnInfo(name = "sync_status") val syncStatus: String,
)

/** What a [PendingDeletionEntity] refers to; the name is stored. */
enum class SyncEntityType { LIST, CATEGORY, ITEM }

/**
 * A local delete not yet sent to the server. Rows are deleted from their tables right away (so
 * no query has to skip deleted rows); this remembers the server ID and when, until uploaded.
 */
@Entity(tableName = "pending_deletions", primaryKeys = ["entity_type", "uuid"])
data class PendingDeletionEntity(
    /** [SyncEntityType] name. */
    @ColumnInfo(name = "entity_type") val entityType: String,
    @ColumnInfo(name = "uuid") val uuid: String,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long,
)

/**
 * A price this phone read on an item's product page, waiting to be reported to the server, which
 * shares it with everyone tracking the product (v10). [price] null: the page showed none.
 */
@Entity(tableName = "pending_price_observations")
data class PendingPriceObservationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "item_uuid") val itemUuid: String,
    val price: Double?,
    val currency: String?,
    @ColumnInfo(name = "checked_at") val checkedAt: Long,
    /** `CHECK` or `PREVIEW` (the link preview's price, kept when adding the item). */
    val source: String,
    /** What the page showed: `FOUND`, `NO_PRICE`, `OUT_OF_STOCK` or `GONE`; v11. */
    @ColumnInfo(defaultValue = "FOUND") val status: String = "FOUND",
)

/** Single-row sync bookkeeping (row [id] 0). */
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val id: Int = 0,
    /** `nextCursor` of the last applied `/changes` page; 0 = never pulled. */
    @ColumnInfo(name = "change_cursor") val changeCursor: Long = 0,
    /** Firebase UID the local data belongs to; null until first synced. */
    @ColumnInfo(name = "account_uid") val accountUid: String? = null,
)

@Entity(
    tableName = "price_history",
    foreignKeys = [
        ForeignKey(
            entity = WishItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["item_id"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("item_id")],
)
data class PriceHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "item_id") val itemId: Long,
    val price: Double,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
)

data class WishItemWithCategory(
    @Embedded val item: WishItemEntity,
    @Relation(parentColumn = "item_category", entityColumn = "id")
    val category: CategoryEntity?,
)

/** A pending item with the server IDs of its list and category (null if those rows are gone). */
data class PendingItemRow(
    @Embedded val item: WishItemEntity,
    @ColumnInfo(name = "list_uuid") val listUuid: String?,
    @ColumnInfo(name = "category_uuid") val categoryUuid: String?,
)

data class WishlistSummaryRow(
    @Embedded val list: WishlistEntity,
    @ColumnInfo(name = "pending_count") val pendingCount: Int,
)

data class ListCurrencyTotalRow(
    @ColumnInfo(name = "list_id") val listId: Long,
    val currency: String?,
    val total: Double,
)

data class ItemLinkRow(
    val id: Long,
    val link: String,
    val normalizedUrl: String?,
)

data class CategoryCountRow(
    @ColumnInfo(name = "category_id") val categoryId: Long,
    val count: Int,
)
