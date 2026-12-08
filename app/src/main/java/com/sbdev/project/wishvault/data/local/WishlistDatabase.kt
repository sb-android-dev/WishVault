package com.sbdev.project.wishvault.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.sbdev.project.wishvault.domain.url.LinkIdentity
import java.util.UUID

@Database(
    entities = [
        WishItemEntity::class,
        CategoryEntity::class,
        WishlistEntity::class,
        PriceHistoryEntity::class,
        PendingDeletionEntity::class,
        SyncStateEntity::class,
        PendingPriceObservationEntity::class,
    ],
    version = WishlistDatabase.CURRENT_VERSION,
    exportSchema = true,
)
abstract class WishlistDatabase : RoomDatabase() {

    abstract val itemDao: WishItemDao
    abstract val categoryDao: CategoryDao
    abstract val wishlistDao: WishlistDao
    abstract val priceHistoryDao: PriceHistoryDao
    abstract val syncDao: SyncDao

    companion object {
        /** Kept from v1 so existing installs open the same file. */
        const val DATABASE_NAME = "wish_list_db.db"

        /** Schema version; a bump needs a migration in [ALL_MIGRATIONS] and an exported schema. */
        const val CURRENT_VERSION = 11

        val ALL_MIGRATIONS: Array<Migration> by lazy {
            arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
        }
    }
}

/** Seeds a freshly created database (not called for migrations). */
object SeedCallback : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) {
        super.onCreate(db)
        seedDefaults(db)
    }
}

/**
 * Removes everything, sync bookkeeping included, and puts back the default categories and list,
 * as on a fresh install. Used when the local data no longer belongs to the signed-in account.
 */
suspend fun WishlistDatabase.clearAndSeed() = withTransaction {
    priceHistoryDao.deleteAll()
    itemDao.deleteAll()
    categoryDao.deleteAll()
    wishlistDao.deleteAll()
    syncDao.clearDeletions()
    syncDao.clearObservations()
    syncDao.clearState()
    seedDefaults(openHelper.writableDatabase)
}

/** The default categories and list (current schema). */
internal fun seedDefaults(db: SupportSQLiteDatabase) {
    val now = System.currentTimeMillis()
    DefaultData.categories.forEach { seed ->
        db.execSQL(
            "INSERT INTO category_items (uuid, item_name, item_color, item_background, item_icon, created_at, updated_at, sync_status) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING')",
            arrayOf<Any>(newSyncId(), seed.name, seed.color, seed.background, seed.icon, now, now)
        )
    }
    insertDefaultWishlist(db)
}

/** Adds the default list (local ID 1) if missing. Current schema only; migrations use their own SQL. */
internal fun insertDefaultWishlist(db: SupportSQLiteDatabase) {
    val now = System.currentTimeMillis()
    db.execSQL(
        "INSERT OR IGNORE INTO wishlists (id, uuid, name, emoji, created_at, updated_at, sort_index, sync_status) " +
            "VALUES (1, ?, ?, ?, ?, ?, 0, 'PENDING')",
        arrayOf<Any>(newSyncId(), DefaultData.DEFAULT_LIST_NAME, DefaultData.DEFAULT_LIST_EMOJI, now, now)
    )
}

/**
 * A new server ID. Random, never derived from content: the server's IDs are global across
 * accounts, so two accounts must never produce the same one.
 */
fun newSyncId(): String = UUID.randomUUID().toString()

/* ----------------------------------------------------------------------------------------- */
/* Migrations. 1→5 are unchanged from earlier releases.                                       */
/* ----------------------------------------------------------------------------------------- */

