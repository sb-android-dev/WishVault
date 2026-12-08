package com.sbdev.project.wishvault.api.jobs

import com.sbdev.project.wishvault.api.config.SweepConfig
import com.sbdev.project.wishvault.api.db.FcmTokens
import com.sbdev.project.wishvault.api.db.PriceHistory
import com.sbdev.project.wishvault.api.db.Users
import com.sbdev.project.wishvault.api.db.WishlistItems
import com.sbdev.project.wishvault.api.db.Wishlists
import com.sbdev.project.wishvault.api.repository.DeviceRepository
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.core.SortOrder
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.Uuid

/** Recording prices the sweep found and pushing drops (5.5), on the sweep's own database. */
class PriceDropTest {

    private val db get() = SweepDatabase.db
    private var clock: Instant = Instant.parse("2026-12-01T02:30:00.123456Z")
    private val now: OffsetDateTime get() = clock.atOffset(ZoneOffset.UTC)

    /** What each product page shows, by URL. */
    private val pages = mutableMapOf<String, FetchResult>()
    private val fetcher = ProductPriceFetcher { url -> pages[url] ?: FetchResult.NoPrice }

    private data class Sent(val tokens: List<String>, val data: Map<String, String>)
    private val sent = Collections.synchronizedList(mutableListOf<Sent>())
    private var gone: List<String> = emptyList()
    private var sender = PushSender { tokens, data -> sent += Sent(tokens, data); gone }

    private val devices get() = DeviceRepository(db)
    private val recorder get() = PriceRecorder(db)

    private fun sweep() = DatabasePriceSweep(
        JobRunRepository(db, 3.hours),
        SweepRepository(db),
        fetcher,
        RecordingSweepResults(recorder, PriceDropNotifier(devices, sender)),
        SweepConfig(pause = Duration.ZERO..Duration.ZERO),
        StoreBackoff(10.minutes, 2.hours) { clock },
        now = { clock },
    )

    private var runs = 0
    private fun runSweep() = runBlocking { sweep().run("run-${++runs}") }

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

