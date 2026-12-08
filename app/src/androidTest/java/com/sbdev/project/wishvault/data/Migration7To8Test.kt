package com.sbdev.project.wishvault.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sbdev.project.wishvault.data.local.MIGRATION_7_8
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** 7 -> 8 against the exported v7 schema (app/schemas), validated by Room against v8. */
@RunWith(AndroidJUnit4::class)
class Migration7To8Test {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), WishlistDatabase::class.java)

    private val dbName = "migration-7-8-test.db"

    @Test
    fun addsServerIdsAndSyncFields() {
        helper.createDatabase(dbName, 7).use { db ->
            db.execSQL("INSERT INTO wishlists (id, name, emoji, created_at, sort_index) VALUES (1, 'My Wishlist', 'x', 100, 0)")
            db.execSQL("INSERT INTO wishlists (id, name, emoji, created_at, sort_index) VALUES (2, 'Birthday', 'y', 200, 1)")
            db.execSQL("INSERT INTO category_items (id, item_name, item_color, item_background, item_icon) VALUES (1, 'Mobile', 1, 2, 'mobile')")
            db.execSQL("INSERT INTO category_items (id, item_name, item_color, item_background, item_icon) VALUES (5, 'Books', 3, 4, 'other')")
            val insertItem = "INSERT INTO wish_list_items (id, item_name, item_price, item_category, item_note, item_link, list_id, " +
                "priority, is_purchased, purchased_at, created_at, updated_at, target_date, target_price, image_url, " +
                "initial_price, previous_price, currency, normalized_url, product_hash, has_unread_drop, is_alert_dismissed, " +
                "last_checked_at, sync_status) " +
                "VALUES (?, ?, ?, ?, 'note', '', ?, 1, 0, NULL, 10, 20, NULL, NULL, NULL, ?, NULL, NULL, NULL, NULL, 0, 0, NULL, 'PENDING')"
            db.execSQL(insertItem, arrayOf<Any>(1, "Phone", 400.0, 1, 1, 500.0))
            db.execSQL(insertItem, arrayOf<Any>(7, "Novel", 99.0, 5, 2, 99.0))
            db.execSQL("INSERT INTO price_history (item_id, price, recorded_at) VALUES (1, 500.0, 10)")
        }

        val before = System.currentTimeMillis()
        helper.runMigrationsAndValidate(dbName, 8, true, MIGRATION_7_8).use { db ->
            val uuids = mutableListOf<String>()

            db.query("SELECT id, uuid, name, created_at, updated_at, sync_status FROM wishlists ORDER BY id").use { c ->
                assertEquals(2, c.count)
                while (c.moveToNext()) {
                    uuids += c.getString(1)
                    assertEquals(c.getLong(3), c.getLong(4)) // updated_at starts at created_at
                    assertEquals("PENDING", c.getString(5))
                }
            }
            db.query("SELECT uuid, item_name, created_at, updated_at, sync_status FROM category_items ORDER BY id").use { c ->
                assertEquals(2, c.count)
                while (c.moveToNext()) {
                    uuids += c.getString(0)
                    assertTrue(c.getLong(2) >= before)
                    assertEquals(c.getLong(2), c.getLong(3))
                    assertEquals("PENDING", c.getString(4))
                }
            }
            db.query("SELECT id, uuid, item_name, item_price, item_category, list_id, updated_at FROM wish_list_items ORDER BY id").use { c ->
                c.moveToFirst()
                assertEquals(1L, c.getLong(0))
                uuids += c.getString(1)
                assertEquals("Phone", c.getString(2))
                assertEquals(400.0, c.getDouble(3), 0.0)
                assertEquals(20L, c.getLong(6)) // untouched
                c.moveToNext()
                assertEquals(7L, c.getLong(0))
                uuids += c.getString(1)
                assertEquals(5L, c.getLong(4))
                assertEquals(2L, c.getLong(5))
            }

            assertEquals(6, uuids.toSet().size)
            uuids.forEach { UUID.fromString(it) }

            assertEquals(1, count(db, "price_history"))
            assertEquals(0, count(db, "pending_deletions"))
            assertEquals(0, count(db, "sync_state"))

            // The unique index is in place.
            val duplicate = runCatching {
                db.execSQL("UPDATE wishlists SET uuid = (SELECT uuid FROM wishlists WHERE id = 1) WHERE id = 2")
            }
            assertTrue(duplicate.isFailure)
        }
    }

    /** A phone that skipped every release since v7 (no sync yet) updates straight to the current version. */
    @Test
    fun aPreSyncDatabaseUpgradesStraightToTheCurrentVersion() {
        val name = "migration-7-to-current-test.db"
        helper.createDatabase(name, 7).use { db ->
            db.execSQL("INSERT INTO wishlists (id, name, emoji, created_at, sort_index) VALUES (1, 'My Wishlist', 'x', 100, 0)")
            db.execSQL("INSERT INTO category_items (id, item_name, item_color, item_background, item_icon) VALUES (1, 'Mobile', 1, 2, 'mobile')")
            db.execSQL(
                "INSERT INTO wish_list_items (id, item_name, item_price, item_category, item_note, item_link, list_id, " +
                    "priority, is_purchased, purchased_at, created_at, updated_at, target_date, target_price, image_url, " +
                    "initial_price, previous_price, currency, normalized_url, product_hash, has_unread_drop, is_alert_dismissed, " +
                    "last_checked_at, sync_status) " +
                    "VALUES (1, 'Phone', 400.0, 1, '', 'https://shop.example/p', 1, 1, 0, NULL, 10, 20, NULL, NULL, NULL, " +
                    "500.0, 500.0, 'USD', 'https://shop.example/p', 'h', 1, 0, 30, 'PENDING')"
            )
            db.execSQL("INSERT INTO price_history (item_id, price, recorded_at) VALUES (1, 500.0, 10)")
            db.execSQL("INSERT INTO price_history (item_id, price, recorded_at) VALUES (1, 400.0, 20)")
        }
        helper.runMigrationsAndValidate(
            name, WishlistDatabase.CURRENT_VERSION, true, *WishlistDatabase.ALL_MIGRATIONS.filter { it.startVersion >= 7 }.toTypedArray(),
        ).use { db ->
            db.query(
                "SELECT uuid, item_name, item_price, previous_price, currency, updated_at, price_updated_at, sync_status, " +
                    "server_check_blocked, stock_status, has_unread_drop FROM wish_list_items"
            ).use { c ->
                assertEquals(1, c.count)
                c.moveToFirst()
                UUID.fromString(c.getString(0))
                assertEquals("Phone", c.getString(1))
                assertEquals(400.0, c.getDouble(2), 0.0)
                assertEquals(500.0, c.getDouble(3), 0.0)
                assertEquals("USD", c.getString(4))
                assertEquals(20L, c.getLong(5))
                assertEquals(20L, c.getLong(6))
                assertEquals("PENDING", c.getString(7)) // goes up on the first sync
                assertEquals(0, c.getInt(8))
                assertTrue(c.isNull(9))
                assertEquals(1, c.getInt(10))
            }
            assertEquals(2, count(db, "price_history"))
            assertEquals(0, count(db, "pending_price_observations"))
        }
    }

    private fun count(db: SupportSQLiteDatabase, table: String): Int =
        db.query("SELECT COUNT(*) FROM $table").use { c -> c.moveToFirst(); c.getInt(0) }
}
