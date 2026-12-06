package com.sbdev.project.wishvault.api.jobs

import com.sbdev.project.wishvault.api.config.SweepConfig
import com.sbdev.project.wishvault.api.db.ItemStatus
import com.sbdev.project.wishvault.api.db.JobRuns
import com.sbdev.project.wishvault.api.db.JobStatus
import com.sbdev.project.wishvault.api.db.Users
import com.sbdev.project.wishvault.api.db.WishlistItems
import com.sbdev.project.wishvault.api.db.Wishlists
import com.sbdev.project.wishvault.api.repository.SyncRepository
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
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.Uuid

/**
 * The sweep on a real PostgreSQL of its own: a sweep claims every due item in the database, so it
 * must not see the other tests' data.
 */
class SweepTest {

    private val db get() = SweepDatabase.db
    private var clock: Instant = Instant.parse("2026-12-01T02:30:00Z")
    private val now: OffsetDateTime get() = clock.atOffset(ZoneOffset.UTC)

    private val fetches = Collections.synchronizedList(mutableListOf<String>())
    private var fetchResult: (String) -> FetchResult = { FetchResult.Found(999.0, "INR") }
    private val fetcher = ProductPriceFetcher { url -> fetches += url; fetchResult(url) }

    private val recorded = Collections.synchronizedList(mutableListOf<Pair<List<Uuid>, FetchResult>>())
    private var results = SweepResults { items, result, _ -> recorded += items.map { it.id } to result }

    private val backoff = StoreBackoff(initial = 10.minutes, max = 2.hours, now = { clock })
    private val jobRuns get() = JobRunRepository(db, abandonedAfter = 3.hours)
    private val sweeps get() = SweepRepository(db)

    private fun sweep(config: SweepConfig = SweepConfig(pause = Duration.ZERO..Duration.ZERO)) =
        DatabasePriceSweep(jobRuns, sweeps, fetcher, results, config, backoff, now = { clock })

    @BeforeTest
    fun clean() = transaction(db) {
        exec("TRUNCATE users, job_runs CASCADE")
        Unit
    }

    // Data

    private fun user(): String {
        val uid = "uid-" + Uuid.random()
        transaction(db) {
            Users.insert {
                it[id] = uid
                it[email] = null
            }
        }
        return uid
    }

    private fun list(uid: String): Uuid {
        val listId = Uuid.random()
        transaction(db) {
            Wishlists.insert {
                it[id] = listId
                it[userId] = uid
                it[name] = "Wishlist"
                it[createdAt] = now
                it[updatedAt] = now
            }
        }
        return listId
    }

    private fun item(
        uid: String,
        url: String? = "https://www.amazon.in/dp/B0TEST",
        hash: String? = "hash-" + Uuid.random(),
        lastChecked: OffsetDateTime? = null,
        status: ItemStatus = ItemStatus.ACTIVE,
        purchased: Boolean = false,
        deleted: Boolean = false,
    ): Uuid {
        val itemId = Uuid.random()
        val listId = list(uid)
        transaction(db) {
            WishlistItems.insert {
                it[id] = itemId
                it[userId] = uid
                it[WishlistItems.listId] = listId
                it[name] = "Item"
                it[WishlistItems.url] = url
                it[normalizedUrl] = url
                it[productHash] = hash
                it[currentPrice] = BigDecimal("1299.00")
                it[currency] = "INR"
                it[WishlistItems.status] = status.name
                it[isPurchased] = purchased
                it[lastCheckedAt] = lastChecked
                it[createdAt] = now
                it[updatedAt] = now
                it[priceUpdatedAt] = now
                it[deletedAt] = if (deleted) now else null
            }
        }
        return itemId
    }

    private fun lastChecked(id: Uuid): OffsetDateTime? = transaction(db) {
        WishlistItems.selectAll().where { WishlistItems.id eq id }.single()[WishlistItems.lastCheckedAt]
    }

    private fun changeSeq(id: Uuid): Long = transaction(db) {
        WishlistItems.selectAll().where { WishlistItems.id eq id }.single()[WishlistItems.changeSeq]
    }

    private fun jobRow(key: String) = transaction(db) {
        JobRuns.selectAll().where { JobRuns.idempotencyKey eq key }.single()
    }

    // Claiming

