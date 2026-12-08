package com.sbdev.project.wishvault.api.prices

import com.sbdev.project.wishvault.api.jobs.BackInStock
import com.sbdev.project.wishvault.api.jobs.FetchResult
import com.sbdev.project.wishvault.api.jobs.PriceDrop
import com.sbdev.project.wishvault.api.jobs.PriceDropNotifier
import com.sbdev.project.wishvault.api.jobs.PriceRecorder
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.toJavaDuration
import kotlin.uuid.Uuid

/** The account's last price check from any phone, and the next "Check prices" slot (null: now). */
data class PriceCheckStatus(
    val lastCheckAt: OffsetDateTime?,
    val lastCheckKind: CheckKind?,
    val nextManualCheckAt: OffsetDateTime?,
)

/** Limits on phone price checks. */
data class PriceCheckLimits(
    /** A product read by any phone within this is not due again (`PRICE_RECHECK_HOURS`). */
    val recheckAfter: Duration = 20.hours,
    /** "Check prices" button: once per this, per account. */
    val manualCooldown: Duration = 12.hours,
    /** Observations a user may report per (UTC) day; more are dropped. */
    val dailyObservations: Int = 200,
    /** Observations older than this (a phone offline for long) are dropped. */
    val maxAge: Duration = 7.days,
    /** A dead link is believed on a second dead reading at least this long after the first. */
    val goneConfirmAfter: Duration = 20.hours,
)

/**
 * Prices phones read, shared between users: phones check prices (the big shops refuse the
 * server), and the server applies what one phone read to every item tracking the same product
 * (`product_hash`), of every user, pushing each drop to its owner's devices.
 *
 * The reporting phone already applied the price itself at the same `checkedAt`, so the push it
 * gets back is stale there (the app's PriceDropHandler) and only the user's other devices show it.
 */
class PriceObservationService(
    private val repository: PriceObservationRepository,
    private val recorder: PriceRecorder,
    private val notifier: PriceDropNotifier,
    private val limits: PriceCheckLimits = PriceCheckLimits(),
    private val now: () -> Instant = Instant::now,
) {

    /** Applies [observations] reported by [uid]; returns how many were accepted. */
    suspend fun report(uid: String, observations: List<PriceObservation>): Int {
        val time = time()
        val fresh = observations.filter { it.checkedAt.isAfter(time.minus(limits.maxAge.toJavaDuration())) }
        if (fresh.isEmpty()) return 0
        val allowed = repository.takeObservationQuota(uid, fresh.size, time.toLocalDate(), limits.dailyObservations)
        if (allowed < fresh.size) log.warn("User {} is over the daily cap of price observations", uid)

        val drops = mutableListOf<PriceDrop>()
        val restocked = mutableListOf<BackInStock>()
        var accepted = 0
        for (observation in fresh.take(allowed).sortedBy { it.checkedAt }) {
            val checkedAt = minOf(observation.checkedAt, time).truncatedTo(ChronoUnit.MILLIS)
            val clamped = observation.copy(checkedAt = checkedAt)
            val product = repository.productOf(uid, observation.itemId) ?: continue
            accepted++
            val goneSince = repository.recordProductPrice(product, uid, clamped)
            repository.stampChecked(product, checkedAt)
            when (clamped.status) {
                ObservationStatus.OUT_OF_STOCK -> repository.setStock(product, StockStatus.OUT_OF_STOCK)
                ObservationStatus.GONE ->
                    // Believed only on a second dead reading a while after the first.
                    if (goneSince != null && !goneSince.isAfter(checkedAt.minus(limits.goneConfirmAfter.toJavaDuration()))) {
                        repository.setStock(product, StockStatus.GONE)
                    }
                ObservationStatus.NO_PRICE -> Unit
                ObservationStatus.FOUND -> {
                    repository.setStock(product, StockStatus.IN_STOCK, onlyKnown = true)
                        .filter { it.before == StockStatus.OUT_OF_STOCK }
                        .forEach { restocked += BackInStock(it.userId, it.itemId, checkedAt) }
                    val price = clamped.price ?: continue
                    val found = FetchResult.Found(price, clamped.currency)
                    repository.trackers(product).forEach { (itemId, owner) ->
                        recorder.apply(itemId, owner, found, checkedAt)?.let(drops::add)
                    }
                }
            }
        }
        drops.forEach { notifier.notify(it) }
        restocked.forEach { notifier.notifyBackInStock(it) }
        if (drops.isNotEmpty()) log.info("Price observations from {}: {} drop(s) pushed", uid, drops.size)
        if (restocked.isNotEmpty()) log.info("Price observations from {}: {} back in stock", uid, restocked.size)
        return accepted
    }

    /** [uid]'s items no phone has read the product of within [PriceCheckLimits.recheckAfter]. */
    suspend fun dueItems(uid: String): List<Uuid> =
        repository.dueItems(uid, time().minus(limits.recheckAfter.toJavaDuration()))

    /** Takes the account's "Check prices" slot, once per [PriceCheckLimits.manualCooldown]. */
    suspend fun takeManualCheck(uid: String): ManualCheck =
        repository.takeManualCheck(uid, time(), limits.manualCooldown.toJavaDuration())

    /** Records a price check [uid]'s phone finished at [finishedAt] (clamped to now; very old ones ignored). */
    suspend fun recordCheck(uid: String, kind: CheckKind, finishedAt: OffsetDateTime) {
        val time = time()
        if (!finishedAt.isAfter(time.minus(limits.maxAge.toJavaDuration()))) return
        repository.recordCheck(uid, minOf(finishedAt, time).truncatedTo(ChronoUnit.MILLIS), kind)
    }

    /** The account's last price check, and when "Check prices" can next be used (null: now). */
    suspend fun checkStatus(uid: String): PriceCheckStatus {
        val stored = repository.checkStatus(uid)
        val nextManual = stored.lastManualCheckAt?.plus(limits.manualCooldown.toJavaDuration())?.takeIf { it.isAfter(time()) }
        return PriceCheckStatus(stored.lastCheckAt, stored.lastCheckKind, nextManual)
    }

    private fun time(): OffsetDateTime = now().truncatedTo(ChronoUnit.MILLIS).atOffset(ZoneOffset.UTC)

    private companion object {
        val log = LoggerFactory.getLogger(PriceObservationService::class.java)
    }
}