    private fun item(
        uid: String,
        url: String = "https://www.amazon.in/dp/SHOE",
        price: String? = "3199.00",
        currency: String? = "INR",
        hash: String = "shoe",
    ): Uuid {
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
                it[WishlistItems.url] = url
                it[normalizedUrl] = url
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

    private fun history(id: Uuid): List<Pair<BigDecimal, OffsetDateTime>> = transaction(db) {
        PriceHistory.selectAll().where { PriceHistory.itemId eq id }.orderBy(PriceHistory.id to SortOrder.ASC)
            .map { it[PriceHistory.price] to it[PriceHistory.recordedAt] }
    }

    private fun page(price: Double, currency: String? = "INR", url: String = "https://www.amazon.in/dp/SHOE") {
        pages[url] = FetchResult.Found(price, currency)
    }

    // Tests

    @Test
    fun `a drop updates the item, its history, and pushes the app's message`() {
        val uid = user("token-1", "token-2")
        val id = item(uid)
        val seqBefore = row(id)[WishlistItems.changeSeq]
        page(2899.0)

        runSweep()

        val r = row(id)
        assertEquals(BigDecimal("2899.00"), r[WishlistItems.currentPrice])
        assertEquals(BigDecimal("3199.00"), r[WishlistItems.previousPrice])
        assertEquals(BigDecimal("3199.00"), r[WishlistItems.initialPrice])
        assertEquals(now.toInstant().toEpochMilli(), r[WishlistItems.priceUpdatedAt].toInstant().toEpochMilli())
        assertTrue(r[WishlistItems.updatedAt].isBefore(now), "the user's edit time stays")
        assertNotEquals(seqBefore, r[WishlistItems.changeSeq], "a new price is a synced change")
        assertEquals(listOf(BigDecimal("2899.00")), history(id).map { it.first })

        val checkedAt = clock.toEpochMilli() // millisecond precision, as devices store it
        assertEquals(checkedAt, r[WishlistItems.lastCheckedAt]!!.toInstant().toEpochMilli())
        assertEquals(1, sent.size)
        assertEquals(listOf("token-1", "token-2"), sent[0].tokens.sorted())
        assertEquals(
            mapOf(
                "type" to "price_drop",
                "uid" to uid,
                "itemId" to id.toString(),
                "newPrice" to "2899.00",
                "oldPrice" to "3199.00",
                "currency" to "INR",
                "checkedAt" to checkedAt.toString(),
            ),
            sent[0].data,
        )
    }

    @Test
    fun `alerts once per new price`() {
        val uid = user("t")
        item(uid)
        page(2899.0)
        runSweep()
        clock = clock.plusSeconds(21 * 3600)
        runSweep() // same price again
        assertEquals(1, sent.size)

        clock = clock.plusSeconds(21 * 3600)
        page(2499.0)
        runSweep()
        assertEquals(2, sent.size)
        assertEquals("2899.00", sent[1].data["oldPrice"])
        assertEquals("2499.00", sent[1].data["newPrice"])
    }

    @Test
    fun `a rise is recorded without a push`() {
        val uid = user("t")
        val id = item(uid)
        page(3499.0)
        runSweep()
        assertEquals(BigDecimal("3499.00"), row(id)[WishlistItems.currentPrice])
        assertEquals(BigDecimal("3199.00"), row(id)[WishlistItems.previousPrice])
        assertEquals(1, history(id).size)
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `an unchanged price changes nothing users see`() {
        val uid = user("t")
        val id = item(uid)
        val before = row(id)
        page(3199.004)
        runSweep()
        assertEquals(before[WishlistItems.changeSeq], row(id)[WishlistItems.changeSeq])
        assertEquals(emptyList(), history(id))
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `each owner of the product gets their own push`() {
        val alice = user("alice-phone")
        val bob = user("bob-phone")
        val a = item(alice)
        val b = item(bob)
        page(2899.0)
        runSweep()
        val byToken = sent.associate { it.tokens.single() to it.data }
        assertEquals(alice, byToken["alice-phone"]?.get("uid"))
        assertEquals(a.toString(), byToken["alice-phone"]?.get("itemId"))
        assertEquals(bob, byToken["bob-phone"]?.get("uid"))
        assertEquals(b.toString(), byToken["bob-phone"]?.get("itemId"))
    }

    @Test
    fun `a wish saved without a price gets the page's price, without an alert`() {
        val uid = user("t")
        val id = item(uid, price = null)
        page(1499.0)
        runSweep()
        assertEquals(BigDecimal("1499.00"), row(id)[WishlistItems.currentPrice])
        assertEquals(BigDecimal("1499.00"), row(id)[WishlistItems.initialPrice])
        assertNull(row(id)[WishlistItems.previousPrice])
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `a price in another currency, or implausibly low, is ignored`() {
        val uid = user("t")
        val usd = item(uid, url = "https://shop.example/usd", hash = "usd")
        val misread = item(uid, url = "https://shop.example/emi", hash = "emi")
        page(35.0, "USD", url = "https://shop.example/usd")
        page(149.0, "INR", url = "https://shop.example/emi") // e.g. a "₹149/month" EMI line
        runSweep()
        assertEquals(BigDecimal("3199.00"), row(usd)[WishlistItems.currentPrice])
        assertEquals(BigDecimal("3199.00"), row(misread)[WishlistItems.currentPrice])
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `an item bought or deleted after the claim is left alone`() = runBlocking {
        val uid = user("t")
        val bought = item(uid)
        val claimed = SweepRepository(db).claim(now, now, 10).single()
        transaction(db) { WishlistItems.update({ WishlistItems.id eq bought }) { it[isPurchased] = true } }
        assertNull(recorder.apply(claimed, FetchResult.Found(2899.0, "INR"), now))
        assertEquals(BigDecimal("3199.00"), row(bought)[WishlistItems.currentPrice])

        val deleted = item(uid, hash = "other")
        val claimed2 = SweepRepository(db).claim(now, now, 10).single()
        transaction(db) { WishlistItems.update({ WishlistItems.id eq deleted }) { it[deletedAt] = now } }
        assertNull(recorder.apply(claimed2, FetchResult.Found(2899.0, "INR"), now))
    }

    @Test
    fun `tokens FCM reports as gone are removed`() {
        val uid = user("live", "dead")
        item(uid)
        gone = listOf("dead")
        page(2899.0)
        runSweep()
        assertEquals(listOf("live"), runBlocking { devices.tokensOf(uid) })
    }

    @Test
    fun `a failing push doesn't fail the sweep, and the price is still saved`() {
        val uid = user("t")
        val id = item(uid)
        sender = PushSender { _, _ -> error("FCM unavailable") }
        page(2899.0)
        runSweep()
        assertEquals(BigDecimal("2899.00"), row(id)[WishlistItems.currentPrice])
        assertEquals(
            "COMPLETED",
            transaction(db) { com.sbdev.project.wishvault.api.db.JobRuns.selectAll().single()[com.sbdev.project.wishvault.api.db.JobRuns.status] },
        )
    }

    @Test
    fun `no devices, no push, price still saved`() {
        val uid = user()
        val id = item(uid)
        page(2899.0)
        runSweep()
        assertEquals(BigDecimal("2899.00"), row(id)[WishlistItems.currentPrice])
        assertEquals(emptyList(), sent)
    }
}