    @Test
    fun `claims only due, tracked items, never-checked first, and stamps them`() = runBlocking {
        val uid = user()
        val stale = item(uid, lastChecked = now.minusHours(30))
        val never = item(uid, lastChecked = null)
        val older = item(uid, lastChecked = now.minusHours(50))
        item(uid, lastChecked = now.minusHours(2)) // checked recently
        item(uid, status = ItemStatus.PAUSED)
        item(uid, purchased = true)
        item(uid, deleted = true)
        item(uid, url = null)

        val claimed = sweeps.claim(dueBefore = now.minusHours(20), claimedAt = now, limit = 10)
        assertEquals(listOf(never, older, stale), claimed.map { it.id })
        claimed.forEach { assertEquals(now.toInstant(), lastChecked(it.id)?.toInstant()) }

        // Stamped, so no longer due.
        assertEquals(emptyList(), sweeps.claim(dueBefore = now.minusHours(20), claimedAt = now, limit = 10))
    }

    @Test
    fun `respects the batch size`() = runBlocking {
        val uid = user()
        repeat(5) { item(uid) }
        assertEquals(2, sweeps.claim(now, now, limit = 2).size)
        assertEquals(2, sweeps.claim(now, now, limit = 2).size)
        assertEquals(1, sweeps.claim(now, now, limit = 2).size)
    }

    @Test
    fun `items with the same product share a key, links without a hash use the link`() = runBlocking {
        val a = user()
        val b = user()
        item(a, hash = "same")
        item(b, hash = "same")
        item(a, url = "https://shop.example/p/1", hash = null)
        val keys = sweeps.claim(now, now, 10).map { it.productKey }.sorted()
        assertEquals(listOf("hash:same", "hash:same", "url:https://shop.example/p/1"), keys)
    }

    @Test
    fun `a concurrent sweep skips rows another one has locked`() = runBlocking {
        val uid = user()
        val locked = item(uid, lastChecked = now.minusHours(40))
        val free = item(uid, lastChecked = now.minusHours(30))

        SweepDatabase.postgres.postgresDatabase.connection.use { other ->
            other.autoCommit = false
            other.prepareStatement("SELECT id FROM wishlist_items WHERE id = ? FOR UPDATE").use {
                it.setObject(1, java.util.UUID.fromString(locked.toString()))
                it.executeQuery().close()
            }
            // Doesn't wait for the lock; takes what's free.
            assertEquals(listOf(free), sweeps.claim(now, now, 10).map { it.id })
            other.rollback()
        }
        assertEquals(listOf(locked), sweeps.claim(now, now, 10).map { it.id })
    }

    @Test
    fun `the claim stamp isn't a change devices sync, a real edit is`() = runBlocking {
        val uid = user()
        val id = item(uid)
        val before = changeSeq(id)
        sweeps.claim(now, now, 10)
        assertEquals(before, changeSeq(id))

        transaction(db) { WishlistItems.update({ WishlistItems.id eq id }) { it[currentPrice] = BigDecimal("999.00") } }
        assertNotEquals(before, changeSeq(id))
    }

    // Sweeping

    @Test
    fun `loads each product once for every item tracking it, across users and batches`() = runBlocking {
        val a = user()
        val b = user()
        val a1 = item(a, url = "https://www.amazon.in/dp/SHARED", hash = "shared")
        val b1 = item(b, url = "https://www.amazon.in/dp/SHARED", hash = "shared")
        val a2 = item(a, url = "https://www.flipkart.com/p/itm1", hash = "other")

        sweep(SweepConfig(batchSize = 1, pause = Duration.ZERO..Duration.ZERO)).run("sweep-1-1")

        assertEquals(listOf("https://www.amazon.in/dp/SHARED", "https://www.flipkart.com/p/itm1"), fetches.sorted())
        assertEquals(setOf(a1, b1, a2), recorded.flatMap { it.first }.toSet())
        assertEquals(3, recorded.size) // batch size 1: one hand-over per item, two of them from the cache

        val run = jobRow("sweep-1-1")
        assertEquals(JobStatus.COMPLETED.name, run[JobRuns.status])
        assertEquals(3, run[JobRuns.itemsProcessed])
    }

    @Test
    fun `a run key sweeps once`() = runBlocking {
        val uid = user()
        item(uid)
        sweep().run("sweep-2-1")
        assertEquals(1, fetches.size)

        // The same key again (a retried request), even with work due: nothing happens.
        clock = clock.plusSeconds(48 * 3600)
        sweep().run("sweep-2-1")
        assertEquals(1, fetches.size)

        // A new attempt has a new key.
        sweep().run("sweep-2-2")
        assertEquals(2, fetches.size)
    }

