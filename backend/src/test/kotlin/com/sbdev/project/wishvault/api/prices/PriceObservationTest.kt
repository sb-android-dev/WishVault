package com.sbdev.project.wishvault.api.prices

import kotlinx.coroutines.Dispatchers
import com.sbdev.project.wishvault.api.db.FcmTokens
import com.sbdev.project.wishvault.api.db.PriceHistory
import com.sbdev.project.wishvault.api.db.ProductPrices
import com.sbdev.project.wishvault.api.db.Users
import com.sbdev.project.wishvault.api.db.WishlistItems
import com.sbdev.project.wishvault.api.db.Wishlists
import com.sbdev.project.wishvault.api.jobs.PriceDropNotifier
import com.sbdev.project.wishvault.api.jobs.PriceRecorder
import com.sbdev.project.wishvault.api.jobs.PushSender
import com.sbdev.project.wishvault.api.jobs.SweepDatabase
import com.sbdev.project.wishvault.api.repository.DeviceRepository
import com.sbdev.project.wishvault.api.repository.SyncRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Collections
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/** Prices phones read, shared with everyone tracking the product (client-side price checks). */
class PriceObservationTest {

    private val db get() = SweepDatabase.db
    private var clock: Instant = Instant.parse("2026-12-05T03:00:00.123Z")
    private val now: OffsetDateTime get() = clock.atOffset(ZoneOffset.UTC)

    private data class Sent(val tokens: List<String>, val data: Map<String, String>)
    private val sent = Collections.synchronizedList(mutableListOf<Sent>())
    private val sender = PushSender { tokens, data -> sent += Sent(tokens, data); emptyList() }

    private var limits = PriceCheckLimits()
    private val service
        get() = PriceObservationService(
            PriceObservationRepository(db),
            PriceRecorder(db),
            PriceDropNotifier(DeviceRepository(db), sender),
            limits,
            now = { clock },
        )

    @BeforeTest
    fun clean() = SweepDatabase.reset()

    // Data

    private fun user(vararg tokens: String): String {
        val uid = "uid-" + Uuid.random()
        transaction(db) {
            Users.insert { it[id] = uid; it[email] = null }
            tokens.forEach { t -> FcmTokens.insert { it[token] = t; it[userId] = uid } }
        }
        return uid
    }

    private fun item(uid: String, price: String? = "3199.00", hash: String? = "shoe", currency: String? = "INR"): Uuid {
        val listId = Uuid.random()
        val itemId = Uuid.random()
        val created = now.minusDays(3)
        transaction(db) {
            Wishlists.insert { it[id] = listId; it[userId] = uid; it[name] = "L"; it[createdAt] = created; it[updatedAt] = created }
            WishlistItems.insert {
                it[id] = itemId
                it[userId] = uid
                it[WishlistItems.listId] = listId
                it[name] = "REEBOK shoes"
                it[url] = "https://www.flipkart.com/p/itm1"
                it[normalizedUrl] = "https://www.flipkart.com/p/itm1"
                it[productHash] = hash
                it[currentPrice] = price?.let(::BigDecimal)
                it[initialPrice] = price?.let(::BigDecimal)
                it[WishlistItems.currency] = currency
                it[createdAt] = created
                it[updatedAt] = created
                it[priceUpdatedAt] = created
            }
        }
        return itemId
    }

    private fun row(id: Uuid) = transaction(db) { WishlistItems.selectAll().where { WishlistItems.id eq id }.single() }
    private fun price(id: Uuid) = row(id)[WishlistItems.currentPrice]
    private fun historyOf(id: Uuid) = transaction(db) {
        PriceHistory.selectAll().where { PriceHistory.itemId eq id }.map { it[PriceHistory.price] }
    }
    private fun productPrice(hash: String) = transaction(db) {
        ProductPrices.selectAll().where { ProductPrices.productHash eq hash }.singleOrNull()
    }

    private fun observed(
        itemId: Uuid,
        price: Double?,
        currency: String? = "INR",
        at: OffsetDateTime = now,
        source: ObservationSource = ObservationSource.CHECK,
    ) = PriceObservation(itemId, price, currency, at, source)

    private fun report(uid: String, vararg observations: PriceObservation) = runBlocking { service.report(uid, observations.toList()) }

    // Sharing