/** Version 2: no schema change. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) = Unit
}

/** Version 3: adds `item_note`. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE wish_list_items ADD COLUMN item_note TEXT NOT NULL DEFAULT ''")
    }
}

/** Version 4: adds `item_link`. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE wish_list_items ADD COLUMN item_link TEXT NOT NULL DEFAULT ''")
    }
}

/** Version 5: adds category colors. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE category_items ADD COLUMN item_color INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE category_items ADD COLUMN item_background INTEGER NOT NULL DEFAULT 0")
        DefaultData.legacyCategories.forEachIndexed { index, seed ->
            db.execSQL(
                "UPDATE category_items SET item_color = ?, item_background = ? WHERE id = ?",
                arrayOf<Any>(seed.color, seed.background, index + 1)
            )
        }
    }
}

/**
 * Version 6 (app 2.0):
 * - new `wishlists` table with a default list; items get `list_id`
 * - items get priority, purchase state, timestamps, target date/price and image
 * - categories get an icon key and display names
 * - new `price_history` table, seeded with each item's current price
 */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val now = System.currentTimeMillis()

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `wishlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `emoji` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `sort_index` INTEGER NOT NULL)"
        )
        db.execSQL(
            "INSERT OR IGNORE INTO wishlists (id, name, emoji, created_at, sort_index) VALUES (1, ?, ?, ?, 0)",
            arrayOf<Any>(DefaultData.DEFAULT_LIST_NAME, DefaultData.DEFAULT_LIST_EMOJI, now)
        )

        db.execSQL("ALTER TABLE category_items ADD COLUMN item_icon TEXT NOT NULL DEFAULT 'other'")
        DefaultData.legacyCategories.forEach { seed ->
            db.execSQL(
                "UPDATE category_items SET item_icon = ?, item_name = ? WHERE item_name = ?",
                arrayOf<Any>(seed.icon, seed.name, seed.icon)
            )
        }

        with(db) {
            execSQL("ALTER TABLE wish_list_items ADD COLUMN list_id INTEGER NOT NULL DEFAULT 1")
            execSQL("ALTER TABLE wish_list_items ADD COLUMN priority INTEGER NOT NULL DEFAULT 1")
            execSQL("ALTER TABLE wish_list_items ADD COLUMN is_purchased INTEGER NOT NULL DEFAULT 0")
            execSQL("ALTER TABLE wish_list_items ADD COLUMN purchased_at INTEGER")
            execSQL("ALTER TABLE wish_list_items ADD COLUMN created_at INTEGER NOT NULL DEFAULT 0")
            execSQL("ALTER TABLE wish_list_items ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
            execSQL("ALTER TABLE wish_list_items ADD COLUMN target_date INTEGER")
            execSQL("ALTER TABLE wish_list_items ADD COLUMN target_price REAL")
            execSQL("ALTER TABLE wish_list_items ADD COLUMN image_url TEXT")
            // Preserve the original insertion order for "newest first" sorting.
            execSQL("UPDATE wish_list_items SET created_at = $now - (1000 * (SELECT MAX(id) FROM wish_list_items) - 1000 * id), updated_at = $now")
            execSQL("CREATE INDEX IF NOT EXISTS `index_wish_list_items_list_id` ON `wish_list_items` (`list_id`)")
        }

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `price_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`item_id` INTEGER NOT NULL, `price` REAL NOT NULL, `recorded_at` INTEGER NOT NULL, " +
                "FOREIGN KEY(`item_id`) REFERENCES `wish_list_items`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_price_history_item_id` ON `price_history` (`item_id`)")
        db.execSQL("INSERT INTO price_history (item_id, price, recorded_at) SELECT id, item_price, created_at FROM wish_list_items")
    }
}

/**
 * Version 7 (WishVault, Phase 1): price-tracking and sync fields on `wish_list_items`.
 * - `initial_price` / `previous_price` are backfilled from `price_history`
 * - `normalized_url` / `product_hash` are computed from each item's link
 * - alert flags start cleared, `last_checked_at` empty, everything `sync_status = PENDING`
 */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        with(db) {
            execSQL("ALTER TABLE wish_list_items ADD COLUMN initial_price REAL NOT NULL DEFAULT 0")
            execSQL("ALTER TABLE wish_list_items ADD COLUMN previous_price REAL")
            execSQL("ALTER TABLE wish_list_items ADD COLUMN currency TEXT")
            execSQL("ALTER TABLE wish_list_items ADD COLUMN normalized_url TEXT")
            execSQL("ALTER TABLE wish_list_items ADD COLUMN product_hash TEXT")
            execSQL("ALTER TABLE wish_list_items ADD COLUMN has_unread_drop INTEGER NOT NULL DEFAULT 0")
            execSQL("ALTER TABLE wish_list_items ADD COLUMN is_alert_dismissed INTEGER NOT NULL DEFAULT 0")
            execSQL("ALTER TABLE wish_list_items ADD COLUMN last_checked_at INTEGER")
            execSQL("ALTER TABLE wish_list_items ADD COLUMN sync_status TEXT NOT NULL DEFAULT 'PENDING'")
            execSQL("CREATE INDEX IF NOT EXISTS `index_wish_list_items_product_hash` ON `wish_list_items` (`product_hash`)")
        }

        data class Row(val id: Long, val price: Double, val link: String)
        val rows = buildList {
            db.query("SELECT id, item_price, item_link FROM wish_list_items").use { c ->
                while (c.moveToNext()) add(Row(c.getLong(0), c.getDouble(1), c.getString(2).orEmpty()))
            }
        }
        rows.forEach { row ->
            val history = buildList {
                db.query(
                    "SELECT price FROM price_history WHERE item_id = ? ORDER BY recorded_at ASC, id ASC",
                    arrayOf<Any>(row.id),
                ).use { c -> while (c.moveToNext()) add(c.getDouble(0)) }
            }
            val (initial, previous) = priceBackfill(history, row.price)
            val identity = LinkIdentity.of(row.link)
            db.execSQL(
                "UPDATE wish_list_items SET initial_price = ?, previous_price = ?, normalized_url = ?, product_hash = ? WHERE id = ?",
                arrayOf<Any?>(initial, previous, identity.normalizedUrl, identity.productHash, row.id),
            )
        }
    }
}