    @Test
    fun `a key that is running doesn't start again unless the run was abandoned`() = runBlocking {
        val uid = user()
        item(uid)
        assertEquals(JobRunRepository.Gate.STARTED, jobRuns.begin("busy"))
        sweep().run("busy")
        assertEquals(0, fetches.size)
        assertEquals(JobRunRepository.Gate.ALREADY_RUNNING, jobRuns.begin("busy"))

        // The server died hours ago mid-run: the key may run again.
        transaction(db) { exec("UPDATE job_runs SET started_at = CURRENT_TIMESTAMP - INTERVAL '4 hours' WHERE idempotency_key = 'busy'") }
        sweep().run("busy")
        assertEquals(1, fetches.size)
        assertEquals(JobStatus.COMPLETED, jobRuns.status("busy"))
    }

    @Test
    fun `a failed run is recorded and may run again under its key`() = runBlocking {
        val uid = user()
        item(uid)
        results = SweepResults { _, _, _ -> error("database hiccup") }
        assertFailsWith<IllegalStateException> { sweep().run("flaky") }
        val failed = jobRow("flaky")
        assertEquals(JobStatus.FAILED.name, failed[JobRuns.status])
        assertTrue(failed[JobRuns.error]!!.contains("database hiccup"))

        // Its claimed item is due again at the next interval; a retry of the key still runs.
        results = SweepResults { items, result, _ -> recorded += items.map { it.id } to result }
        clock = clock.plusSeconds(21 * 3600)
        sweep().run("flaky")
        assertEquals(JobStatus.COMPLETED, jobRuns.status("flaky"))
        assertEquals(1, recorded.size)
    }

    @Test
    fun `a page that fails to load doesn't stop the sweep`() = runBlocking {
        val uid = user()
        item(uid, url = "https://broken.example/p", hash = "broken")
        item(uid, url = "https://fine.example/p", hash = "fine")
        fetchResult = { url -> if ("broken" in url) throw java.io.IOException("reset") else FetchResult.NoPrice }

        sweep().run("sweep-3-1")

        assertEquals(setOf(FetchResult.Failed("IOException"), FetchResult.NoPrice), recorded.map { it.second }.toSet())
        assertEquals(JobStatus.COMPLETED, jobRuns.status("sweep-3-1"))
    }

    @Test
    fun `stops at the per-run cap, the rest waits for the next run`() = runBlocking {
        val uid = user()
        repeat(5) { item(uid) }
        sweep(SweepConfig(batchSize = 2, maxItemsPerRun = 3, pause = Duration.ZERO..Duration.ZERO)).run("capped")
        assertEquals(3, jobRow("capped")[JobRuns.itemsProcessed])
        assertEquals(3, fetches.size)

        sweep().run("next")
        assertEquals(5, fetches.size)
    }

    @Test
    fun `items checked by this run aren't due again in it`() = runBlocking {
        val uid = user()
        item(uid, lastChecked = now.minusHours(25))
        sweep().run("once")
        assertEquals(1, fetches.size)
        assertEquals(1, recorded.size)
    }

    // Politeness (5.4)

    private fun failuresOf(id: Uuid): Pair<Int, OffsetDateTime?> = transaction(db) {
        val row = WishlistItems.selectAll().where { WishlistItems.id eq id }.single()
        row[WishlistItems.checkFailures] to row[WishlistItems.nextCheckAt]
    }

    private val noPause = Duration.ZERO..Duration.ZERO

    @Test
    fun `at most three pages load at once`() = runBlocking {
        val uid = user()
        repeat(9) { item(uid, url = "https://shop$it.example/p", hash = "p$it") }
        val inFlight = AtomicInteger()
        var most = 0
        fetchResult = { _ -> FetchResult.NoPrice }
        val slow = ProductPriceFetcher { url ->
            val now = inFlight.incrementAndGet()
            synchronized(this@SweepTest) { most = maxOf(most, now) }
            kotlinx.coroutines.delay(50)
            inFlight.decrementAndGet()
            fetches += url
            FetchResult.NoPrice
        }
        DatabasePriceSweep(jobRuns, sweeps, slow, results, SweepConfig(pause = noPause), backoff, now = { clock }).run("parallel")
        assertEquals(9, fetches.size)
        assertEquals(3, most)
    }

    @Test
    fun `waits a pause from the configured range before each request but the first`() = runBlocking {
        val uid = user()
        repeat(4) { item(uid, url = "https://shop$it.example/p", hash = "p$it") }
        val started = System.nanoTime()
        sweep(SweepConfig(concurrency = 1, pause = 60.milliseconds..80.milliseconds)).run("paced")
        val elapsed = (System.nanoTime() - started).nanoseconds
        assertEquals(4, fetches.size)
        assertTrue(elapsed >= 180.milliseconds, "three pauses of at least 60 ms, took $elapsed")
    }

