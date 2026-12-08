package com.sbdev.project.wishvault.data.push

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sbdev.project.wishvault.data.local.SeedCallback
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import com.sbdev.project.wishvault.data.repository.RoomCategoryRepository
import com.sbdev.project.wishvault.data.repository.RoomWishItemRepository
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.domain.auth.AuthUser
import com.sbdev.project.wishvault.domain.auth.SignInResult
import com.sbdev.project.wishvault.domain.model.AppSettings
import com.sbdev.project.wishvault.domain.model.SortOrder
import com.sbdev.project.wishvault.domain.model.ThemeMode
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.domain.repository.SettingsRepository
import com.sbdev.project.wishvault.domain.url.LinkResolutionScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PriceDropHandlerTest {

    private lateinit var db: WishlistDatabase
    private lateinit var items: RoomWishItemRepository
    private lateinit var handler: PriceDropHandler
    private val shown = mutableListOf<PriceDropAlert>()
    private var now = 1_764_000_000_000L

    private class FakeAuth : AuthRepository {
        override val currentUser = MutableStateFlow<AuthUser?>(AuthUser("uid-1", null, null, null))
        override suspend fun signInWithGoogle(idToken: String) = SignInResult.Success
        override suspend fun signOut() { currentUser.value = null }
    }

    private object Settings : SettingsRepository {
        override val settings = flowOf(AppSettings(currencyCode = "USD"))
        override suspend fun setThemeMode(mode: ThemeMode) = Unit
        override suspend fun setDynamicColor(enabled: Boolean) = Unit
        override suspend fun setCurrency(code: String) = Unit
        override suspend fun setSelectedList(id: Long) = Unit
        override suspend fun setSortOrder(order: SortOrder) = Unit
        override suspend fun setGridLayout(enabled: Boolean) = Unit
    }

    private val auth = FakeAuth()
    private val noResolution = object : LinkResolutionScheduler {
        override fun schedule(itemId: Long) = Unit
        override fun schedulePending() = Unit
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, WishlistDatabase::class.java).addCallback(SeedCallback).build()
        items = RoomWishItemRepository(db, { now }, noResolution)
        handler = PriceDropHandler(db, auth, Settings) { shown += it }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun addItem(price: Double = 1000.0, currency: String? = "INR"): Pair<Long, String> {
        val category = RoomCategoryRepository(db) { now }.observeCategories().first().first()
        val id = items.upsert(WishItem(name = "Headphones", price = price, category = category, currency = currency))
        return id to db.itemDao.getEntity(id)!!.uuid
    }

    private fun push(uuid: String, newPrice: Double, oldPrice: Double? = null, checkedAt: Long = now + 60_000, uid: String = "uid-1") =
        buildMap {
            put("type", "price_drop")
            put("uid", uid)
            put("itemId", uuid)
            put("newPrice", newPrice.toString())
            oldPrice?.let { put("oldPrice", it.toString()) }
            put("checkedAt", checkedAt.toString())
        }

    @Test
    fun savesTheDropAndNotifies() = runTest {
        val (id, uuid) = addItem(price = 1000.0)
        db.itemDao.getEntity(id)!!.let { db.itemDao.markSynced(id, it.updatedAt, it.priceUpdatedAt) }
        val before = db.itemDao.getEntity(id)!!

        assertEquals(PriceDropOutcome.NOTIFIED, handler.handle(push(uuid, 800.0, oldPrice = 1000.0)))

        val after = db.itemDao.getEntity(id)!!
        assertEquals(800.0, after.price, 0.0)
        assertEquals(1000.0, after.previousPrice!!, 0.0)
        assertTrue(after.hasUnreadDrop)
        assertFalse(after.isAlertDismissed)
        assertEquals(now + 60_000, after.lastCheckedAt)
        // Not re-uploaded: the server already has this price.
        assertEquals("SYNCED", after.syncStatus)
        assertEquals(before.updatedAt, after.updatedAt)
        assertEquals(listOf(1000.0, 800.0), db.priceHistoryDao.get(id).map { it.price })
        assertEquals(listOf(PriceDropAlert(id, "Headphones", null, 1000.0, 800.0, "INR")), shown)
    }

    @Test
    fun aRepeatedPushIsNotShownTwice() = runTest {
        val (_, uuid) = addItem()
        val message = push(uuid, 800.0)
        handler.handle(message)
        assertEquals(PriceDropOutcome.STALE, handler.handle(message))
        assertEquals(1, shown.size)
    }

    @Test
    fun aDropAlreadySyncedStillUsesThePushsOldPrice() = runTest {
        val (id, uuid) = addItem(price = 800.0) // a sync already brought the new price
        assertEquals(PriceDropOutcome.NOTIFIED, handler.handle(push(uuid, 800.0, oldPrice = 1000.0)))
        assertEquals(1000.0, shown.single().oldPrice, 0.0)
        assertEquals(listOf(800.0), db.priceHistoryDao.get(id).map { it.price }) // no duplicate point
    }

    @Test
    fun aSyncThatBroughtTheSameCheckFirstDoesNotSwallowTheAlert() = runTest {
        // Offline overnight: the morning sync brings the server's new price and its check time
        // before the push for that check is delivered.
        val (id, uuid) = addItem(price = 800.0)
        db.itemDao.setLastChecked(id, now + 60_000)
        assertEquals(PriceDropOutcome.NOTIFIED, handler.handle(push(uuid, 800.0, oldPrice = 1000.0, checkedAt = now + 60_000)))
        assertEquals(1000.0, shown.single().oldPrice, 0.0)
        // Delivered twice: shown once.
        assertEquals(PriceDropOutcome.STALE, handler.handle(push(uuid, 800.0, oldPrice = 1000.0, checkedAt = now + 60_000)))
        assertEquals(1, shown.size)
    }

    @Test
    fun aLaterCheckMakesAnOlderPushStale() = runTest {
        val (id, uuid) = addItem(price = 900.0)
        db.itemDao.setLastChecked(id, now + 120_000)
        assertEquals(PriceDropOutcome.STALE, handler.handle(push(uuid, 800.0, oldPrice = 1000.0, checkedAt = now + 60_000)))
        assertTrue(shown.isEmpty())
    }

    @Test
    fun noAlertForRisesUnknownOrBoughtItemsOrAnotherAccount() = runTest {
        val (id, uuid) = addItem(price = 1000.0)
        assertEquals(PriceDropOutcome.NOT_A_DROP, handler.handle(push(uuid, 1200.0)))
        assertEquals(PriceDropOutcome.UNKNOWN_ITEM, handler.handle(push("no-such-item", 1.0)))
        assertEquals(PriceDropOutcome.OTHER_ACCOUNT, handler.handle(push(uuid, 1.0, uid = "someone-else")))
        assertEquals(PriceDropOutcome.IGNORED, handler.handle(mapOf("type" to "something_else")))
        items.setPurchased(id, true)
        assertEquals(PriceDropOutcome.PURCHASED, handler.handle(push(uuid, 1.0)))
        assertTrue(shown.isEmpty())
        assertEquals(1000.0, db.itemDao.getEntity(id)!!.price, 0.0)
    }

    @Test
    fun usesTheAppCurrencyWhenNeitherSaysOne() = runTest {
        val (_, uuid) = addItem(currency = null)
        handler.handle(push(uuid, 10.0))
        assertEquals("USD", shown.single().currency)
    }
}
