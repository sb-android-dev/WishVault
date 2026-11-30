package com.sbdev.project.wishvault.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * Migrates a copy of a real database to the current version. Skipped unless a copy has been put
 * at `databases/real-copy.db` in the app's data directory, e.g.:
 *
 * ```
 * adb exec-out run-as com.sbdev.project.wishvault cat databases/wish_list_db.db > real.db
 * adb push real.db /data/local/tmp/real.db
 * adb shell run-as com.sbdev.project.wishvault cp /data/local/tmp/real.db databases/real-copy.db
 * ```
 * The copy itself is left untouched; the test migrates a scratch copy of it.
 */
@RunWith(AndroidJUnit4::class)
class RealDataMigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scratch = "real-copy-migrated.db"

    @After
    fun tearDown() {
        context.deleteDatabase(scratch)
    }

    @Test
    fun migratesARealDatabase() = runTest {
        val source = context.getDatabasePath("real-copy.db")
        assumeTrue("No real-copy.db on this device", source.exists())
        context.deleteDatabase(scratch)
        source.copyTo(context.getDatabasePath(scratch))

        val before = SQLiteDatabase.openDatabase(context.getDatabasePath(scratch).path, null, SQLiteDatabase.OPEN_READONLY).use { raw ->
            Counts(
                version = raw.version,
                lists = raw.count("wishlists"),
                categories = raw.count("category_items"),
                items = raw.count("wish_list_items"),
                history = raw.count("price_history"),
            )
        }

        val db = Room.databaseBuilder(context, WishlistDatabase::class.java, scratch)
            .addMigrations(*WishlistDatabase.ALL_MIGRATIONS)
            .build()
        try {
            val lists = db.wishlistDao.getAll()
            val categories = db.categoryDao.getAll()
            val items = db.itemDao.getAll()
            assertEquals(before.lists, lists.size)
            assertEquals(before.categories, categories.size)
            assertEquals(before.items, items.size)
            assertEquals(before.history, db.priceHistoryDao.getAll().size)

            val uuids = lists.map { it.uuid } + categories.map { it.uuid } + items.map { it.item.uuid }
            assertEquals(uuids.size, uuids.toSet().size)
            uuids.forEach { UUID.fromString(it) }

            // Every item still points at a list that exists (sync sends the list's server ID).
            val listIds = lists.map { it.id }.toSet()
            assertTrue(items.all { it.item.listId in listIds })
            println("RealDataMigrationTest: v${before.version} -> v8, $before")
        } finally {
            db.close()
        }
    }

    private data class Counts(val version: Int, val lists: Int, val categories: Int, val items: Int, val history: Int)

    private fun SQLiteDatabase.count(table: String): Int =
        rawQuery("SELECT COUNT(*) FROM $table", null).use { c -> c.moveToFirst(); c.getInt(0) }
}
