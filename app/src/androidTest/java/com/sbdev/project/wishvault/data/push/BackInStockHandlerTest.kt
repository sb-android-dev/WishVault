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
import com.sbdev.project.wishvault.domain.model.StockStatus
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackInStockHandlerTest {

    private lateinit var db: WishlistDatabase
    private lateinit var items: RoomWishItemRepository
    private lateinit var handler: BackInStockHandler
    private val shown = mutableListOf<BackInStockAlert>()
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

    private val noResolution = object : LinkResolutionScheduler {
        override fun schedule(itemId: Long) = Unit
        override fun schedulePending() = Unit
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, WishlistDatabase::class.java).addCallback(SeedCallback).build()
        items = RoomWishItemRepository(db, { now }, noResolution)
        handler = BackInStockHandler(db, FakeAuth(), Settings) { shown += it }
    }

    @After
    fun tearDown() = db.close()

    /** An item this phone last saw out of stock (unless [stock] says otherwise). */
    private suspend fun addItem(
        price: Double = 1000.0,
        currency: String? = "INR",
        stock: StockStatus? = StockStatus.OUT_OF_STOCK,
    ): Pair<Long, String> {
        val category = RoomCategoryRepository(db) { now }.observeCategories().first().first()
        val id = items.upsert(WishItem(name = "Headphones", price = price, category = category, currency = currency))
        db.itemDao.setStock(id, stock?.name, goneSince = null)
        return id to db.itemDao.getEntity(id)!!.uuid
    }

    private fun push(uuid: String, checkedAt: Long = now + 60_000, uid: String = "uid-1") = mapOf(
        "type" to BackInStockMessage.TYPE,
        "uid" to uid,
        "itemId" to uuid,
        "checkedAt" to checkedAt.toString(),
    )

    @Test
    fun marksTheItemInStockAndNotifies() = runTest {
        val (id, uuid) = addItem()
        val syncStatus = db.itemDao.getEntity(id)!!.syncStatus

        assertEquals(PriceDropOutcome.NOTIFIED, handler.handle(push(uuid)))

        val after = db.itemDao.getEntity(id)!!
        assertEquals("IN_STOCK", after.stockStatus)
        assertNull(after.goneSince)
        assertEquals("not an edit to upload: the server set it", syncStatus, after.syncStatus)
        assertEquals(listOf(BackInStockAlert(id, "Headphones", null, 1000.0, "INR")), shown)
    }

    @Test
    fun aRepeatedPushOrOneForTheReportingPhoneIsNotShown() = runTest {
        val (_, uuid) = addItem()
        handler.handle(push(uuid))
        assertEquals(PriceDropOutcome.STALE, handler.handle(push(uuid)))

        // The phone that found it back in stock already marked it so.
        val (_, own) = addItem(stock = StockStatus.IN_STOCK)
        assertEquals(PriceDropOutcome.STALE, handler.handle(push(own)))
        assertEquals(1, shown.size)
    }

    @Test
    fun aLaterReadingHereMakesAnOlderPushStale() = runTest {
        // Delivered late: this phone has since read the page again and found it out of stock.
        val (id, uuid) = addItem()
        db.itemDao.setLastChecked(id, now + 120_000)

        assertEquals(PriceDropOutcome.STALE, handler.handle(push(uuid, checkedAt = now + 60_000)))
        assertEquals("OUT_OF_STOCK", db.itemDao.getEntity(id)!!.stockStatus)
        assertTrue(shown.isEmpty())
    }

    @Test
    fun anItemWhoseStockWasNotKnownHereIsMarkedAndShown() = runTest {
        val (id, uuid) = addItem(stock = null)
        assertEquals(PriceDropOutcome.NOTIFIED, handler.handle(push(uuid)))
        assertEquals("IN_STOCK", db.itemDao.getEntity(id)!!.stockStatus)
    }

    @Test
    fun noAlertForUnknownOrBoughtItemsOrAnotherAccount() = runTest {
        val (id, uuid) = addItem()
        assertEquals(PriceDropOutcome.UNKNOWN_ITEM, handler.handle(push("no-such-item")))
        assertEquals(PriceDropOutcome.OTHER_ACCOUNT, handler.handle(push(uuid, uid = "someone-else")))
        assertEquals(PriceDropOutcome.IGNORED, handler.handle(mapOf("type" to "price_drop")))
        assertEquals(PriceDropOutcome.IGNORED, handler.handle(push(uuid) - "checkedAt"))
        items.setPurchased(id, true)
        assertEquals(PriceDropOutcome.PURCHASED, handler.handle(push(uuid)))
        assertTrue(shown.isEmpty())
        assertEquals("OUT_OF_STOCK", db.itemDao.getEntity(id)!!.stockStatus)
    }

    @Test
    fun withoutAPriceTheAlertSaysNoneAndUsesTheAppCurrency() = runTest {
        val (_, uuid) = addItem(price = 0.0, currency = null)
        handler.handle(push(uuid))
        assertNull(shown.single().price)
        assertEquals("USD", shown.single().currency)
    }
}
