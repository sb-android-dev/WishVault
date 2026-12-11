package com.sbdev.project.wishvault.data.sync

import org.junit.Assert.assertNotEquals
import com.sbdev.project.wishvault.data.repository.RoomWishlistRepository
import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sbdev.project.wishvault.data.backup.FileBackupRepository
import com.sbdev.project.wishvault.data.local.SeedCallback
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import com.sbdev.project.wishvault.data.local.clearAndSeed
import com.sbdev.project.wishvault.data.push.DeviceRemote
import com.sbdev.project.wishvault.data.push.PushRegistration
import com.sbdev.project.wishvault.data.push.PushTokenSource
import com.sbdev.project.wishvault.data.push.PushTokenStore
import com.sbdev.project.wishvault.data.push.RegisteredToken
import com.sbdev.project.wishvault.data.remote.ApiError
import com.sbdev.project.wishvault.data.remote.ApiResult
import com.sbdev.project.wishvault.data.remote.PricePointDto
import com.sbdev.project.wishvault.data.repository.Clock
import com.sbdev.project.wishvault.data.repository.RoomCategoryRepository
import com.sbdev.project.wishvault.data.repository.RoomWishItemRepository
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.domain.auth.AuthUser
import com.sbdev.project.wishvault.domain.auth.SignInResult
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
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** First sign-in merge, sign-out and restore, with two "phones" sharing one fake server. */
@RunWith(AndroidJUnit4::class)
class AccountTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = FakeSyncServer()
    private var now = System.currentTimeMillis()
    private val clock = Clock { now }

    private class FakeAuth(uid: String?) : AuthRepository {
        override val currentUser = MutableStateFlow(uid?.let { AuthUser(it, null, null, null) })
        override suspend fun signInWithGoogle(idToken: String) = SignInResult.Success
        override suspend fun signOut() { currentUser.value = null }
    }

    private val noResolution = object : LinkResolutionScheduler {
        override fun schedule(itemId: Long) = Unit
        override fun schedulePending() = Unit
    }

    private inner class Phone(uid: String? = "uid-1") {
        val db: WishlistDatabase = Room.inMemoryDatabaseBuilder(context, WishlistDatabase::class.java).addCallback(SeedCallback).build()
        val auth = FakeAuth(uid)
        val engine = SyncEngine(db, server, auth, clock) { db.clearAndSeed() }
        val items = RoomWishItemRepository(db, clock, noResolution)
        val categories = RoomCategoryRepository(db, clock)
        val lists = RoomWishlistRepository(db, clock)
        /** What the server answers to `DELETE /me`. */
        var deleteAnswer: ApiResult<Unit> = ApiResult.Success(Unit)
        var deleteCalls = 0
        val session = AccountSession(engine, auth, db, PushRegistration(NoDevices, NoTokens, NoStore, auth) { null }) {
            deleteCalls++
            deleteAnswer
        }

        suspend fun add(name: String, link: String = "", price: Double = 10.0, listId: Long = Wishlist.DEFAULT_ID): Long {
            now += 1_000
            val category = categories.observeCategories().first().first()
            return items.upsert(WishItem(name = name, price = price, category = category, link = link, listId = listId))
        }

        suspend fun sync() = engine.sync() as SyncOutcome.Synced
    }

    private object NoDevices : DeviceRemote {
        override suspend fun registerDeviceToken(token: String, deviceModel: String?) = ApiResult.Success(Unit)
        override suspend fun unregisterDeviceToken(token: String) = ApiResult.Success(Unit)
    }

    private object NoTokens : PushTokenSource {
        override suspend fun token(): String? = null
        override suspend fun deleteToken() = Unit
    }

    private object NoStore : PushTokenStore {
        override suspend fun get(): RegisteredToken? = null
        override suspend fun set(value: RegisteredToken?) = Unit
    }

    private val phones = mutableListOf<Phone>()
    private fun phone(uid: String? = "uid-1") = Phone(uid).also { phones += it }

    private companion object {
        const val PHONE_LINK = "https://www.amazon.in/dp/B0CHX1W1XY"
    }

    @After
    fun tearDown() = phones.forEach { it.db.close() }

    private fun liveItems() = server.items.values.filter { it.deletedAt == null }

    @Test
    fun deletingTheAccountSignsOutAndClearsThePhone() = runTest {
        val a = phone()
        a.add("Phone", link = PHONE_LINK)
        a.add("Socks")
        a.sync()

        assertTrue(a.session.deleteAccount() is ApiResult.Success)

        assertEquals(1, a.deleteCalls)
        assertEquals(null, a.auth.currentUser.value)
        assertTrue("items are gone", a.db.itemDao.getAll().isEmpty())
    }

    @Test
    fun anAccountDeletedOnAnotherPhoneIsClearedHereToo() = runTest {
        val a = phone()
        a.add("Phone", link = PHONE_LINK)
        a.sync()
        val signal = AccountDeletedSignal()
        AccountDeletionWatcher(signal, a.auth, a.session, backgroundScope).start()
        testScheduler.runCurrent()

        signal.raise() // the API client got 410 Gone
        testScheduler.runCurrent()

        assertEquals(null, a.auth.currentUser.value)
        assertTrue(a.db.itemDao.getAll().isEmpty())
        assertEquals("the server isn't asked to delete it again", 0, a.deleteCalls)
    }

    @Test
    fun aFailedDeletionChangesNothingOnThePhone() = runTest {
        val a = phone()
        a.add("Phone", link = PHONE_LINK)
        a.sync()
        a.deleteAnswer = ApiResult.Failure(ApiError.Network(java.io.IOException("offline")))

        assertTrue(a.session.deleteAccount() is ApiResult.Failure)

        assertEquals("uid-1", a.auth.currentUser.value?.uid)
        assertEquals(listOf("Phone"), a.db.itemDao.getAll().map { it.item.name })
    }

    @Test
    fun aSecondPhoneMergesIntoTheAccountWithoutDuplicates() = runTest {
        val a = phone()
        a.add("Phone", link = "https://www.amazon.in/dp/B0CHX1W1XY")
        a.add("Socks")
        a.sync()
        val categoriesAfterA = server.categories.size
        val listsAfterA = server.lists.size

        // Phone B saved the same product (different link form) and its own items before signing in.
        val b = phone()
        b.add("Phone (B)", link = "https://www.amazon.in/Phone/dp/B0CHX1W1XY/ref=sr_1_1?tag=x-21")
        b.add("socks ") // same name, no link, same (default) list
        b.add("Lamp")
        b.sync()

        assertEquals("default categories and list are shared", categoriesAfterA, server.categories.size)
        assertEquals(listsAfterA, server.lists.size)
        assertEquals(listOf("Lamp", "Phone (B)", "socks"), liveItems().map { it.name.trim() }.sorted())

        // B now holds the whole account, under the account's IDs.
        val bItems = b.db.itemDao.getAll().map { it.item }
        assertEquals(3, bItems.size)
        assertTrue(bItems.all { it.syncStatus == "SYNCED" && it.uuid in server.items })
        assertEquals(server.lists.keys, b.db.wishlistDao.getAll().map { it.uuid }.toSet())
        assertEquals(server.categories.keys, b.db.categoryDao.getAll().map { it.uuid }.toSet())

        // And A gets B's changes on its next sync.
        a.sync()
        assertEquals(setOf("Lamp", "Phone (B)", "socks"), a.db.itemDao.getAll().map { it.item.name }.toSet())
    }

    @Test
    fun anItemDeletedFromTheAccountIsNotTakenOver() = runTest {
        val a = phone()
        val gone = a.add("Phone", link = PHONE_LINK)
        a.sync()
        val goneUuid = a.db.itemDao.getEntity(gone)!!.uuid
        now += 1_000
        a.items.delete(gone)
        a.sync()

        val b = phone()
        val kept = b.add("Phone (B)", link = PHONE_LINK)
        b.sync()

        val keptUuid = b.db.itemDao.getEntity(kept)!!.uuid
        assertNotEquals(goneUuid, keptUuid)
        assertNotNull(server.items.getValue(goneUuid).deletedAt)
        assertEquals(listOf("Phone (B)"), liveItems().map { it.name })
    }

    @Test
    fun onlyItemsWithoutALinkInTheSameListMatchByName() = runTest {
        val a = phone()
        a.add("Socks", link = "https://shop.example.com/socks")
        val birthday = a.lists.upsert(Wishlist(name = "Birthday"))
        a.add("Lamp", listId = birthday)
        a.sync()

        val b = phone()
        b.add("socks") // no link: not the linked one
        b.add("lamp") // the default list, not Birthday
        b.sync()

        assertEquals(listOf("Lamp", "Socks", "lamp", "socks"), liveItems().map { it.name }.sorted())
        assertEquals(4, b.db.itemDao.getAll().size)
    }

    @Test
    fun twoCopiesOfOneProductOnAPhoneTakeOverOnlyOneOfTheAccounts() = runTest {
        val a = phone()
        a.add("Phone", link = PHONE_LINK)
        a.sync()

        val b = phone()
        b.add("Phone (B1)", link = PHONE_LINK)
        b.add("Phone (B2)", link = "https://www.amazon.in/Phone/dp/B0CHX1W1XY")
        b.sync()

        assertEquals(2, liveItems().size)
        val bItems = b.db.itemDao.getAll().map { it.item }
        assertEquals(2, bItems.size)
        assertTrue(bItems.all { it.syncStatus == "SYNCED" && it.uuid in server.items })
    }

    @Test
    fun theAccountsNewerVersionOfAMatchedItemWins() = runTest {
        val b = phone()
        b.add("Phone (B)", link = PHONE_LINK, price = 900.0) // saved on B first, before signing in

        val a = phone()
        a.add("Phone (A)", link = PHONE_LINK, price = 850.0)
        a.sync()
        b.sync()

        val item = b.db.itemDao.getAll().single().item
        assertEquals("Phone (A)", item.name)
        assertEquals(850.0, item.price, 0.0)
        assertEquals("SYNCED", item.syncStatus)
        assertEquals(listOf("Phone (A)"), liveItems().map { it.name })
    }

    @Test
    fun theAccountsCategoryWinsOverTheFreshDefault() = runTest {
        val a = phone()
        a.sync()
        val books = a.db.categoryDao.getAll().first { it.name == "Books" }
        now += 1_000
        a.categories.upsert(a.categories.observeCategories().first().first { it.name == "Books" }.copy(iconKey = "travel"))
        a.sync()

        now += 1_000 // B installs later, so its default "Books" is newer, but the account's wins
        val b = phone()
        b.sync()

        assertEquals("travel", b.db.categoryDao.getByUuid(books.uuid)!!.icon)
        assertEquals("travel", server.categories.getValue(books.uuid).icon)
    }

    @Test
    fun downloadedItemsGetTheirPriceHistory() = runTest {
        val a = phone()
        a.add("Phone", price = 900.0)
        a.sync()
        val uuid = server.items.keys.single()
        server.history[uuid] = listOf(PricePointDto(1000.0, now - 3_000), PricePointDto(950.0, now - 2_000), PricePointDto(900.0, now - 1_000))

        val b = phone()
        b.sync()

        val id = b.db.itemDao.getByUuid(uuid)!!.id!!
        assertEquals(listOf(1000.0, 950.0, 900.0), b.db.priceHistoryDao.get(id).map { it.price })
        // Only new items are fetched; a later sync doesn't ask again.
        server.calls.clear()
        b.sync()
        assertTrue(server.calls.none { it.startsWith("GET history") })
    }

    @Test
    fun signOutUploadsThenClearsThePhone() = runTest {
        val a = phone()
        a.sync()
        val id = a.add("Lamp")

        val check = a.session.prepareSignOut()
        assertEquals(SignOutCheck(unsyncedChanges = 0, localPhotos = 0), check)
        assertNotNull(server.items[a.db.itemDao.getEntity(id)!!.uuid])

        a.session.signOut()
        assertNull(a.auth.currentUser.value)
        assertTrue(a.db.itemDao.getAll().isEmpty())
        assertNull(a.db.syncDao.getState())
        assertEquals(1, a.db.wishlistDao.getAll().size) // fresh defaults
        assertTrue(a.db.categoryDao.getAll().isNotEmpty())

        // Signing in again brings the wishlist back, without duplicating the defaults.
        val categories = server.categories.size
        a.auth.currentUser.value = AuthUser("uid-1", null, null, null)
        a.sync()
        assertEquals(listOf("Lamp"), a.db.itemDao.getAll().map { it.item.name })
        assertEquals(categories, server.categories.size)
    }

    @Test
    fun signOutReportsWhatCouldNotBeUploaded() = runTest {
        val a = phone()
        a.sync()
        a.add("Lamp")
        now += 1_000
        a.items.upsert(a.items.observeAllItems().first().single().copy(imageUrl = "file:///data/photo.jpg"))
        server.failWith = FakeSyncServer.offline

        val check = a.session.prepareSignOut()

        assertEquals(1, check.unsyncedChanges)
        assertEquals(1, check.localPhotos)
    }

    @Test
    fun restoringABackupReplacesTheAccountsData() = runTest {
        val a = phone()
        a.add("Old item")
        a.sync()
        val oldUuids = server.items.keys.toSet()

        val file = File(context.cacheDir, "restore-test.json").apply {
            writeText(
                """{"format":"mywishlist-backup","version":1,"exportedAt":1,
                   |"lists":[{"id":1,"name":"My Wishlist","emoji":"🎁","createdAt":1700000000000,"sortIndex":0}],
                   |"categories":[{"id":1,"name":"Books","color":1,"background":2,"icon":"books"}],
                   |"items":[{"id":1,"listId":1,"name":"Restored item","price":5.0,"categoryId":1,
                   |"createdAt":1700000000000,"updatedAt":1700000000000}]}""".trimMargin()
            )
        }
        try {
            FileBackupRepository(context, a.db, NoSettings).importJson(Uri.fromFile(file)).getOrThrow()
        } finally {
            file.delete()
        }
        a.sync()

        assertTrue(oldUuids.all { server.items.getValue(it).deletedAt != null })
        assertEquals(listOf("Restored item"), liveItems().map { it.name })
        assertEquals(1, server.lists.values.count { it.deletedAt == null })
        assertEquals(listOf("Books"), server.categories.values.filter { it.deletedAt == null }.map { it.name })
        assertEquals(listOf("Restored item"), a.db.itemDao.getAll().map { it.item.name })
        assertEquals(Wishlist.DEFAULT_ID, a.db.wishlistDao.getAll().single().id)
    }

    /** Settings the restore doesn't read. */
    private object NoSettings : com.sbdev.project.wishvault.domain.repository.SettingsRepository {
        override val settings = kotlinx.coroutines.flow.flowOf(com.sbdev.project.wishvault.domain.model.AppSettings())
        override suspend fun setThemeMode(mode: com.sbdev.project.wishvault.domain.model.ThemeMode) = Unit
        override suspend fun setDynamicColor(enabled: Boolean) = Unit
        override suspend fun setCurrency(code: String) = Unit
        override suspend fun setSelectedList(id: Long) = Unit
        override suspend fun setSortOrder(order: com.sbdev.project.wishvault.domain.model.SortOrder) = Unit
        override suspend fun setGridLayout(enabled: Boolean) = Unit
    }
}