    @Test
    fun `a price one phone read reaches everyone tracking the product, and drops are pushed`() {
        val alice = user("alice-phone", "alice-tablet")
        val bob = user("bob-phone")
        val aliceItem = item(alice, price = "3000.00")
        val bobItem = item(bob, price = "3199.00")
        val bobSeq = row(bobItem)[WishlistItems.changeSeq]

        assertEquals(1, report(alice, observed(aliceItem, 2899.0)))

        assertEquals(BigDecimal("2899.00"), price(aliceItem))
        assertEquals(BigDecimal("2899.00"), price(bobItem))
        assertEquals(BigDecimal("3199.00"), row(bobItem)[WishlistItems.previousPrice])
        assertEquals(listOf(BigDecimal("2899.00")), historyOf(bobItem))
        assertTrue(row(bobItem)[WishlistItems.changeSeq] != bobSeq, "Bob's devices sync the new price")

        val byUser = sent.associateBy { it.data["uid"] }
        assertEquals(setOf(alice, bob), byUser.keys)
        assertEquals("3199.00", byUser[bob]!!.data["oldPrice"])
        assertEquals("2899.00", byUser[bob]!!.data["newPrice"])
        assertEquals(bobItem.toString(), byUser[bob]!!.data["itemId"])
        // Alice's own phone already applied it at this time: the push is stale there and only her
        // other devices show it (the app's PriceDropHandler).
        assertEquals(listOf("alice-phone", "alice-tablet"), byUser[alice]!!.tokens.sorted())
        assertEquals(clock.toEpochMilli().toString(), byUser[alice]!!.data["checkedAt"])

        val product = productPrice("shoe")!!
        assertEquals(BigDecimal("2899.00"), product[ProductPrices.price])
        assertEquals(alice, product[ProductPrices.observedBy])
        assertEquals("CHECK", product[ProductPrices.observationSource])
    }

    @Test
    fun `the check reaches devices as a successful check`() {
        val alice = user()
        val bob = user()
        val aliceItem = item(alice)
        val bobItem = item(bob, price = "3500.00")
        transaction(db) { WishlistItems.update({ WishlistItems.id eq bobItem }) { it[checkFailures] = 2 } }
        report(alice, observed(aliceItem, 2899.0))
        assertEquals(0, row(bobItem)[WishlistItems.checkFailures])
        val synced = runBlocking { SyncRepository(db).changes(bob, since = 0, limit = 100) }.items.single()
        assertEquals(clock.toEpochMilli(), synced.lastCheckedAt)
    }

