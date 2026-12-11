package com.sbdev.project.wishvault.api.db

import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.javatime.CurrentTimestampWithTimeZone
import org.jetbrains.exposed.v1.javatime.date
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

/*
 * Exposed mappings of the tables created by the Flyway migrations in resources/db/migration.
 * Flyway owns the schema; these objects only describe it for queries. Keep both in step
 * (SchemaTest checks they agree).
 */

/** Foreign key named and behaving like the ones PostgreSQL creates for the SQL migrations. */
private fun <T : Any> Table.fk(column: String, target: Column<T>, onDelete: ReferenceOption): Column<T> =
    reference(column, target, onDelete = onDelete, onUpdate = ReferenceOption.NO_ACTION, fkName = "${tableName}_${column}_fkey")

private fun <T : Any> Table.optFk(column: String, target: Column<T>, onDelete: ReferenceOption): Column<T?> =
    optReference(column, target, onDelete = onDelete, onUpdate = ReferenceOption.NO_ACTION, fkName = "${tableName}_${column}_fkey")

object Users : Table("users") {
    val id = varchar("id", 128)
    val email = varchar("email", 320).nullable()
    val displayName = varchar("display_name", 255).nullable()
    val createdAt = timestampWithTimeZone("created_at").databaseGenerated()
    val lastSeenAt = timestampWithTimeZone("last_seen_at").databaseGenerated()
    /** Last use of the app's "Check prices" button (V6): once per 12 hours per account. */
    val lastManualCheckAt = timestampWithTimeZone("last_manual_check_at").nullable()
    /** Day [observationCount] counts price observations for (V6), for the daily cap. */
    val observationDay = date("observation_day").nullable()
    val observationCount = integer("observation_count").default(0)
    /** The account's last price check from any phone (V7), and whether it was AUTO or MANUAL. */
    val lastCheckAt = timestampWithTimeZone("last_check_at").nullable()
    val lastCheckKind = varchar("last_check_kind", 10).nullable()
    /** Sees the app's Developer tools (V8); set by hand in the database. */
    val developer = bool("developer").default(false)

    override val primaryKey = PrimaryKey(id)
}

/** Columns shared by every table the app syncs. */
abstract class SyncedTable(name: String) : Table(name) {
    val id = uuid("id")
    val userId = fk("user_id", Users.id, ReferenceOption.CASCADE)
    val createdAt = timestampWithTimeZone("created_at")
    val updatedAt = timestampWithTimeZone("updated_at")
    val deletedAt = timestampWithTimeZone("deleted_at").nullable()

    /** Assigned by a trigger on every write; the change-feed cursor. */
    val changeSeq = long("change_seq").databaseGenerated()

    override val primaryKey = PrimaryKey(id)
}

object Wishlists : SyncedTable("wishlists") {
    val name = varchar("name", 100)
    val emoji = varchar("emoji", 16).default("")
    val sortIndex = integer("sort_index").default(0)
}

object Categories : SyncedTable("categories") {
    val name = varchar("name", 100)
    val color = integer("color")
    val background = integer("background")
    val icon = varchar("icon", 64)
}

