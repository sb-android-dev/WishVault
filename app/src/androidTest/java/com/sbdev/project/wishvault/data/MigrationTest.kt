package com.sbdev.project.wishvault.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Builds a database exactly as app v1.7 (schema v5) left it, then opens it with the current
 * Room database so the 5→6 migration runs and Room validates the resulting schema.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dbName = "migration-test.db"

    @Before
    fun setUp() {
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    private fun createVersion5Database(includeAlterDefaults: Boolean) {
        // Upgraded installs got note/link columns via ALTER TABLE (with DEFAULT ''),
        // fresh v5 installs got Room's CREATE TABLE without defaults. Cover both.
        val itemsSql = if (includeAlterDefaults) {
            "CREATE TABLE IF NOT EXISTS `wish_list_items` (`item_name` TEXT NOT NULL, `item_price` REAL NOT NULL, " +
                "`item_category` INTEGER NOT NULL, `id` INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "`item_note` TEXT NOT NULL DEFAULT '', `item_link` TEXT NOT NULL DEFAULT '')"
        } else {
            "CREATE TABLE IF NOT EXISTS `wish_list_items` (`item_name` TEXT NOT NULL, `item_price` REAL NOT NULL, " +
                "`item_category` INTEGER NOT NULL, `item_note` TEXT NOT NULL, `item_link` TEXT NOT NULL, " +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT)"
        }
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(itemsSql)
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `category_items` (`item_name` TEXT NOT NULL, " +
                            "`item_color` INTEGER NOT NULL, `item_background` INTEGER NOT NULL, `id` INTEGER PRIMARY KEY AUTOINCREMENT)"
                    )
                    listOf("grocery", "mobile", "fashion", "beauty", "electronics", "appliances", "home", "sports", "toys")
                        .forEach { db.execSQL("INSERT INTO category_items (item_name, item_color, item_background) VALUES ('$it', 1, 2)") }
                    db.execSQL("INSERT INTO wish_list_items (item_name, item_price, item_category, item_note, item_link) VALUES ('Phone', 15000.0, 2, 'blue', 'https://example.com/p')")
                    db.execSQL("INSERT INTO wish_list_items (item_name, item_price, item_category, item_note, item_link) VALUES ('Shoes', 2500.0, 3, '', '')")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase.close()
    }

    private fun openMigrated() = Room.databaseBuilder(context, WishlistDatabase::class.java, dbName)
        .addMigrations(*WishlistDatabase.ALL_MIGRATIONS)
        .build()

    @Test
    fun migrate5To6_freshV5Schema() = runTest { verifyMigration(includeAlterDefaults = false) }

    @Test
    fun migrate5To6_upgradedV5Schema() = runTest { verifyMigration(includeAlterDefaults = true) }

    private suspend fun verifyMigration(includeAlterDefaults: Boolean) {
        createVersion5Database(includeAlterDefaults)
        val db = openMigrated()
        try {
            val items = db.itemDao.getAll().sortedBy { it.item.id }
            assertEquals(2, items.size)

            val phone = items[0]
            assertEquals("Phone", phone.item.name)
            assertEquals(15000.0, phone.item.price, 0.0)
            assertEquals("blue", phone.item.note)
            assertEquals(1L, phone.item.listId)
            assertEquals(1, phone.item.priority)
            assertEquals(false, phone.item.isPurchased)
            assertEquals("Mobile", phone.category?.name)
            assertEquals("mobile", phone.category?.icon)
            // Insertion order preserved for "newest first".
            assertTrue(items[1].item.createdAt > phone.item.createdAt)

            val lists = db.wishlistDao.getAll()
            assertEquals(1, lists.size)
            assertEquals(1L, lists[0].id)

            val history = db.priceHistoryDao.get(phone.item.id!!)
            assertEquals(listOf(15000.0), history.map { it.price })

            // v7 fields (the chain runs 5 -> 6 -> 7)
            assertEquals(15000.0, phone.item.initialPrice, 0.0)
            assertEquals(null, phone.item.previousPrice)
            assertEquals("https://example.com/p", phone.item.normalizedUrl)
            assertEquals(64, phone.item.productHash?.length)
            assertEquals(null, items[1].item.productHash) // no link
            assertEquals("PENDING", phone.item.syncStatus)

            // v8 server IDs (5 -> 6 -> 7 -> 8)
            val uuids = items.map { it.item.uuid } + lists.map { it.uuid } + db.categoryDao.getAll().map { it.uuid }
            assertEquals(12, uuids.toSet().size)

            assertEquals(9, db.categoryDao.getAll().size)
            assertEquals(1, db.wishlistDao.observeSummaries().first().size)
        } finally {
            db.close()
        }
    }
}
