package com.sbdev.project.wishvault.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sbdev.project.wishvault.data.local.MIGRATION_8_9
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 8 -> 9 against the exported v8 schema (app/schemas), validated by Room against v9. */
@RunWith(AndroidJUnit4::class)
class Migration8To9Test {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), WishlistDatabase::class.java)

    private val dbName = "migration-8-9-test.db"

    @Test
    fun itemsStartNotBlocked() {
        helper.createDatabase(dbName, 8).use { db ->
            db.execSQL("INSERT INTO wishlists (id, uuid, name, emoji, created_at, sort_index, updated_at, sync_status) VALUES (1, 'l1', 'My Wishlist', 'x', 100, 0, 100, 'SYNCED')")
            db.execSQL("INSERT INTO category_items (id, uuid, item_name, item_color, item_background, item_icon, created_at, updated_at, sync_status) VALUES (1, 'c1', 'Mobile', 1, 2, 'mobile', 1, 1, 'SYNCED')")
            db.execSQL(
                "INSERT INTO wish_list_items (id, uuid, item_name, item_price, item_category, item_note, item_link, list_id, " +
                    "priority, is_purchased, purchased_at, created_at, updated_at, target_date, target_price, image_url, " +
                    "initial_price, previous_price, currency, normalized_url, product_hash, has_unread_drop, is_alert_dismissed, " +
                    "last_checked_at, sync_status) " +
                    "VALUES (1, 'i1', 'Phone', 400.0, 1, '', 'https://shop.example/p', 1, 1, 0, NULL, 10, 20, NULL, NULL, NULL, " +
                    "400.0, NULL, 'INR', 'https://shop.example/p', 'h', 0, 0, 30, 'SYNCED')"
            )
        }
        helper.runMigrationsAndValidate(dbName, 9, true, MIGRATION_8_9).use { db ->
            db.query("SELECT item_name, item_price, last_checked_at, server_check_blocked FROM wish_list_items").use { c ->
                c.moveToFirst()
                assertEquals("Phone", c.getString(0))
                assertEquals(400.0, c.getDouble(1), 0.0)
                assertEquals(30L, c.getLong(2))
                assertEquals(0, c.getInt(3))
            }
        }
    }
}
