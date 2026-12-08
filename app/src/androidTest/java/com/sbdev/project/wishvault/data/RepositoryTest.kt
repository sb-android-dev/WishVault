package com.sbdev.project.wishvault.data

import com.sbdev.project.wishvault.product.price.PriceChange
import com.sbdev.project.wishvault.product.url.ProductUrlNormalizer
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sbdev.project.wishvault.data.local.SeedCallback
import com.sbdev.project.wishvault.data.local.SyncStateEntity
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import com.sbdev.project.wishvault.data.repository.RoomCategoryRepository
import com.sbdev.project.wishvault.data.repository.RoomWishItemRepository
import com.sbdev.project.wishvault.data.repository.RoomWishlistRepository
import com.sbdev.project.wishvault.domain.model.Category
import com.sbdev.project.wishvault.domain.model.SyncStatus
import com.sbdev.project.wishvault.domain.url.LinkIdentity
import com.sbdev.project.wishvault.domain.url.LinkResolutionScheduler
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.domain.model.Wishlist
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class RepositoryTest {

    private lateinit var db: WishlistDatabase
    private var now = 1_000L
    private lateinit var items: RoomWishItemRepository
    private lateinit var categories: RoomCategoryRepository
    private lateinit var lists: RoomWishlistRepository

    /** Records resolution requests instead of using WorkManager. */
    private val scheduled = object : LinkResolutionScheduler {
        val ids = mutableListOf<Long>()
        override fun schedule(itemId: Long) { ids += itemId }
        override fun schedulePending() = Unit
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, WishlistDatabase::class.java)
            .addCallback(SeedCallback)
            .build()
        items = RoomWishItemRepository(db, { now }, scheduled)
        categories = RoomCategoryRepository(db) { now }
        lists = RoomWishlistRepository(db) { now }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun firstCategory(): Category = categories.observeCategories().first().first()

    @Test
    fun seedCreatesCategoriesAndDefaultList() = runTest {
        assertEquals(12, categories.observeCategories().first().size)
        assertEquals(Wishlist.DEFAULT_ID, lists.observeLists().first().single().wishlist.id)
    }

    @Test
    fun priceHistoryRecordsOnlyChanges() = runTest {
        val id = items.upsert(WishItem(name = "Lamp", price = 100.0, category = firstCategory()))
        val saved = items.getItem(id)!!
        now = 2_000
        items.upsert(saved.copy(note = "desk"))       // no price change
        now = 3_000
        items.upsert(saved.copy(price = 80.0))        // drop
        val history = items.observePriceHistory(id).first()
        assertEquals(listOf(100.0, 80.0), history.map { it.price })
        assertEquals(1_000L, items.getItem(id)!!.createdAt) // createdAt preserved on update
    }

    @Test
    fun newItemSetsInitialPriceIdentityAndPendingSync() = runTest {
        val id = items.upsert(
            WishItem(
                name = "Track pants", price = 440.0, category = firstCategory(),
                link = "https://www.flipkart.com/hrx/p/itmcb3376dd91ea7?pid=TKPH4ZMPYVEPJ87G&lid=X&otracker=search",
            )
        )
        val saved = items.getItem(id)!!
        assertEquals(440.0, saved.initialPrice, 0.0)
        assertNull(saved.previousPrice)
        assertEquals("https://www.flipkart.com/hrx/p/itmcb3376dd91ea7?pid=TKPH4ZMPYVEPJ87G", saved.normalizedUrl)
        assertEquals(
            ProductUrlNormalizer.productHash("https://flipkart.com/other-slug/p/itmcb3376dd91ea7?pid=TKPH4ZMPYVEPJ87G"),
            saved.productHash,
        )
        assertEquals(SyncStatus.PENDING, saved.syncStatus)
    }

    @Test
    fun priceChangeTracksPreviousAndKeepsInitial() = runTest {
        val id = items.upsert(WishItem(name = "Lamp", price = 500.0, category = firstCategory()))
        items.upsert(items.getItem(id)!!.copy(price = 450.0))
        items.upsert(items.getItem(id)!!.copy(note = "desk")) // no price change: previous stays
        val saved = items.getItem(id)!!
        assertEquals(500.0, saved.initialPrice, 0.0)
        assertEquals(500.0, saved.previousPrice!!, 0.0)
        assertEquals(450.0, saved.price, 0.0)
    }

    @Test
    fun linkChangeRecomputesIdentityAndRemovingLinkClearsIt() = runTest {
        val id = items.upsert(WishItem(name = "Phone", price = 1.0, category = firstCategory(), link = "https://amazon.in/dp/B0CHX1W1XY"))
        items.upsert(items.getItem(id)!!.copy(link = "https://amazon.in/dp/B0DK1HNNKH?tag=a-21"))
        assertEquals("https://www.amazon.in/dp/B0DK1HNNKH", items.getItem(id)!!.normalizedUrl)
        items.upsert(items.getItem(id)!!.copy(link = ""))
        assertNull(items.getItem(id)!!.productHash)
    }

    @Test
    fun staleCopyDoesNotOverwriteBackgroundFields() = runTest {
        val id = items.upsert(WishItem(name = "Phone", price = 100.0, category = firstCategory()))
        val stale = items.getItem(id)!!
        // A background price check flags a drop after the editor loaded the item.
        db.openHelper.writableDatabase.execSQL(
            "UPDATE wish_list_items SET has_unread_drop = 1, last_checked_at = 42 WHERE id = ?", arrayOf<Any>(id)
        )
        items.upsert(stale.copy(note = "edited"))
        val saved = items.getItem(id)!!
        assertEquals(true, saved.hasUnreadDrop)
        assertEquals(42L, saved.lastCheckedAt)
        assertEquals("edited", saved.note)
    }

    @Test
    fun shortLinkIsPendingAndScheduledForResolution() = runTest {
        val shortId = items.upsert(WishItem(name = "Converter", price = 599.0, category = firstCategory(), link = "https://amzn.in/d/0iUWQg6V"))
        val plainId = items.upsert(WishItem(name = "Phone", price = 1.0, category = firstCategory(), link = "https://amazon.in/dp/B0CHX1W1XY"))
        assertNull(items.getItem(shortId)!!.normalizedUrl)
        assertEquals(listOf(shortId), scheduled.ids)
        assertEquals(listOf(shortId), items.itemsNeedingLinkResolution(includeUnresolvedShortHashes = false))
        assertEquals("https://www.amazon.in/dp/B0CHX1W1XY", items.getItem(plainId)!!.normalizedUrl)
    }

    @Test
    fun resolvedIdentityIsStoredOnlyForTheUnchangedLink() = runTest {
        val id = items.upsert(WishItem(name = "Converter", price = 599.0, category = firstCategory(), link = "https://amzn.in/d/0iUWQg6V"))
        val resolved = LinkIdentity.of("https://www.amazon.in/dp/B0DK1HNNKH")

        assertEquals(false, items.updateLinkIdentity(id, "https://amzn.in/d/somethingElse", resolved))
        assertNull(items.getItem(id)!!.productHash)

        assertEquals(true, items.updateLinkIdentity(id, "https://amzn.in/d/0iUWQg6V", resolved))
        assertEquals(resolved.productHash, items.getItem(id)!!.productHash)
        assertEquals(emptyList<Long>(), items.itemsNeedingLinkResolution(includeUnresolvedShortHashes = true))
    }

    @Test
    fun legacyShortLinkHashesAreFoundOnlyWhenRequested() = runTest {
        val id = items.upsert(WishItem(name = "Pants", price = 440.0, category = firstCategory(), link = "https://dl.flipkart.com/s/IlOuTYNNNN"))
        items.updateLinkIdentity(id, "https://dl.flipkart.com/s/IlOuTYNNNN", LinkIdentity.cleaned("https://dl.flipkart.com/s/IlOuTYNNNN"))
        assertEquals(emptyList<Long>(), items.itemsNeedingLinkResolution(includeUnresolvedShortHashes = false))
        assertEquals(listOf(id), items.itemsNeedingLinkResolution(includeUnresolvedShortHashes = true))
    }

    @Test
    fun priceDropRaisesUnreadAlertAndRecordsHistory() = runTest {
        val id = items.upsert(WishItem(name = "Converter", price = 599.0, category = firstCategory(), link = "https://amazon.in/dp/B0DK1HNNKH"))
        assertEquals(PriceChange.DROPPED, items.recordPriceCheck(id, 549.0, checkedAt = 5_000))
        val saved = items.getItem(id)!!
        assertEquals(549.0, saved.price, 0.0)
        assertEquals(599.0, saved.previousPrice!!, 0.0)
        assertEquals(599.0, saved.initialPrice, 0.0)
        assertEquals(true, saved.hasUnreadDrop)
        assertEquals(false, saved.isAlertDismissed)
        assertEquals(5_000L, saved.lastCheckedAt)
        assertEquals(listOf(599.0, 549.0), items.observePriceHistory(id).first().map { it.price })
    }

    @Test
    fun newDropResurfacesDismissedAlertAndRiseClearsUnreadDrop() = runTest {
        val id = items.upsert(WishItem(name = "Converter", price = 599.0, category = firstCategory(), link = "https://amazon.in/dp/B0DK1HNNKH"))
        items.recordPriceCheck(id, 549.0, checkedAt = 1)
        db.openHelper.writableDatabase.execSQL("UPDATE wish_list_items SET is_alert_dismissed = 1 WHERE id = ?", arrayOf<Any>(id))

        items.recordPriceCheck(id, 499.0, checkedAt = 2)
        assertEquals(false, items.getItem(id)!!.isAlertDismissed)

        assertEquals(PriceChange.INCREASED, items.recordPriceCheck(id, 579.0, checkedAt = 3))
        val saved = items.getItem(id)!!
        assertEquals(false, saved.hasUnreadDrop)
        assertEquals(499.0, saved.previousPrice!!, 0.0)
    }

    @Test
    fun unchangedOrMissingPriceOnlyUpdatesLastChecked() = runTest {
        val id = items.upsert(WishItem(name = "Lamp", price = 100.0, category = firstCategory(), link = "https://shop.example.com/lamp"))
        assertEquals(PriceChange.UNCHANGED, items.recordPriceCheck(id, 100.0, checkedAt = 7))
        assertEquals(PriceChange.NOT_FOUND, items.recordPriceCheck(id, null, checkedAt = 8))
        val saved = items.getItem(id)!!
        assertEquals(8L, saved.lastCheckedAt)
        assertEquals(100.0, saved.price, 0.0)
        assertNull(saved.previousPrice)
        assertEquals(1, items.observePriceHistory(id).first().size)
    }

    @Test
    fun dueItemsAreUnpurchasedLinkedAndOldestFirst() = runTest {
        val c = firstCategory()
        val never = items.upsert(WishItem(name = "Never checked", price = 1.0, category = c, link = "https://shop.example.com/a"))
        val old = items.upsert(WishItem(name = "Old check", price = 1.0, category = c, link = "https://shop.example.com/b"))
        val recent = items.upsert(WishItem(name = "Recent check", price = 1.0, category = c, link = "https://shop.example.com/c"))
        val bought = items.upsert(WishItem(name = "Bought", price = 1.0, category = c, link = "https://shop.example.com/d"))
        items.upsert(WishItem(name = "No link", price = 1.0, category = c))
        items.recordPriceCheck(old, null, checkedAt = 100)
        items.recordPriceCheck(recent, null, checkedAt = 900)
        items.setPurchased(bought, true)

        assertEquals(listOf(never, old), items.itemsDueForPriceCheck(checkedBefore = 500, limit = 10).map { it.id })
        assertEquals(listOf(never), items.itemsDueForPriceCheck(checkedBefore = 500, limit = 1).map { it.id })

        // Signed in: only what the server can't check itself.
        assertEquals(emptyList<Long>(), items.itemsDueForPriceCheck(500, 10, onlyServerBlocked = true).map { it.id })
        db.itemDao.update(db.itemDao.getEntity(old)!!.copy(serverCheckBlocked = true))
        assertEquals(listOf(old), items.itemsDueForPriceCheck(500, 10, onlyServerBlocked = true).map { it.id })
    }

    @Test
    fun dropAlertCanBeSeenDismissedAndRestored() = runTest {
        val id = items.upsert(WishItem(name = "Pants", price = 453.0, category = firstCategory(), link = "https://shop.example.com/p"))
        items.recordPriceCheck(id, 407.0, checkedAt = 1)
        assertEquals(true, items.getItem(id)!!.hasActiveDropAlert)

        items.dismissDropAlert(id)
        assertEquals(false, items.getItem(id)!!.hasActiveDropAlert)
        items.restoreDropAlert(id)
        assertEquals(true, items.getItem(id)!!.hasActiveDropAlert)

        items.markDropSeen(id)
        val saved = items.getItem(id)!!
        assertEquals(false, saved.hasUnreadDrop)
        assertEquals(false, saved.hasActiveDropAlert)
        assertEquals(407.0, saved.price, 0.0) // the drop itself stays recorded
        assertEquals(SyncStatus.PENDING, saved.syncStatus)
    }

    @Test
    fun findsItemsForTheSameProductAcrossLinkVariants() = runTest {
        val id = items.upsert(WishItem(name = "Converter", price = 599.0, category = firstCategory(), link = "https://www.amazon.in/Ambrane/dp/B0DK1HNNKH/ref=sr_1_1"))
        items.upsert(WishItem(name = "Other", price = 1.0, category = firstCategory(), link = "https://www.amazon.in/dp/B0CHX1W1XY"))

        val hash = LinkIdentity.of("https://amazon.in/dp/B0DK1HNNKH?tag=aff-21&utm_source=share").productHash!!
        assertEquals(listOf(id), items.findByProductHash(hash).map { it.id })
        assertEquals(emptyList<Long>(), items.findByProductHash(LinkIdentity.of("https://shop.example.com/x").productHash!!).map { it.id })
    }

    @Test
    fun deleteAndRestoreKeepsHistory() = runTest {
        val id = items.upsert(WishItem(name = "Lamp", price = 100.0, category = firstCategory()))
        items.upsert(items.getItem(id)!!.copy(price = 90.0))
        val deleted = items.delete(id)!!
        assertNull(items.getItem(id))
        items.restore(deleted)
        assertNotNull(items.getItem(id))
        assertEquals(2, items.observePriceHistory(id).first().size)
    }

    @Test
    fun purchaseToggleSetsTimestamp() = runTest {
        val id = items.upsert(WishItem(name = "Lamp", price = 100.0, category = firstCategory()))
        now = 5_000
        items.setPurchased(id, true)
        assertEquals(5_000L, items.getItem(id)!!.purchasedAt)
        items.setPurchased(id, false)
        assertNull(items.getItem(id)!!.purchasedAt)
    }

    @Test
    fun deletingCategoryReassignsItems() = runTest {
        val all = categories.observeCategories().first()
        val from = all[0]
        val to = all[1]
        val id = items.upsert(WishItem(name = "Lamp", price = 100.0, category = from))
        categories.delete(from, to.id)
        assertEquals(to.id, items.getItem(id)!!.category.id)
        assertEquals(all.size - 1, categories.observeCategories().first().size)
    }

    @Test
    fun deletingListRemovesItsItems() = runTest {
        val listId = lists.upsert(Wishlist(name = "Birthday"))
        val keep = items.upsert(WishItem(name = "A", price = 1.0, category = firstCategory()))
        val gone = items.upsert(WishItem(name = "B", price = 2.0, category = firstCategory(), listId = listId))
        lists.delete(listId)
        assertNotNull(items.getItem(keep))
        assertNull(items.getItem(gone))
    }

    @Test
    fun listSummariesCountOnlyPendingItems() = runTest {
        val c = firstCategory()
        items.upsert(WishItem(name = "A", price = 10.0, category = c))
        val b = items.upsert(WishItem(name = "B", price = 5.0, category = c))
        items.setPurchased(b, true)
        val summary = lists.observeLists().first().single()
        assertEquals(1, summary.pendingCount)
        assertEquals(listOf("INR" to 10.0), summary.pendingTotal.inCurrencies("INR"))
    }

    // --- Sync bookkeeping (v8) -----------------------------------------------------------------

    private suspend fun itemUuid(id: Long) = db.itemDao.getEntity(id)!!.uuid
    private suspend fun deletions() = db.syncDao.getDeletions().map { Triple(it.entityType, it.uuid, it.deletedAt) }

    @Test
    fun seededRowsHaveDistinctServerIds() = runTest {
        val ids = db.categoryDao.getAll().map { it.uuid } + db.wishlistDao.getAll().map { it.uuid }
        assertEquals(ids.size, ids.toSet().size)
        ids.forEach { UUID.fromString(it) }
    }

    @Test
    fun itemKeepsItsServerIdAcrossEdits() = runTest {
        val id = items.upsert(WishItem(name = "Lamp", price = 100.0, category = firstCategory()))
        val uuid = itemUuid(id)
        UUID.fromString(uuid)
        items.upsert(items.getItem(id)!!.copy(price = 90.0, note = "desk"))
        items.setPurchased(id, true)
        assertEquals(uuid, itemUuid(id))
        val other = items.upsert(WishItem(name = "Desk", price = 1.0, category = firstCategory()))
        assertNotEquals(uuid, itemUuid(other))
    }

    @Test
    fun deletingAnItemRecordsItForUpload() = runTest {
        val id = items.upsert(WishItem(name = "Lamp", price = 100.0, category = firstCategory()))
        val uuid = itemUuid(id)
        now = 7_000
        val deleted = items.delete(id)!!
        assertEquals(listOf(Triple("ITEM", uuid, 7_000L)), deletions())

        // Undo brings it back as a new, pending server record.
        now = 8_000
        items.restore(deleted)
        val restored = db.itemDao.getEntity(id)!!
        assertNotEquals(uuid, restored.uuid)
        assertEquals("PENDING", restored.syncStatus)
        assertEquals(8_000L, restored.updatedAt)
    }

    @Test
    fun editingACategoryKeepsItsIdAndMarksItPending() = runTest {
        val before = db.categoryDao.getAll().first()
        db.categoryDao.update(before.copy(syncStatus = "SYNCED"))
        now = 9_000
        categories.upsert(firstCategory().copy(name = "  Renamed "))
        val after = db.categoryDao.getEntity(before.id!!)!!
        assertEquals(before.uuid, after.uuid)
        assertEquals("Renamed", after.name)
        assertEquals(before.createdAt, after.createdAt)
        assertEquals(9_000L, after.updatedAt)
        assertEquals("PENDING", after.syncStatus)

        val newId = categories.upsert(Category(name = "Books", color = 1, iconKey = "other"))
        val created = db.categoryDao.getEntity(newId)!!
        assertEquals(9_000L, created.createdAt)
        assertNotEquals(before.uuid, created.uuid)
    }

    @Test
    fun deletingACategoryRecordsItAndTouchesMovedItems() = runTest {
        val all = categories.observeCategories().first()
        val from = all[0]
        val fromUuid = db.categoryDao.getEntity(from.id)!!.uuid
        val id = items.upsert(WishItem(name = "Lamp", price = 100.0, category = from))
        now = 4_000
        categories.delete(from, all[1].id)
        assertEquals(listOf(Triple("CATEGORY", fromUuid, 4_000L)), deletions())
        assertEquals(4_000L, db.itemDao.getEntity(id)!!.updatedAt)
    }

    @Test
    fun editingAListKeepsItsIdAndMarksItPending() = runTest {
        val listId = lists.upsert(Wishlist(name = "Birthday", createdAt = 500))
        val created = db.wishlistDao.getEntity(listId)!!
        assertEquals("PENDING", created.syncStatus)
        assertEquals(now, created.updatedAt)
        db.wishlistDao.update(created.copy(syncStatus = "SYNCED"))

        now = 6_000
        lists.upsert(Wishlist(id = listId, name = "Bday", createdAt = 999, sortIndex = created.sortIndex))
        val edited = db.wishlistDao.getEntity(listId)!!
        assertEquals(created.uuid, edited.uuid)
        assertEquals(500L, edited.createdAt) // creation time can't be changed by an edit
        assertEquals(6_000L, edited.updatedAt)
        assertEquals("PENDING", edited.syncStatus)
    }

    @Test
    fun deletingAListRecordsItAndItsItems() = runTest {
        val listId = lists.upsert(Wishlist(name = "Birthday"))
        val listUuid = db.wishlistDao.getEntity(listId)!!.uuid
        val a = items.upsert(WishItem(name = "A", price = 1.0, category = firstCategory(), listId = listId))
        val b = items.upsert(WishItem(name = "B", price = 2.0, category = firstCategory(), listId = listId))
        items.upsert(WishItem(name = "Elsewhere", price = 3.0, category = firstCategory()))
        val itemUuids = setOf(itemUuid(a), itemUuid(b))
        now = 3_000
        lists.delete(listId)
        assertEquals(
            (itemUuids.map { Triple("ITEM", it, 3_000L) } + Triple("LIST", listUuid, 3_000L)).toSet(),
            deletions().toSet(),
        )
    }

    @Test
    fun syncStateDefaultsToNothingAndIsStored() = runTest {
        assertNull(db.syncDao.getState())
        db.syncDao.setState(SyncStateEntity(changeCursor = 42, accountUid = "uid-1"))
        db.syncDao.setState(SyncStateEntity(changeCursor = 43, accountUid = "uid-1"))
        assertEquals(SyncStateEntity(changeCursor = 43, accountUid = "uid-1"), db.syncDao.getState())
    }
}
