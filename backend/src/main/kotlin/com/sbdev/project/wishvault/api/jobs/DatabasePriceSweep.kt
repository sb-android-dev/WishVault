package com.sbdev.project.wishvault.api.jobs

import com.sbdev.project.wishvault.api.config.SweepConfig
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.toJavaDuration

/** Receives what the sweep found for each product, with every claimed item that tracks it. */
fun interface SweepResults {
    suspend fun record(items: List<ClaimedItem>, result: FetchResult, checkedAt: OffsetDateTime)
}

/** Until price changes are recorded (plan 5.5): logs what was found. */
class LoggingSweepResults : SweepResults {
    override suspend fun record(items: List<ClaimedItem>, result: FetchResult, checkedAt: OffsetDateTime) {
        log.info("Checked {} item(s) of one product: {}", items.size, result)
    }

    private companion object {
        val log = LoggerFactory.getLogger(LoggingSweepResults::class.java)
    }
}

/**
 * The price sweep:
 * 1. Passes the `job_runs` gate: a run key sweeps once ([JobRunRepository]).
 * 2. Claims due items in batches ([SweepRepository.claim]); concurrent sweeps skip each other's.
 * 3. Loads each product once per sweep, however many items (of however many users) track it, and
 *    hands the result to [results] together with all those items.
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
        val startedAt = time()
        // Fixed for the whole run: items claimed during it are stamped later than this, so no
        // item is checked twice in one sweep.
        val dueBefore = startedAt.minus(config.recheckAfter.toJavaDuration())
        val fetched = HashMap<String, FetchResult>()
        var processed = 0
        var fetches = 0
        try {
            while (processed < config.maxItemsPerRun) {
                val batch = sweeps.claim(dueBefore, claimedAt = time(), limit = minOf(config.batchSize, config.maxItemsPerRun - processed))
                if (batch.isEmpty()) break
                for ((productKey, items) in batch.groupBy { it.productKey }) {
                    val result = fetched[productKey] ?: run {
                        if (fetches++ > 0) delay(config.pauseBetweenFetches)
                        fetchSafely(items.first().fetchUrl).also { fetched[productKey] = it }
                    }
                    results.record(items, result, time())
                }
                processed += batch.size
                jobRuns.progress(runKey, processed)
            }
            jobRuns.complete(runKey, processed)
            log.info("Price sweep {} completed: {} item(s), {} product page(s) loaded", runKey, processed, fetches)
        } catch (e: CancellationException) {
            withContext(NonCancellable) { jobRuns.fail(runKey, processed, "Cancelled (server stopping)") }
            throw e
        } catch (e: Exception) {
            jobRuns.fail(runKey, processed, e.toString())
            throw e
        }
    }

    private suspend fun fetchSafely(url: String): FetchResult = try {
        fetcher.fetch(url)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        FetchResult.Failed(e.javaClass.simpleName)
    }

    private fun time(): OffsetDateTime = now().atOffset(ZoneOffset.UTC)

    private companion object {
        val log = LoggerFactory.getLogger(DatabasePriceSweep::class.java)
    }
}
