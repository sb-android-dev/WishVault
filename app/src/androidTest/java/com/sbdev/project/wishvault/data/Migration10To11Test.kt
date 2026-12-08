package com.sbdev.project.wishvault.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sbdev.project.wishvault.data.local.MIGRATION_10_11
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 10 -> 11 against the exported v10 schema (app/schemas), validated by Room against v11. */
@RunWith(AndroidJUnit4::class)
class Migration10To11Test {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), WishlistDatabase::class.java)

    private val dbName = "migration-10-11-test.db"

    @Test
    fun itemsKeepEverythingWithUnknownStockAndTheirPriceTimeFromTheirEditTime() {
        helper.createDatabase(dbName, 10).use { db ->
            db.execSQL("INSERT INTO wishlists (id, uuid, name, emoji, created_at, sort_index, updated_at, sync_status) VALUES (1, 'l1', 'My Wishlist', 'x', 100, 0, 100, 'SYNCED')")
            db.execSQL("INSERT INTO category_items (id, uuid, item_name, item_color, item_background, item_icon, created_at, updated_at, sync_status) VALUES (1, 'c1', 'Mobile', 1, 2, 'mobile', 1, 1, 'SYNCED')")
            db.execSQL(
                "INSERT INTO wish_list_items (id, uuid, item_name, item_price, item_category, item_note, item_link, list_id, " +
                    "priority, is_purchased, purchased_at, created_at, updated_at, target_date, target_price, image_url, " +
                    "initial_price, previous_price, currency, normalized_url, product_hash, has_unread_drop, is_alert_dismissed, " +
                    "last_checked_at, sync_status, server_check_blocked) " +
                    "VALUES (1, 'i1', 'Phone', 400.0, 1, '', 'https://shop.example/p', 1, 1, 0, NULL, 10, 20, NULL, NULL, NULL, " +
                    "450.0, 450.0, 'INR', 'https://shop.example/p', 'h', 1, 0, 30, 'PENDING', 0)"
            )
            db.execSQL("INSERT INTO pending_price_observations (item_uuid, price, currency, checked_at, source) VALUES ('i1', 400.0, 'INR', 5, 'CHECK')")
            db.execSQL("INSERT INTO pending_price_observations (item_uuid, price, currency, checked_at, source) VALUES ('i1', NULL, NULL, 6, 'CHECK')")
        }
        helper.runMigrationsAndValidate(dbName, 11, true, MIGRATION_10_11).use { db ->
            db.query(
                "SELECT item_name, item_price, previous_price, updated_at, sync_status, has_unread_drop, " +
                    "stock_status, gone_since, price_updated_at FROM wish_list_items"
            ).use { c ->
                assertEquals(1, c.count)
                c.moveToFirst()
                assertEquals("Phone", c.getString(0))
                assertEquals(400.0, c.getDouble(1), 0.0)
                assertEquals(450.0, c.getDouble(2), 0.0)
                assertEquals(20L, c.getLong(3))
                assertEquals("PENDING", c.getString(4))
                assertEquals(1, c.getInt(5))
                assertTrue("stock not known", c.isNull(6))
                assertTrue(c.isNull(7))
                assertEquals(20L, c.getLong(8))
            }
            db.query("SELECT price, status FROM pending_price_observations ORDER BY checked_at").use { c ->
                c.moveToFirst()
                assertEquals("FOUND", c.getString(1))
                c.moveToNext()
                assertTrue(c.isNull(0))
                assertEquals("NO_PRICE", c.getString(1))
            }
        }
    }
}
