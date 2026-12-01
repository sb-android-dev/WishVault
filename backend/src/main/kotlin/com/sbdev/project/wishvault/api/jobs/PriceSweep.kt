package com.sbdev.project.wishvault.api.jobs

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.cancellation.CancellationException

/** One pass over the tracked products: fetch current prices, record changes, send alerts. */
fun interface PriceSweep {
    /** [runKey] is the caller's `Idempotency-Key`; a key that already ran must not run again. */
    suspend fun run(runKey: String)
}

/** Stand-in until the real sweep exists (plan 5.3): only records that the trigger arrived. */
class PendingPriceSweep : PriceSweep {
    override suspend fun run(runKey: String) {
        log.info("Price sweep {} requested; the sweep itself isn't implemented yet", runKey)
    }

    private companion object {
        val log = LoggerFactory.getLogger(PendingPriceSweep::class.java)
    }
}

/**
 * Runs [sweep] in the background, so the trigger's HTTP request returns at once and a long sweep
 * (or a cold start) never trips the cron's timeout. At most one sweep runs per server process; the
 * database gate across processes and retries comes with the sweep (plan 5.3).
 */
class SweepLauncher(
    private val sweep: PriceSweep,
    private val scope: CoroutineScope,
) {
    enum class Start { STARTED, ALREADY_RUNNING }

    private val running = AtomicReference<String?>(null)

    /** Key of the sweep in progress, if any. */
    val current: String? get() = running.get()

    fun start(runKey: String): Start {
        if (!running.compareAndSet(null, runKey)) return Start.ALREADY_RUNNING
        scope.launch {
            try {
                sweep.run(runKey)
            } catch (e: CancellationException) {
                throw e // shutting down
            } catch (e: Exception) {
                log.error("Price sweep {} failed", runKey, e)
            } finally {
                running.set(null)
            }
        }
        return Start.STARTED
    }

    private companion object {
        val log = LoggerFactory.getLogger(SweepLauncher::class.java)
    }
}
