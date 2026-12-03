package com.sbdev.project.wishvault.api.jobs

import com.sbdev.project.wishvault.api.config.SweepConfig
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.toJavaDuration

/** Receives what the sweep found for each product, with every claimed item that tracks it. */
fun interface SweepResults {
    suspend fun record(items: List<ClaimedItem>, result: FetchResult, checkedAt: OffsetDateTime)
}

/**
 * The price sweep:
 * 1. Passes the `job_runs` gate: a run key sweeps once ([JobRunRepository]).
 * 2. Claims due items in batches ([SweepRepository.claim]); concurrent sweeps skip each other's.
 * 3. Loads each product once per sweep, however many items (of however many users) track it, and
 *    hands the result to [results] together with all those items (in production
 *    [RecordingSweepResults]: record price changes, push drops).
 *
 * Politely: at most [SweepConfig.concurrency] pages load at once, each after a random pause; a
 * store that answers with a bot check is left alone for a while ([StoreBackoff]) and its items
 * go back in line; links that keep failing are held back longer each time
 * ([SweepRepository.recordCheck]).
 *
 * Items are due when not checked for [SweepConfig.recheckAfter]. Everything due when the sweep
 * starts is checked, up to [SweepConfig.maxItemsPerRun].
 */
class DatabasePriceSweep(
    private val jobRuns: JobRunRepository,
    private val sweeps: SweepRepository,
    private val fetcher: ProductPriceFetcher,
    private val results: SweepResults,
    private val config: SweepConfig,
    private val backoff: StoreBackoff,
    private val random: Random = Random.Default,
    private val now: () -> Instant = Instant::now,
) : PriceSweep {

    override suspend fun run(runKey: String) {
        when (val gate = jobRuns.begin(runKey)) {
            JobRunRepository.Gate.STARTED -> Unit
            else -> {
                log.info("Price sweep {} not started: {}", runKey, gate)
                return
            }
        }
        val run = Run(runKey)
        try {
            run.sweep()
            run.handBackDeferred()
            jobRuns.complete(runKey, run.processed)
            log.info(
                "Price sweep {} completed: {} item(s), {} page(s) loaded ({}), {} item(s) left for later (store backing off)",
                runKey, run.processed, run.requests.get(), run.tally, run.deferredCount,
            )
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                run.handBackDeferred()
                jobRuns.fail(runKey, run.processed, "Cancelled (server stopping)")
            }
            throw e
        } catch (e: Exception) {
            runCatching { run.handBackDeferred() }
            jobRuns.fail(runKey, run.processed, e.toString())
            throw e
        }
    }

    /** State of one sweep run. */
    private inner class Run(private val runKey: String) {
        // Fixed for the whole run: items claimed during it are stamped later than this, so no
        // item is checked twice in one sweep.
        private val dueBefore = time().minus(config.recheckAfter.toJavaDuration())
        private val fetched = HashMap<String, FetchResult>()
        private val deferred = mutableListOf<ClaimedItem>()
        private val permits = Semaphore(config.concurrency)
        val requests = AtomicInteger()
        val tally = Tally()
        var processed = 0
            private set
        val deferredCount get() = deferred.size

        suspend fun sweep() {
            while (processed < config.maxItemsPerRun) {
                val batch = sweeps.claim(dueBefore, claimedAt = time(), limit = minOf(config.batchSize, config.maxItemsPerRun - processed))
                if (batch.isEmpty()) break
                val products = batch.groupBy { it.productKey }

                // Load the products not seen yet in this run, a few at a time.
                val loaded = coroutineScope {
                    products.filterKeys { it !in fetched }
                        .map { (key, items) -> async { key to load(items.first().fetchUrl) } }
                        .awaitAll()
                }
                loaded.forEach { (key, result) ->
                    if (result == null) return@forEach
                    fetched[key] = result
                    tally.add(result)
                    logResult(products.getValue(key), result)
                }

                for ((key, items) in products) {
                    val result = fetched[key]
                    if (result == null) {
                        deferred += items // store backing off: back in line once the run ends
                        continue
                    }
                    val checkedAt = time()
                    sweeps.recordCheck(items, result, checkedAt, config.recheckAfter, config.maxHoldBack)
                    results.record(items, result, checkedAt)
                }
                processed += batch.size
                jobRuns.progress(runKey, processed)
            }
        }

        /** Loads one product page politely; null when its store is backing off. */
        private suspend fun load(url: String): FetchResult? = permits.withPermit {
            val store = StoreBackoff.storeOf(url)
            if (store != null && backoff.isBackingOff(store)) return@withPermit null
            if (requests.getAndIncrement() > 0) delay(randomPause())
            if (store != null && backoff.isBackingOff(store)) return@withPermit null // blocked meanwhile
            val result = fetchSafely(url)
            if (store != null) {
                when (result) {
                    is FetchResult.Blocked -> backoff.blocked(store)
                    is FetchResult.Found, FetchResult.NoPrice -> backoff.succeeded(store)
                    is FetchResult.Failed -> Unit // the link's problem, not the store's
                }
            }
            result
        }

        /**
         * Items skipped because their store was backing off get their previous check time back,
         * so the next sweep takes them first. Done when the run ends: handed back earlier, this
         * run would claim them again at once.
         */
        suspend fun handBackDeferred() {
            if (deferred.isEmpty()) return
            sweeps.release(deferred.toList())
        }
    }

    /** How the pages a sweep loaded went, for its summary line. */
    internal class Tally {
        var found = 0
            private set
        var noPrice = 0
            private set
        var blocked = 0
            private set
        var failed = 0
            private set

        fun add(result: FetchResult) {
            when (result) {
                is FetchResult.Found -> found++
                FetchResult.NoPrice -> noPrice++
                is FetchResult.Blocked -> blocked++
                is FetchResult.Failed -> failed++
            }
        }

        override fun toString() = "found $found, no price $noPrice, blocked $blocked, failed $failed"
    }

    /**
     * One line per product that didn't give a price, with its store, the reason and the items
     * tracking it (ids only: no links or names in the logs), so a missed alert can be explained.
     */
    private fun logResult(items: List<ClaimedItem>, result: FetchResult) {
        val outcome = when (result) {
            is FetchResult.Found -> return
            FetchResult.NoPrice -> "no price on the page"
            is FetchResult.Blocked -> "blocked: ${result.reason}"
            is FetchResult.Failed -> "failed: ${result.reason}"
        }
        log.info(
            "Price check at {}: {}; item(s) {}",
            StoreBackoff.storeOf(items.first().fetchUrl) ?: "(no store)", outcome, items.joinToString { it.id.toString() },
        )
    }

    private fun randomPause(): Duration {
        val (from, to) = config.pause.start to config.pause.endInclusive
        if (to <= from) return from
        return from + random.nextLong((to - from).inWholeNanoseconds + 1).nanoseconds
    }

    private suspend fun fetchSafely(url: String): FetchResult = try {
        fetcher.fetch(url)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        FetchResult.Failed(e.javaClass.simpleName)
    }

    /** Millisecond precision, so the push's `checkedAt` equals the `last_checked_at` devices sync. */
    private fun time(): OffsetDateTime = now().truncatedTo(ChronoUnit.MILLIS).atOffset(ZoneOffset.UTC)

    private companion object {
        val log = LoggerFactory.getLogger(DatabasePriceSweep::class.java)
    }
}
