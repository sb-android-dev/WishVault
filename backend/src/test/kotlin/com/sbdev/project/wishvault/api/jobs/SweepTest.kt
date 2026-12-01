package com.sbdev.project.wishvault.api.jobs

import com.sbdev.project.wishvault.api.config.DatabaseFactory
import com.sbdev.project.wishvault.api.config.SweepConfig
import com.sbdev.project.wishvault.api.db.ItemStatus
import com.sbdev.project.wishvault.api.db.JobRuns
import com.sbdev.project.wishvault.api.db.JobStatus
import com.sbdev.project.wishvault.api.db.Users
import com.sbdev.project.wishvault.api.db.WishlistItems
import com.sbdev.project.wishvault.api.db.Wishlists
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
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
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.uuid.Uuid

/**
 * The sweep on a real PostgreSQL of its own: a sweep claims every due item in the database, so it
 * must not see the other tests' data.
 */
class SweepTest {

    private object SweepDatabase {
        val postgres: EmbeddedPostgres by lazy {
            EmbeddedPostgres.start().also { pg ->
                DatabaseFactory.migrate(pg.postgresDatabase)
                Runtime.getRuntime().addShutdownHook(Thread { pg.close() })
            }
        }
        val db: Database by lazy { DatabaseFactory.connect(postgres.postgresDatabase) }
    }

    private val db get() = SweepDatabase.db
    private var clock: Instant = Instant.parse("2026-12-01T02:30:00Z")
    private val now: OffsetDateTime get() = clock.atOffset(ZoneOffset.UTC)

    private val fetches = Collections.synchronizedList(mutableListOf<String>())
    private var fetchResult: (String) -> FetchResult = { FetchResult.Found(999.0, "INR") }
    private val fetcher = ProductPriceFetcher { url -> fetches += url; fetchResult(url) }

    private val recorded = Collections.synchronizedList(mutableListOf<Pair<List<Uuid>, FetchResult>>())
    private var results = SweepResults { items, result, _ -> recorded += items.map { it.id } to result }

    private val jobRuns get() = JobRunRepository(db, abandonedAfter = 3.hours)
    private val sweeps get() = SweepRepository(db)

    private fun sweep(config: SweepConfig = SweepConfig(pauseBetweenFetches = Duration.ZERO)) =
        DatabasePriceSweep(jobRuns, sweeps, fetcher, results, config) { clock }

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

        sweep(SweepConfig(batchSize = 1, pauseBetweenFetches = Duration.ZERO)).run("sweep-1-1")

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
        sweep(SweepConfig(batchSize = 2, maxItemsPerRun = 3, pauseBetweenFetches = Duration.ZERO)).run("capped")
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

    @Test
    fun `recheck interval comes from PRICE_RECHECK_HOURS`() {
        assertEquals(SweepConfig.DEFAULT_RECHECK_HOURS.hours, SweepConfig.fromEnv(emptyMap()).recheckAfter)
        assertEquals(6.hours, SweepConfig.fromEnv(mapOf("PRICE_RECHECK_HOURS" to "6")).recheckAfter)
        assertFailsWith<IllegalArgumentException> { SweepConfig.fromEnv(mapOf("PRICE_RECHECK_HOURS" to "0")) }
        assertFailsWith<IllegalArgumentException> { SweepConfig.fromEnv(mapOf("PRICE_RECHECK_HOURS" to "six")) }
    }
}
