package com.sbdev.project.wishvault.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sbdev.project.wishvault.data.local.MIGRATION_9_10
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 9 -> 10 against the exported v9 schema (app/schemas), validated by Room against v10. */
@RunWith(AndroidJUnit4::class)
class Migration9To10Test {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), WishlistDatabase::class.java)

    private val dbName = "migration-9-10-test.db"

    @Test
    fun addsAnEmptyPriceObservationQueue() {
        helper.createDatabase(dbName, 9).use { db ->
            db.execSQL("INSERT INTO wishlists (id, uuid, name, emoji, created_at, sort_index, updated_at, sync_status) VALUES (1, 'l1', 'My Wishlist', 'x', 100, 0, 100, 'SYNCED')")
        }
        helper.runMigrationsAndValidate(dbName, 10, true, MIGRATION_9_10).use { db ->
            db.query("SELECT COUNT(*) FROM pending_price_observations").use { c ->
                c.moveToFirst()
                assertEquals(0, c.getInt(0))
            }
            db.execSQL("INSERT INTO pending_price_observations (item_uuid, price, currency, checked_at, source) VALUES ('i1', NULL, NULL, 5, 'CHECK')")
            db.query("SELECT id, item_uuid, checked_at FROM pending_price_observations").use { c ->
                c.moveToFirst()
                assertEquals(1L, c.getLong(0))
                assertEquals("i1", c.getString(1))
                assertEquals(5L, c.getLong(2))
            }
            db.query("SELECT name FROM wishlists").use { c ->
                c.moveToFirst()
                assertEquals("My Wishlist", c.getString(0))
            }
        }
    }
}