    @Test
    fun `a store that blocks is left alone and its items go back in line`() = runBlocking {
        val uid = user()
        val amazon = (1..3).map { item(uid, url = "https://www.amazon.in/dp/B$it", hash = "a$it", lastChecked = now.minusHours(40 - it.toLong())) }
        val flipkart = item(uid, url = "https://www.flipkart.com/p/itm1", hash = "f1", lastChecked = now.minusHours(30))
        fetchResult = { url -> if ("amazon" in url) FetchResult.Blocked("HTTP 503") else FetchResult.Found(499.0, "INR") }

        sweep(SweepConfig(concurrency = 1, pause = noPause)).run("blocked")

        // One request to Amazon, then it's left alone; Flipkart is still checked.
        assertEquals(listOf("https://www.amazon.in/dp/B1", "https://www.flipkart.com/p/itm1"), fetches.toList())
        assertEquals(setOf(amazon[0], flipkart), recorded.flatMap { it.first }.toSet())
        assertEquals(1, failuresOf(amazon[0]).first)
        // The skipped ones keep their old place in line, untouched by failures.
        assertEquals(now.minusHours(38).toInstant(), lastChecked(amazon[1])?.toInstant())
        assertEquals(now.minusHours(37).toInstant(), lastChecked(amazon[2])?.toInstant())
        assertEquals(0 to null, failuresOf(amazon[1]))
        assertEquals(JobStatus.COMPLETED, jobRuns.status("blocked"))

        // Still backing off: nothing is requested from Amazon.
        sweep(SweepConfig(concurrency = 1, pause = noPause)).run("still-blocked")
        assertEquals(2, fetches.size)

        // After the backoff, it's tried again; a good page ends the backoff.
        clock = clock.plusSeconds(11 * 60)
        fetchResult = { FetchResult.Found(999.0, "INR") }
        sweep(SweepConfig(concurrency = 1, pause = noPause)).run("recovered")
        assertEquals(setOf("https://www.amazon.in/dp/B2", "https://www.amazon.in/dp/B3"), fetches.drop(2).toSet())
    }

    @Test
    fun `a failing link is held back longer each time, and a good check resets it`() = runBlocking {
        val uid = user()
        val dead = item(uid, url = "https://shop.example/gone", hash = "gone")
        fetchResult = { FetchResult.Failed("HTTP 404") }

        sweep().run("f1")
        assertEquals(1 to now.plusHours(20).toInstant(), failuresOf(dead).let { it.first to it.second?.toInstant() })

        clock = clock.plusSeconds(21 * 3600)
        sweep().run("f2")
        assertEquals(2 to now.plusHours(40).toInstant(), failuresOf(dead).let { it.first to it.second?.toInstant() })

        // Due by last_checked_at, but held back.
        clock = clock.plusSeconds(21 * 3600)
        sweep().run("f3")
        assertEquals(2, fetches.size)

        clock = clock.plusSeconds(20 * 3600)
        fetchResult = { FetchResult.NoPrice }
        sweep().run("f4")
        assertEquals(3, fetches.size)
        assertEquals(0 to null, failuresOf(dead))
    }

    @Test
    fun `hold-back doubles up to the cap`() {
        val h = 20.hours
        assertEquals(20.hours, SweepRepository.holdBack(1, h, 30.days))
        assertEquals(40.hours, SweepRepository.holdBack(2, h, 30.days))
        assertEquals(160.hours, SweepRepository.holdBack(4, h, 30.days))
        assertEquals(30.days, SweepRepository.holdBack(10, h, 30.days))
        assertEquals(30.days, SweepRepository.holdBack(500, h, 30.days))
    }

    @Test
    fun `failure bookkeeping isn't a change devices sync`() = runBlocking {
        val uid = user()
        val id = item(uid)
        val before = changeSeq(id)
        fetchResult = { FetchResult.Blocked("HTTP 529") }
        sweep().run("quiet")
        assertEquals(1, failuresOf(id).first)
        assertEquals(before, changeSeq(id))
    }

