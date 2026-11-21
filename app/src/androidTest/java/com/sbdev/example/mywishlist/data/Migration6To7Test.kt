package com.sbdev.example.mywishlist.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sbdev.example.mywishlist.data.local.MIGRATION_6_7
import com.sbdev.example.mywishlist.data.local.WishlistDatabase
import com.sbdev.example.mywishlist.domain.url.ProductUrlNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 6 -> 7 against the exported v6 schema (app/schemas), validated by Room against v7. */
@RunWith(AndroidJUnit4::class)
class Migration6To7Test {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), WishlistDatabase::class.java)

    private val dbName = "migration-6-7-test.db"

    @Test
    fun backfillsPricesAndLinkIdentity() {
        helper.createDatabase(dbName, 6).use { db ->
            db.execSQL("INSERT INTO wishlists (id, name, emoji, created_at, sort_index) VALUES (1, 'My Wishlist', 'x', 0, 0)")
            db.execSQL("INSERT INTO category_items (id, item_name, item_color, item_background, item_icon) VALUES (1, 'Mobile', 1, 2, 'mobile')")
            val insertItem = "INSERT INTO wish_list_items (id, item_name, item_price, item_category, item_note, item_link, list_id, " +
                "priority, is_purchased, purchased_at, created_at, updated_at, target_date, target_price, image_url) " +
                "VALUES (?, ?, ?, 1, '', ?, 1, 1, 0, NULL, 0, 0, NULL, NULL, NULL)"
            // Price dropped twice: 500 -> 450 -> 400
            db.execSQL(insertItem, arrayOf<Any>(1, "Phone", 400.0, "https://www.amazon.in/Phone/dp/B0CHX1W1XY/ref=sr_1_1?tag=x-21"))
            listOf(500.0 to 1L, 450.0 to 2L, 400.0 to 3L).forEach { (price, at) ->
                db.execSQL("INSERT INTO price_history (item_id, price, recorded_at) VALUES (1, ?, ?)", arrayOf<Any>(price, at))
            }
            // No history, no link
            db.execSQL(insertItem, arrayOf<Any>(2, "Lamp", 99.0, ""))
        }

        helper.runMigrationsAndValidate(dbName, 7, true, MIGRATION_6_7).use { db ->
            db.query(
                "SELECT initial_price, previous_price, normalized_url, product_hash, has_unread_drop, " +
                    "is_alert_dismissed, last_checked_at, sync_status, currency FROM wish_list_items ORDER BY id"
            ).use { c ->
                c.moveToFirst()
                assertEquals(500.0, c.getDouble(0), 0.0)
                assertEquals(450.0, c.getDouble(1), 0.0)
                assertEquals("https://www.amazon.in/dp/B0CHX1W1XY", c.getString(2))
                assertEquals(ProductUrlNormalizer.productHash("https://amazon.in/dp/B0CHX1W1XY"), c.getString(3))
                assertEquals(0, c.getInt(4))
                assertEquals(0, c.getInt(5))
                assertEquals(true, c.isNull(6))
                assertEquals("PENDING", c.getString(7))
                assertEquals(true, c.isNull(8))

                c.moveToNext()
                assertEquals(99.0, c.getDouble(0), 0.0)
                assertEquals(true, c.isNull(1))
                assertNull(c.getString(2))
                assertNull(c.getString(3))
            }
        }
    }
}
