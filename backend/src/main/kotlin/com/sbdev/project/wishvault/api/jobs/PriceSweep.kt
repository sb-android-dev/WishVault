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

/**
 * Runs [sweep] in the background, so the trigger's HTTP request returns at once and a long sweep
 * (or a cold start) never trips the cron's timeout. At most one sweep runs per server process;
 * across processes and retries, the `job_runs` gate and `SKIP LOCKED` claims keep sweeps apart
 * (see DatabasePriceSweep).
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