/**
 * Version 8 (Phase 4, sync):
 * - lists, categories and items get a random `uuid`: the ID shared with the server
 * - lists and categories get `updated_at` and `sync_status` (items already have them), categories
 *   also `created_at`; everything starts `PENDING` so the first sync uploads it
 * - new `pending_deletions` (deletes not yet uploaded) and `sync_state` (the `/changes` cursor)
 */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val now = System.currentTimeMillis()
        with(db) {
            execSQL("ALTER TABLE wish_list_items ADD COLUMN uuid TEXT NOT NULL DEFAULT ''")

            execSQL("ALTER TABLE category_items ADD COLUMN uuid TEXT NOT NULL DEFAULT ''")
            execSQL("ALTER TABLE category_items ADD COLUMN created_at INTEGER NOT NULL DEFAULT 0")
            execSQL("ALTER TABLE category_items ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
            execSQL("ALTER TABLE category_items ADD COLUMN sync_status TEXT NOT NULL DEFAULT 'PENDING'")
            execSQL("UPDATE category_items SET created_at = $now, updated_at = $now")

            execSQL("ALTER TABLE wishlists ADD COLUMN uuid TEXT NOT NULL DEFAULT ''")
            execSQL("ALTER TABLE wishlists ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
            execSQL("ALTER TABLE wishlists ADD COLUMN sync_status TEXT NOT NULL DEFAULT 'PENDING'")
            execSQL("UPDATE wishlists SET updated_at = created_at")
        }

        listOf("wish_list_items", "category_items", "wishlists").forEach { table ->
            val ids = buildList {
                db.query("SELECT id FROM $table").use { c -> while (c.moveToNext()) add(c.getLong(0)) }
            }
            ids.forEach { id -> db.execSQL("UPDATE $table SET uuid = ? WHERE id = ?", arrayOf<Any>(newSyncId(), id)) }
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_${table}_uuid` ON `$table` (`uuid`)")
        }

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_deletions` (`entity_type` TEXT NOT NULL, `uuid` TEXT NOT NULL, " +
                "`deleted_at` INTEGER NOT NULL, PRIMARY KEY(`entity_type`, `uuid`))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sync_state` (`id` INTEGER NOT NULL, `change_cursor` INTEGER NOT NULL, " +
                "`account_uid` TEXT, PRIMARY KEY(`id`))"
        )
    }
}

/**
 * Version 10: prices this phone read, queued for the server to share with everyone tracking the
 * same product.
 */
/**
 * Version 11 (6.1): whether the item's product can be bought (out of stock, dead link), and what
 * each queued price reading showed.
 */
val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `wish_list_items` ADD COLUMN `stock_status` TEXT")
        db.execSQL("ALTER TABLE `wish_list_items` ADD COLUMN `gone_since` INTEGER")
        db.execSQL("ALTER TABLE `pending_price_observations` ADD COLUMN `status` TEXT NOT NULL DEFAULT 'FOUND'")
        // Readings queued before v11 without a price were pages showing none.
        db.execSQL("UPDATE `pending_price_observations` SET `status` = 'NO_PRICE' WHERE `price` IS NULL")
        db.execSQL("ALTER TABLE `wish_list_items` ADD COLUMN `price_updated_at` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE `wish_list_items` SET `price_updated_at` = `updated_at`")
    }
}

val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_price_observations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`item_uuid` TEXT NOT NULL, `price` REAL, `currency` TEXT, `checked_at` INTEGER NOT NULL, `source` TEXT NOT NULL)"
        )
    }
}

/**
 * Version 9 (Phase 5): `server_check_blocked` on items, from sync. While signed in, the phone
 * only checks prices of items the server can't read itself.
 */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE wish_list_items ADD COLUMN server_check_blocked INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * Initial price = oldest recorded price (or the current one without history).
 * Previous price = most recent recorded price that differs from the current one, if any.
 */
internal fun priceBackfill(historyOldestFirst: List<Double>, currentPrice: Double): Pair<Double, Double?> =
    (historyOldestFirst.firstOrNull() ?: currentPrice) to historyOldestFirst.lastOrNull { it != currentPrice }
