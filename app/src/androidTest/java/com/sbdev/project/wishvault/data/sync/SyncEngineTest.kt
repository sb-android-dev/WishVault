package com.sbdev.project.wishvault.data.sync

import java.io.IOException
import com.sbdev.project.wishvault.data.remote.PricePointDto
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sbdev.project.wishvault.data.local.PendingPriceObservationEntity
import com.sbdev.project.wishvault.data.local.SeedCallback
import com.sbdev.project.wishvault.data.local.SyncStateEntity
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import com.sbdev.project.wishvault.data.local.clearAndSeed
import com.sbdev.project.wishvault.data.remote.ApiError
import com.sbdev.project.wishvault.data.repository.RoomCategoryRepository
import com.sbdev.project.wishvault.data.repository.RoomWishItemRepository
import com.sbdev.project.wishvault.data.repository.RoomWishlistRepository
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.domain.auth.AuthUser
import com.sbdev.project.wishvault.domain.auth.SignInResult
import com.sbdev.project.wishvault.domain.model.Category
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.domain.model.Wishlist
import com.sbdev.project.wishvault.domain.url.LinkResolutionScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SyncEngineTest {

    private lateinit var db: WishlistDatabase
    private val server = FakeSyncServer()
    private var now = System.currentTimeMillis()
    private val clock = com.sbdev.project.wishvault.data.repository.Clock { now }

    private class FakeAuth : AuthRepository {
        override val currentUser = MutableStateFlow<AuthUser?>(AuthUser("uid-1", "a@b.c", null, null))
        override suspend fun signInWithGoogle(idToken: String) = SignInResult.Success
        override suspend fun signOut() { currentUser.value = null }
    }

    private val auth = FakeAuth()
    private lateinit var engine: SyncEngine
    private lateinit var items: RoomWishItemRepository
    private lateinit var categories: RoomCategoryRepository
    private lateinit var lists: RoomWishlistRepository

    private val noResolution = object : LinkResolutionScheduler {
        override fun schedule(itemId: Long) = Unit
        override fun schedulePending() = Unit
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, WishlistDatabase::class.java).addCallback(SeedCallback).build()
        engine = SyncEngine(db, server, auth, clock) { db.clearAndSeed() }
        items = RoomWishItemRepository(db, clock, noResolution)
        categories = RoomCategoryRepository(db, clock)
        lists = RoomWishlistRepository(db, clock)
    }

    @After
    fun tearDown() = db.close()

    private suspend fun firstCategory(): Category = categories.observeCategories().first().first()
    private suspend fun defaultListUuid() = db.wishlistDao.getEntity(Wishlist.DEFAULT_ID)!!.uuid
    private suspend fun synced(): SyncOutcome.Synced = engine.sync() as SyncOutcome.Synced
    private suspend fun addItem(name: String, price: Double = 10.0, listId: Long = Wishlist.DEFAULT_ID): Long {
        now += 1_000
        return items.upsert(WishItem(name = name, price = price, category = firstCategory(), listId = listId))
    }

    @Test
    fun firstSyncUploadsListsThenCategoriesThenItemsAndMarksThemSynced() = runTest {
        val id = addItem("Lamp")
        val categoryCount = db.categoryDao.getAll().size

        val outcome = synced()

        assertEquals(1 + categoryCount + 1, outcome.uploaded)
        assertEquals(0, outcome.rejected)
        val puts = server.calls.filter { it.startsWith("PUT") }
        assertTrue(puts.first().startsWith("PUT list"))
        assertTrue(puts.last().startsWith("PUT item"))
        assertTrue(puts.indexOfLast { it.startsWith("PUT category") } < puts.indexOfFirst { it.startsWith("PUT item") })

        assertEquals("SYNCED", db.itemDao.getEntity(id)!!.syncStatus)
        assertTrue(db.categoryDao.getAll().all { it.syncStatus == "SYNCED" })
        assertTrue(db.wishlistDao.getAll().all { it.syncStatus == "SYNCED" })
        val item = server.items.getValue(db.itemDao.getEntity(id)!!.uuid)
        assertEquals(defaultListUuid(), item.listId)
        assertEquals(db.categoryDao.getAll().first().uuid, item.categoryId)

        val state = db.syncDao.getState()!!
        assertEquals("uid-1", state.accountUid)
        assertTrue(state.changeCursor > 0)

        // Nothing changed: nothing uploaded, and our own echo doesn't change anything.
        server.calls.clear()
        assertEquals(0, synced().uploaded)
        assertTrue(server.calls.none { it.startsWith("PUT") })
        assertEquals("SYNCED", db.itemDao.getEntity(id)!!.syncStatus)
    }

    @Test
    fun anEditDuringUploadStaysPendingAndGoesNextTime() = runTest {
        val id = addItem("Lamp")
        val uuid = db.itemDao.getEntity(id)!!.uuid
        server.beforePut = { putId ->
            if (putId == uuid) {
                server.beforePut = {}
                now += 1_000
                items.upsert(items.getItem(id)!!.copy(note = "edited meanwhile"))
            }
        }

        synced()
        assertEquals("PENDING", db.itemDao.getEntity(id)!!.syncStatus)
        assertEquals("", server.items.getValue(uuid).note)

        synced()
        assertEquals("SYNCED", db.itemDao.getEntity(id)!!.syncStatus)
        assertEquals("edited meanwhile", server.items.getValue(uuid).note)
    }

    @Test
    fun localDeletesAreUploadedOnce() = runTest {
        val id = addItem("Lamp")
        synced()
        val uuid = db.itemDao.getEntity(id)!!.uuid

        now += 1_000
        items.delete(id)
        synced()

        assertEquals(now, server.items.getValue(uuid).deletedAt)
        assertTrue(db.syncDao.getDeletions().isEmpty())
        assertNull(db.itemDao.getByUuid(uuid)) // the echoed tombstone doesn't resurrect anything
    }

    @Test
    fun deletingAListDeletesItOnTheServerWithItsItems() = runTest {
        now += 1_000
        val listId = lists.upsert(Wishlist(name = "Birthday"))
        val itemId = addItem("Cake", listId = listId)
        synced()
        val listUuid = db.wishlistDao.getEntity(listId)!!.uuid
        val itemUuid = db.itemDao.getEntity(itemId)!!.uuid

        now += 1_000
        lists.delete(listId)
        synced()

        assertNotNull(server.lists.getValue(listUuid).deletedAt)
        assertNotNull(server.items.getValue(itemUuid).deletedAt)
    }

    @Test
    fun pullsNewDataFromOtherDevices() = runTest {
        server.serverList("L1", "From tablet", updatedAt = now - 5_000)
        server.serverCategory("C1", "Books", updatedAt = now - 5_000)
        server.serverItem("I1", listId = "L1", name = "Novel", price = 299.0, updatedAt = now - 4_000, categoryId = "C1")

        val outcome = synced()

        assertTrue(outcome.downloaded >= 3) // plus the echo of what this phone uploaded
        val list = db.wishlistDao.getByUuid("L1")!!
        val category = db.categoryDao.getByUuid("C1")!!
        val item = db.itemDao.getByUuid("I1")!!
        assertEquals("From tablet", list.name)
        assertEquals(list.id, item.listId)
        assertEquals(category.id, item.categoryId)
        assertEquals(299.0, item.price, 0.0)
        assertEquals("SYNCED", item.syncStatus)
        assertEquals(listOf(299.0), db.priceHistoryDao.get(item.id!!).map { it.price })
        assertEquals("Novel", items.getItem(item.id!!)!!.name)
    }

    @Test
    fun pullsInPagesAndStoresTheCursor() = runTest {
        server.serverList("L1", "Big list", updatedAt = now - 10_000)
        repeat(5) { server.serverItem("I$it", "L1", "Item $it", 1.0, updatedAt = now - 9_000 + it) }
        server.pageSizeOverride = 2

        synced()

        repeat(5) { assertNotNull(db.itemDao.getByUuid("I$it")) }
        val pulls = server.calls.count { it.startsWith("GET changes") }
        assertTrue("expected several pages, got $pulls", pulls >= 3)
        val cursor = db.syncDao.getState()!!.changeCursor
        server.calls.clear()
        synced()
        assertEquals(listOf("GET changes $cursor"), server.calls.filter { it.startsWith("GET") })
    }

    @Test
    fun aPullThatFailsMidwayResumesFromTheLastPageItApplied() = runTest {
        synced() // signed in, nothing to pull yet
        server.serverList("L1", "Big list", updatedAt = now - 10_000)
        repeat(5) {
            server.serverItem("I$it", "L1", "Item $it", 1.0 + it, updatedAt = now - 9_000 + it)
            server.history["I$it"] = listOf(PricePointDto(2.0 + it, now - 20_000), PricePointDto(1.0 + it, now - 9_000 + it))
        }
        server.pageSizeOverride = 2
        val start = db.syncDao.getState()!!.changeCursor
        var pulls = 0
        server.beforeChanges = { server.failWith = if (++pulls == 2) ApiError.Network(IOException("dropped")) else null }

        assertTrue(engine.sync() is SyncOutcome.Failed)
        val cursor = db.syncDao.getState()!!.changeCursor
        assertTrue("the first page was kept", cursor > start)
        assertNotNull(db.wishlistDao.getByUuid("L1"))

        server.calls.clear()
        synced()

        assertEquals("GET changes $cursor", server.calls.first { it.startsWith("GET changes") })
        repeat(5) {
            val id = db.itemDao.getByUuid("I$it")!!.id!!
            assertEquals("item $it has the server's history", listOf(2.0 + it, 1.0 + it), db.priceHistoryDao.get(id).map { p -> p.price })
        }
    }

    @Test
    fun pullingTheSamePageAgainChangesNothing() = runTest {
        server.serverList("L1", "Big list", updatedAt = now - 10_000)
        repeat(3) { server.serverItem("I$it", "L1", "Item $it", 1.0 + it, updatedAt = now - 9_000 + it) }
        synced()
        val before = db.itemDao.getAll().map { it.item to db.priceHistoryDao.get(it.item.id!!).size }

        // As after a crash between applying a page and storing the cursor.
        db.syncDao.setState(db.syncDao.getState()!!.copy(changeCursor = 0))
        synced()

        assertEquals(before, db.itemDao.getAll().map { it.item to db.priceHistoryDao.get(it.item.id!!).size })
    }

    @Test
    fun newerServerEditWinsOverAnOlderLocalEdit() = runTest {
        val id = addItem("Lamp")
        synced()
        val uuid = db.itemDao.getEntity(id)!!.uuid

        now += 1_000
        items.upsert(items.getItem(id)!!.copy(name = "Lamp (phone)")) // older
        val serverItem = server.items.getValue(uuid)
        server.items[uuid] = serverItem.copy(name = "Lamp (tablet)", updatedAt = now + 5_000, changeSeq = serverItem.changeSeq + 100)

        synced()

        val local = db.itemDao.getEntity(id)!!
        assertEquals("Lamp (tablet)", local.name)
        assertEquals("SYNCED", local.syncStatus)
        assertEquals("Lamp (tablet)", server.items.getValue(uuid).name)
    }

    @Test
    fun newerLocalEditWinsOverAnOlderServerEdit() = runTest {
        val id = addItem("Lamp")
        synced()
        val uuid = db.itemDao.getEntity(id)!!.uuid
        server.serverItem(uuid, defaultListUuid(), "Lamp (tablet)", 10.0, updatedAt = now + 1_000)

        now += 5_000
        items.upsert(items.getItem(id)!!.copy(name = "Lamp (phone)"))
        synced()

        assertEquals("Lamp (phone)", db.itemDao.getEntity(id)!!.name)
        assertEquals("Lamp (phone)", server.items.getValue(uuid).name)
    }

    @Test
    fun anOfflineRenameKeepsAPriceTheServerFoundMeanwhile() = runTest {
        val id = addItem("Lamp", price = 1_000.0)
        synced()
        val uuid = db.itemDao.getEntity(id)!!.uuid
        server.serverPrice(uuid, 800.0, at = now + 2_000)

        now += 5_000 // renamed after the server's check, before hearing of it
        items.upsert(items.getItem(id)!!.copy(name = "Desk lamp"))
        synced()

        val local = db.itemDao.getEntity(id)!!
        assertEquals("Desk lamp", local.name)
        assertEquals(800.0, local.price, 0.0)
        assertEquals("SYNCED", local.syncStatus)
        assertEquals("Desk lamp", server.items.getValue(uuid).name)
        assertEquals(800.0, server.items.getValue(uuid).currentPrice!!, 0.0)
    }

    @Test
    fun aPriceFoundHereKeepsARenameFromAnotherDevice() = runTest {
        val id = addItem("Lamp", price = 1_000.0)
        synced()
        val uuid = db.itemDao.getEntity(id)!!.uuid
        val serverItem = server.items.getValue(uuid)
        server.items[uuid] = serverItem.copy(name = "Lamp (tablet)", updatedAt = now + 1_000, changeSeq = serverItem.changeSeq + 100)

        items.recordPriceCheck(id, 800.0, checkedAt = now + 5_000)
        assertEquals("the check doesn't move the user's edit time", now, db.itemDao.getEntity(id)!!.updatedAt)
        synced()

        val local = db.itemDao.getEntity(id)!!
        assertEquals("Lamp (tablet)", local.name)
        assertEquals(800.0, local.price, 0.0)
        assertEquals("SYNCED", local.syncStatus)
        assertEquals("Lamp (tablet)", server.items.getValue(uuid).name)
        assertEquals(800.0, server.items.getValue(uuid).currentPrice!!, 0.0)
    }

    @Test
    fun aLateOfflineEditDoesNotRollBackANewerServerPrice() = runTest {
        val id = addItem("Lamp", price = 1_000.0)
        synced()
        val uuid = db.itemDao.getEntity(id)!!.uuid
        server.serverPrice(uuid, 800.0, at = now + 1_000)

        now += 60_000
        items.upsert(items.getItem(id)!!.copy(note = "for the desk"))
        synced()

        assertEquals(800.0, server.items.getValue(uuid).currentPrice!!, 0.0)
        assertEquals("for the desk", server.items.getValue(uuid).note)
        assertEquals(800.0, db.itemDao.getEntity(id)!!.price, 0.0)
    }

    @Test
    fun aPriceTypedHereAfterTheServersWins() = runTest {
        val id = addItem("Lamp", price = 1_000.0)
        synced()
        val uuid = db.itemDao.getEntity(id)!!.uuid
        server.serverPrice(uuid, 800.0, at = now + 1_000)

        now += 60_000
        items.upsert(items.getItem(id)!!.copy(price = 700.0))
        synced()

        assertEquals(700.0, server.items.getValue(uuid).currentPrice!!, 0.0)
        assertEquals(700.0, db.itemDao.getEntity(id)!!.price, 0.0)
        assertEquals("SYNCED", db.itemDao.getEntity(id)!!.syncStatus)
    }

    @Test
    fun aLocalDeleteLosesToANewerEditElsewhereAndTheItemComesBack() = runTest {
        val id = addItem("Lamp")
        synced()
        val uuid = db.itemDao.getEntity(id)!!.uuid
        val serverItem = server.items.getValue(uuid)
        server.items[uuid] = serverItem.copy(name = "Lamp (tablet)", updatedAt = now + 5_000, changeSeq = serverItem.changeSeq + 100)

        now += 1_000
        items.delete(id)
        synced()

        val back = db.itemDao.getByUuid(uuid)
        assertNotNull(back)
        assertEquals("Lamp (tablet)", back!!.name)
        assertNull(server.items.getValue(uuid).deletedAt)
    }

    @Test
    fun deletesFromOtherDevicesAreApplied() = runTest {
        val gone = addItem("Gone")
        val kept = addItem("Kept")
        synced()
        val goneUuid = db.itemDao.getEntity(gone)!!.uuid
        server.items[goneUuid] = server.items.getValue(goneUuid).copy(deletedAt = now + 1, updatedAt = now + 1, changeSeq = 10_000)

        synced()

        assertNull(db.itemDao.getEntity(gone))
        assertNotNull(db.itemDao.getEntity(kept))
    }

    @Test
    fun aListDeletedElsewhereGoesWithItsItemsButTheDefaultListStays() = runTest {
        server.serverList("L1", "Tablet list", updatedAt = now - 5_000)
        server.serverItem("I1", "L1", "Thing", 1.0, updatedAt = now - 5_000)
        synced()
        assertNotNull(db.itemDao.getByUuid("I1"))

        server.serverList("L1", "Tablet list", updatedAt = now + 1, deletedAt = now + 1)
        server.serverList(defaultListUuid(), "My Wishlist", updatedAt = now + 1, deletedAt = now + 1)
        now += 10
        synced()

        assertNull(db.wishlistDao.getByUuid("L1"))
        assertNull(db.itemDao.getByUuid("I1"))
        // The phone's default list is uploaded again instead of being deleted.
        assertNotNull(db.wishlistDao.getEntity(Wishlist.DEFAULT_ID))
        synced()
        assertNull(server.lists.getValue(defaultListUuid()).deletedAt)
    }

    @Test
    fun aCategoryDeletedElsewhereMovesItsItemsLocally() = runTest {
        val category = firstCategory()
        val id = addItem("Lamp")
        synced()
        val categoryUuid = db.categoryDao.getEntity(category.id)!!.uuid
        val existing = server.categories.getValue(categoryUuid)
        server.categories[categoryUuid] = existing.copy(deletedAt = now + 1, updatedAt = now + 1, changeSeq = 10_000)

        synced()

        assertNull(db.categoryDao.getByUuid(categoryUuid))
        val moved = db.itemDao.getEntity(id)!!
        assertTrue(moved.categoryId != category.id)
        assertNotNull(db.categoryDao.getEntity(moved.categoryId))
    }

    @Test
    fun aRejectedRowDoesNotBlockTheOthers() = runTest {
        val bad = addItem("Bad")
        db.itemDao.update(db.itemDao.getEntity(bad)!!.copy(name = "   "))
        val good = addItem("Good")

        val outcome = synced()

        assertEquals(1, outcome.rejected)
        assertEquals("PENDING", db.itemDao.getEntity(bad)!!.syncStatus)
        assertEquals("SYNCED", db.itemDao.getEntity(good)!!.syncStatus)
    }

    @Test
    fun aNetworkFailureStopsAndKeepsEverythingPending() = runTest {
        val id = addItem("Lamp")
        server.failWith = FakeSyncServer.offline

        val outcome = engine.sync()

        assertTrue(outcome is SyncOutcome.Failed && outcome.error is ApiError.Network)
        assertEquals("PENDING", db.itemDao.getEntity(id)!!.syncStatus)
        assertNull(db.syncDao.getState()) // not tied to the account until its data could be read

        server.failWith = null
        synced()
        assertEquals("SYNCED", db.itemDao.getEntity(id)!!.syncStatus)
    }

    @Test
    fun doesNothingWhenSignedOut() = runTest {
        addItem("Lamp")
        auth.currentUser.value = null
        assertEquals(SyncOutcome.NotSignedIn, engine.sync())
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun anotherAccountsLeftoverDataIsClearedBeforeSyncing() = runTest {
        val id = addItem("Someone else's lamp")
        db.syncDao.setState(SyncStateEntity(changeCursor = 99, accountUid = "someone-else"))

        synced()

        assertNull(db.itemDao.getEntity(id))
        assertTrue(server.items.isEmpty())
        assertEquals("uid-1", db.syncDao.getState()!!.accountUid)
        // Fresh defaults were uploaded to this account.
        assertEquals(db.categoryDao.getAll().size, server.categories.size)
    }

    @Test
    fun localPhotosStayOnThePhone() = runTest {
        now += 1_000
        val id = items.upsert(WishItem(name = "Lamp", price = 1.0, category = firstCategory(), imageUrl = "file:///data/photo.jpg"))
        synced()
        val uuid = db.itemDao.getEntity(id)!!.uuid
        assertNull(server.items.getValue(uuid).imageUrl)
        assertEquals("file:///data/photo.jpg", db.itemDao.getEntity(id)!!.imageUrl)
    }

    @Test
    fun queuedPriceReadsAreUploadedAfterTheItemsAndCleared() = runTest {
        val id = addItem("Lamp")
        val uuid = db.itemDao.getEntity(id)!!.uuid
        db.syncDao.addObservation(PendingPriceObservationEntity(itemUuid = uuid, price = 9.0, currency = "INR", checkedAt = 50, source = "CHECK"))
        db.syncDao.addObservation(PendingPriceObservationEntity(itemUuid = uuid, price = null, currency = null, checkedAt = 60, source = "CHECK"))

        synced()

        assertEquals(listOf(9.0, null), server.observations.map { it.price })
        assertEquals(uuid, server.observations.first().itemId)
        val put = server.calls.indexOfFirst { it == "PUT item Lamp" }
        val post = server.calls.indexOfFirst { it.startsWith("POST observations") }
        assertTrue("items exist on the server before their prices", put in 0 until post)
        assertTrue(db.syncDao.getObservations(100).isEmpty())
    }

    @Test
    fun queuedPriceReadsStayWhileOffline() = runTest {
        db.syncDao.addObservation(PendingPriceObservationEntity(itemUuid = "i1", price = 9.0, currency = "INR", checkedAt = 50, source = "PREVIEW"))
        server.failWith = FakeSyncServer.offline
        engine.sync()
        assertEquals(1, db.syncDao.getObservations(100).size)

        server.failWith = null
        synced()
        assertTrue(db.syncDao.getObservations(100).isEmpty())
        assertEquals("PREVIEW", server.observations.single().source)
    }
}