    @Test
    fun `store backoff doubles per block in a row, up to the cap`() {
        var t = Instant.parse("2026-12-01T00:00:00Z")
        val b = StoreBackoff(initial = 10.minutes, max = 30.minutes, now = { t })
        b.blocked("amazon.in")
        assertTrue(b.isBackingOff("amazon.in"))
        assertEquals(false, b.isBackingOff("flipkart.com"))
        t = t.plusSeconds(10 * 60)
        assertEquals(false, b.isBackingOff("amazon.in"))

        b.blocked("amazon.in") // second in a row: 20 minutes
        t = t.plusSeconds(19 * 60)
        assertTrue(b.isBackingOff("amazon.in"))
        t = t.plusSeconds(60)
        b.blocked("amazon.in") // third: 40, capped at 30
        t = t.plusSeconds(30 * 60)
        assertEquals(false, b.isBackingOff("amazon.in"))

        b.succeeded("amazon.in")
        b.blocked("amazon.in") // back to 10 minutes
        t = t.plusSeconds(10 * 60)
        assertEquals(false, b.isBackingOff("amazon.in"))
    }

    @Test
    fun `a store is the registrable domain of a link`() {
        assertEquals("amazon.in", StoreBackoff.storeOf("https://www.amazon.in/dp/B0"))
        assertEquals("amazon.in", StoreBackoff.storeOf("https://m.amazon.in/dp/B0"))
        assertEquals("flipkart.com", StoreBackoff.storeOf("https://dl.flipkart.com/s/x"))
        assertEquals("amazon.co.uk", StoreBackoff.storeOf("https://www.amazon.co.uk/dp/B0"))
        assertEquals("myntra.com", StoreBackoff.storeOf("https://myntra.com/p"))
        assertEquals(null, StoreBackoff.storeOf("not a url"))
    }

    // Devices take over blocked items (5.6)

    private fun blocked(id: Uuid): Boolean = transaction(db) {
        WishlistItems.selectAll().where { WishlistItems.id eq id }.single()[WishlistItems.checkBlocked]
    }

    @Test
    fun `two bot checks in a row hand the item to its devices, a readable page takes it back`() = runBlocking {
        val uid = user()
        val id = item(uid, url = "https://www.amazon.in/dp/GUARDED", hash = "guarded")
        fetchResult = { FetchResult.Blocked("HTTP 529") }
        val seq0 = changeSeq(id)

        sweep().run("b1")
        assertEquals(false, blocked(id))
        assertEquals(seq0, changeSeq(id), "one block is still bookkeeping")

        clock = clock.plusSeconds(21 * 3600)
        backoff.succeeded("amazon.in")
        sweep().run("b2")
        assertEquals(true, blocked(id))
        val seq1 = changeSeq(id)
        assertNotEquals(seq0, seq1, "devices must learn the flag")
        val synced = SyncRepository(db).changes(uid, since = 0, limit = 100).items.single()
        assertTrue(synced.checkBlocked)
        assertNull(synced.lastCheckedAt, "a failed check isn't a check for the phone, or it would wait to check itself")

        clock = clock.plusSeconds(41 * 3600)
        backoff.succeeded("amazon.in")
        sweep().run("b3")
        assertEquals(true, blocked(id))
        assertEquals(seq1, changeSeq(id), "unchanged flag: no new sync")

        clock = clock.plusSeconds(81 * 3600)
        fetchResult = { FetchResult.NoPrice }
        sweep().run("b4")
        assertEquals(false, blocked(id))
        assertNotEquals(seq1, changeSeq(id))
        assertEquals(clock.toEpochMilli(), SyncRepository(db).changes(uid, since = 0, limit = 100).items.single().lastCheckedAt)
    }

    @Test
    fun `dead links and network errors don't hand the item to devices`() = runBlocking {
        val uid = user()
        val id = item(uid, url = "https://shop.example/gone", hash = "gone")
        fetchResult = { FetchResult.Failed("HTTP 404") }
        repeat(3) { n ->
            sweep().run("d$n")
            clock = clock.plusSeconds(100 * 3600)
        }
        assertEquals(3, failuresOf(id).first)
        assertEquals(false, blocked(id))
    }

    @Test
    fun `recheck interval comes from PRICE_RECHECK_HOURS`() {
        assertEquals(SweepConfig.DEFAULT_RECHECK_HOURS.hours, SweepConfig.fromEnv(emptyMap()).recheckAfter)
        assertEquals(6.hours, SweepConfig.fromEnv(mapOf("PRICE_RECHECK_HOURS" to "6")).recheckAfter)
        assertFailsWith<IllegalArgumentException> { SweepConfig.fromEnv(mapOf("PRICE_RECHECK_HOURS" to "0")) }
        assertFailsWith<IllegalArgumentException> { SweepConfig.fromEnv(mapOf("PRICE_RECHECK_HOURS" to "six")) }
    }
}