    @Test
    fun `rises are shared without a push, unchanged prices change nothing`() {
        val alice = user("a")
        val bob = user("b")
        val aliceItem = item(alice, price = "2899.00")
        val bobItem = item(bob, price = "2899.00")
        val seq = row(bobItem)[WishlistItems.changeSeq]

        report(alice, observed(aliceItem, 2899.0))
        assertEquals(seq, row(bobItem)[WishlistItems.changeSeq])
        assertEquals(emptyList(), historyOf(bobItem))

        clock = clock.plusSeconds(3600)
        report(alice, observed(aliceItem, 3299.0, at = now))
        assertEquals(BigDecimal("3299.00"), price(bobItem))
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `other currencies and misreads don't reach an item, bought and deleted items are left alone`() {
        val alice = user()
        val aliceItem = item(alice, price = "3199.00")
        val dollars = item(user("d"), currency = "USD", price = "40.00")
        val bought = item(user("b"))
        val deleted = item(user("x"))
        transaction(db) {
            WishlistItems.update({ WishlistItems.id eq bought }) { it[isPurchased] = true }
            WishlistItems.update({ WishlistItems.id eq deleted }) { it[deletedAt] = now }
        }

        report(alice, observed(aliceItem, 2899.0))
        assertEquals(BigDecimal("40.00"), price(dollars))
        assertEquals(BigDecimal("3199.00"), price(bought))
        assertEquals(BigDecimal("3199.00"), price(deleted))

        clock = clock.plusSeconds(3600)
        report(alice, observed(aliceItem, 149.0, at = now)) // a "₹149/month" EMI line
        assertEquals(BigDecimal("2899.00"), price(aliceItem))
    }

    @Test
    fun `a phone can only report for its own items`() {
        val alice = user()
        val mallory = user("m")
        val aliceItem = item(alice)
        assertEquals(0, report(mallory, observed(aliceItem, 1000.0)))
        assertEquals(BigDecimal("3199.00"), price(aliceItem))
        assertNull(productPrice("shoe"))
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `a page without a price counts as a check but changes no price`() {
        val alice = user()
        val aliceItem = item(alice)
        val bobItem = item(user())
        assertEquals(1, report(alice, observed(aliceItem, null, currency = null)))
        assertEquals(BigDecimal("3199.00"), price(bobItem))
        assertEquals(clock.toEpochMilli(), row(bobItem)[WishlistItems.lastCheckedAt]!!.toInstant().toEpochMilli())
        assertNull(productPrice("shoe")!![ProductPrices.price])
    }

    @Test
    fun `an older reading never replaces a newer one`() {
        val alice = user()
        val aliceItem = item(alice)
        report(alice, observed(aliceItem, 2899.0))
        report(alice, observed(aliceItem, 2999.0, at = now.minusHours(2)))
        val product = productPrice("shoe")!!
        assertEquals(BigDecimal("2899.00"), product[ProductPrices.price])
        assertEquals(clock.toEpochMilli(), product[ProductPrices.observedAt].toInstant().toEpochMilli())
    }

    @Test
    fun `readings from a long-offline phone, from the future, or over the daily cap are handled`() {
        val alice = user()
        val aliceItem = item(alice)
        assertEquals(0, report(alice, observed(aliceItem, 2899.0, at = now.minusDays(8))))

        report(alice, observed(aliceItem, 2899.0, at = now.plusDays(1)))
        assertEquals(clock.toEpochMilli(), productPrice("shoe")!![ProductPrices.observedAt].toInstant().toEpochMilli(), "clamped to now")

        limits = PriceCheckLimits(dailyObservations = 3)
        val other = item(alice, hash = "other")
        assertEquals(2, report(alice, observed(other, 100.0), observed(other, 100.0), observed(other, 100.0)))
        assertEquals(0, report(alice, observed(other, 100.0)))
        clock = clock.plusSeconds(24 * 3600) // a new day
        assertEquals(1, report(alice, observed(other, 100.0, at = now)))
    }

    // What's due

    @Test
    fun `items whose product a phone read lately aren't due`() {
        val alice = user()
        val bob = user()
        val read = item(alice)
        val bobSame = item(bob)
        val bobOther = item(bob, hash = "other")
        val bobUnhashed = item(bob, hash = null)

        report(alice, observed(read, 2899.0))
        assertEquals(setOf(bobOther, bobUnhashed), runBlocking { service.dueItems(bob) }.toSet())

        clock = clock.plusSeconds(21 * 3600)
        assertEquals(setOf(bobSame, bobOther, bobUnhashed), runBlocking { service.dueItems(bob) }.toSet())
    }

    @Test
    fun `two phones reporting the same product at once apply it once`() {
        repeat(5) { round ->
            sent.clear()
            val hash = "product-$round"
            val alice = user("alice-phone-$round")
            val bob = user("bob-phone-$round")
            val aliceItem = item(alice, price = "3199.00", hash = hash)
            val bobItem = item(bob, price = "3199.00", hash = hash)

            runBlocking {
                listOf(alice to aliceItem, bob to bobItem)
                    .map { (uid, id) -> async(Dispatchers.IO) { service.report(uid, listOf(observed(id, 2899.0))) } }
                    .awaitAll()
            }

            for (id in listOf(aliceItem, bobItem)) {
                assertEquals(BigDecimal("2899.00"), price(id))
                assertEquals(BigDecimal("3199.00"), row(id)[WishlistItems.previousPrice])
                assertEquals(listOf(BigDecimal("2899.00")), historyOf(id), "one point, not one per report")
            }
            assertEquals(listOf(alice, bob).sorted(), sent.map { it.data.getValue("uid") }.sorted(), "one drop push per user")
            assertEquals(BigDecimal("2899.00"), productPrice(hash)!![ProductPrices.price])
        }
    }

    // Out of stock and dead links

    private fun shown(itemId: Uuid, status: ObservationStatus, at: OffsetDateTime = now) =
        PriceObservation(itemId, null, null, at, ObservationSource.CHECK, status)

    private fun stock(id: Uuid) = row(id)[WishlistItems.stockStatus]

    @Test
    fun `out of stock reaches every tracker, and coming back is pushed to each of them`() {
        val alice = user("alice-phone")
        val bob = user("bob-phone", "bob-tablet")
        val aliceItem = item(alice, price = "2899.00")
        val bobItem = item(bob, price = "2899.00")

        report(alice, shown(aliceItem, ObservationStatus.OUT_OF_STOCK))
        assertEquals("OUT_OF_STOCK", stock(aliceItem))
        assertEquals("OUT_OF_STOCK", stock(bobItem))
        assertEquals(BigDecimal("2899.00"), price(bobItem), "the price is left as it was")
        assertEquals(emptyList(), sent)

        clock = clock.plusSeconds(24 * 3600)
        report(alice, observed(aliceItem, 2899.0, at = now))
        assertEquals("IN_STOCK", stock(bobItem))
        val pushes = sent.filter { it.data["type"] == "back_in_stock" }
        assertEquals(setOf(listOf("alice-phone"), listOf("bob-phone", "bob-tablet")), pushes.map { it.tokens }.toSet())
        // Exactly what the app's BackInStockMessage parses.
        assertEquals(
            mapOf("type" to "back_in_stock", "uid" to bob, "itemId" to bobItem.toString(), "checkedAt" to now.toInstant().toEpochMilli().toString()),
            pushes.single { it.data["uid"] == bob }.data,
        )

        sent.clear()
        clock = clock.plusSeconds(24 * 3600)
        report(alice, observed(aliceItem, 2899.0, at = now))
        assertEquals(emptyList(), sent, "still in stock: nothing to tell")
    }

    @Test
    fun `an item whose stock isn't known stays so when a price is read`() {
        val alice = user()
        val aliceItem = item(alice)
        val seq = row(aliceItem)[WishlistItems.changeSeq]
        report(alice, observed(aliceItem, 3199.0))
        assertNull(stock(aliceItem))
        assertEquals(seq, row(aliceItem)[WishlistItems.changeSeq])
    }

    @Test
    fun `a dead link is believed on a second reading a day later, and then isn't due`() {
        val alice = user()
        val bob = user()
        val aliceItem = item(alice)
        val bobItem = item(bob)

        report(alice, shown(aliceItem, ObservationStatus.GONE))
        assertNull(stock(bobItem), "one dead reading could be a hiccup")
        assertEquals(now, productPrice("shoe")!![ProductPrices.goneSince])

        clock = clock.plusSeconds(10 * 3600)
        report(alice, shown(aliceItem, ObservationStatus.GONE, at = now))
        assertNull(stock(bobItem), "too soon")

        clock = clock.plusSeconds(11 * 3600)
        report(alice, shown(aliceItem, ObservationStatus.GONE, at = now))
        assertEquals("GONE", stock(bobItem))
        assertEquals("GONE", stock(aliceItem))

        clock = clock.plusSeconds(30 * 3600)
        assertEquals(emptyList(), runBlocking { service.dueItems(bob) }, "dead links aren't checked again")
    }

    @Test
    fun `a page that loads in between starts the dead-link count again`() {
        val alice = user()
        val aliceItem = item(alice)
        report(alice, shown(aliceItem, ObservationStatus.GONE))
        clock = clock.plusSeconds(10 * 3600)
        report(alice, shown(aliceItem, ObservationStatus.NO_PRICE, at = now))
        assertNull(productPrice("shoe")!![ProductPrices.goneSince])
        clock = clock.plusSeconds(11 * 3600)
        report(alice, shown(aliceItem, ObservationStatus.GONE, at = now))
        assertNull(stock(aliceItem))
    }

    // "Check prices" button

    @Test
    fun `check prices is once per 12 hours per account, even from two devices at once`() = runBlocking {
        val alice = user()
        val first = coroutineScope { (1..2).map { async { service.takeManualCheck(alice) } }.awaitAll() }
        assertEquals(1, first.count { it.granted })
        first.forEach { assertEquals(now.plusHours(12).toInstant(), it.nextAllowedAt.toInstant()) }

        clock = clock.plusSeconds(11 * 3600)
        assertEquals(false, service.takeManualCheck(alice).granted)
        clock = clock.plusSeconds(3600)
        assertEquals(true, service.takeManualCheck(alice).granted)
        assertEquals(true, service.takeManualCheck(user()).granted, "per account")
    }

    // Last price check

    @Test
    fun `the last check from any phone is kept, an older report doesn't replace it`() = runBlocking {
        val alice = user()
        assertEquals(PriceCheckStatus(null, null, null), service.checkStatus(alice))

        service.recordCheck(alice, CheckKind.AUTO, now.minusHours(1))
        service.recordCheck(alice, CheckKind.MANUAL, now.minusHours(2)) // a slower phone, reporting late
        assertEquals(PriceCheckStatus(now.minusHours(1), CheckKind.AUTO, null), service.checkStatus(alice).normalized())

        service.recordCheck(alice, CheckKind.MANUAL, now.plusHours(5)) // a phone with its clock ahead
        assertEquals(PriceCheckStatus(now, CheckKind.MANUAL, null), service.checkStatus(alice).normalized())

        service.recordCheck(alice, CheckKind.AUTO, now.minusDays(30)) // ignored
        assertEquals(CheckKind.MANUAL, service.checkStatus(alice).lastCheckKind)
    }

    @Test
    fun `the status says when check prices comes back`() = runBlocking {
        val alice = user()
        service.takeManualCheck(alice)
        assertEquals(now.plusHours(12).toInstant(), service.checkStatus(alice).nextManualCheckAt?.toInstant())
        clock = clock.plusSeconds(12 * 3600)
        assertEquals(null, service.checkStatus(alice).nextManualCheckAt)
    }

    private fun PriceCheckStatus.normalized() = copy(
        lastCheckAt = lastCheckAt?.toInstant()?.truncatedTo(java.time.temporal.ChronoUnit.MILLIS)?.atOffset(ZoneOffset.UTC),
    )
}
