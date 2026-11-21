package com.sbdev.example.mywishlist.data.local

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

@Entity(tableName = "wish_list_items", indices = [Index("list_id"), Index("product_hash")])
data class WishItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long? = null,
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
    /** [com.sbdev.example.mywishlist.domain.model.SyncStatus] name. */
    @ColumnInfo(name = "sync_status") val syncStatus: String,
)

@Entity(tableName = "category_items")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long? = null,
    @ColumnInfo(name = "item_name") val name: String,
    @ColumnInfo(name = "item_color") val color: Int,
    @ColumnInfo(name = "item_background") val background: Int,
    @ColumnInfo(name = "item_icon") val icon: String,
)

@Entity(tableName = "wishlists")
data class WishlistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val emoji: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "sort_index") val sortIndex: Int,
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

data class WishlistSummaryRow(
    @Embedded val list: WishlistEntity,
    @ColumnInfo(name = "pending_count") val pendingCount: Int,
    @ColumnInfo(name = "pending_total") val pendingTotal: Double,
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