object WishlistItems : SyncedTable("wishlist_items") {
    val listId = fk("list_id", Wishlists.id, ReferenceOption.CASCADE)
    val categoryId = optFk("category_id", Categories.id, ReferenceOption.SET_NULL)
    val name = text("name")
    val note = text("note").default("")
    val url = text("url").nullable()
    val normalizedUrl = text("normalized_url").nullable()
    val productHash = varchar("product_hash", 64).nullable()
    val imageUrl = text("image_url").nullable()
    val priority = short("priority").default(0)
    val currentPrice = decimal("current_price", 12, 2).nullable()
    val initialPrice = decimal("initial_price", 12, 2).nullable()
    val previousPrice = decimal("previous_price", 12, 2).nullable()
    val targetPrice = decimal("target_price", 12, 2).nullable()
    val currency = varchar("currency", 10).nullable()
    val status = varchar("status", 20).default(ItemStatus.ACTIVE.name)
    val isPurchased = bool("is_purchased").default(false)
    val purchasedAt = timestampWithTimeZone("purchased_at").nullable()
    val targetDate = timestampWithTimeZone("target_date").nullable()
    val contentHash = varchar("content_hash", 64).nullable()
    val lastCheckedAt = timestampWithTimeZone("last_checked_at").nullable()
    /** Failed sweep checks in a row (V4); bookkeeping, not synced. */
    val checkFailures = integer("check_failures").default(0)
    /** The sweep leaves the item alone until then (V4); bookkeeping, not synced. */
    val nextCheckAt = timestampWithTimeZone("next_check_at").nullable()
    /** The sweep keeps getting blocked: devices check this item themselves (V5). Synced. */
    val checkBlocked = bool("check_blocked").default(false)
    /** [com.sbdev.project.wishvault.api.prices.StockStatus] name, or null: not known (V9). Synced, server-set. */
    val stockStatus = varchar("stock_status", 16).nullable()
    /** Edit time of the price fields (current, initial, previous price), won apart from [updatedAt] (V10). Synced. */
    val priceUpdatedAt = timestampWithTimeZone("price_updated_at")
}

/** Values of [WishlistItems.status]. */
enum class ItemStatus { ACTIVE, TARGET_REACHED, PAUSED }

object PriceHistory : Table("price_history") {
    val id = long("id").autoIncrement()
    val itemId = fk("item_id", WishlistItems.id, ReferenceOption.CASCADE)
    val price = decimal("price", 12, 2)
    val recordedAt = timestampWithTimeZone("recorded_at").defaultExpression(CurrentTimestampWithTimeZone)

    override val primaryKey = PrimaryKey(id)
}

/** Latest page price per product as a phone read it (V6); null price: the page showed none. */
object ProductPrices : Table("product_prices") {
    val productHash = varchar("product_hash", 64)
    val price = decimal("price", 12, 2).nullable()
    val currency = varchar("currency", 10).nullable()
    val observedAt = timestampWithTimeZone("observed_at")
    val observedBy = optFk("observed_by", Users.id, ReferenceOption.SET_NULL)
    /** [com.sbdev.project.wishvault.api.prices.ObservationSource] name. */
    val observationSource = varchar("source", 10)
    /** [com.sbdev.project.wishvault.api.prices.ObservationStatus] name of the latest reading (V9). */
    val status = varchar("status", 16).default("FOUND")
    /** First dead-link reading in a row (V9); null when the latest page loaded. */
    val goneSince = timestampWithTimeZone("gone_since").nullable()

    override val primaryKey = PrimaryKey(productHash)
}

/** Firebase UIDs deleted with `DELETE /me` (V11); their old tokens get 410 Gone. */
object DeletedAccounts : Table("deleted_accounts") {
    val userId = varchar("user_id", 128)
    val deletedAt = timestampWithTimeZone("deleted_at").defaultExpression(CurrentTimestampWithTimeZone)
    override val primaryKey = PrimaryKey(userId)
}

object FcmTokens : Table("fcm_tokens") {
    val token = text("token")
    val userId = fk("user_id", Users.id, ReferenceOption.CASCADE)
    val deviceModel = varchar("device_model", 100).nullable()
    val createdAt = timestampWithTimeZone("created_at").databaseGenerated()
    val updatedAt = timestampWithTimeZone("updated_at").defaultExpression(CurrentTimestampWithTimeZone)

    override val primaryKey = PrimaryKey(token)
}

object JobRuns : Table("job_runs") {
    val idempotencyKey = varchar("idempotency_key", 128)
    val status = varchar("status", 20)
    val startedAt = timestampWithTimeZone("started_at").databaseGenerated()
    val completedAt = timestampWithTimeZone("completed_at").nullable()
    val itemsProcessed = integer("items_processed").default(0)
    val error = text("error").nullable()

    override val primaryKey = PrimaryKey(idempotencyKey)
}

/** Values of [JobRuns.status]. */
enum class JobStatus { RUNNING, COMPLETED, FAILED }
