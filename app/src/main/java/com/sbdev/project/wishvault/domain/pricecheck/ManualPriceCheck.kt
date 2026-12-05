package com.sbdev.project.wishvault.domain.pricecheck

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/** What pressing "Check prices" did. */
sealed interface ManualCheckResult {
    /** The check started; the button can be used again at [nextAllowedAt]. */
    data class Started(val nextAllowedAt: Long) : ManualCheckResult

    /** Used within the last 12 hours (on any of the account's devices). */
    data class TooSoon(val nextAllowedAt: Long) : ManualCheckResult

    /** The server couldn't be asked (or no one is signed in): try again when online. */
    data object Offline : ManualCheckResult
}

/** A price check that read at least one page, on any of the account's phones. */
data class LastPriceCheck(
    val at: Long,
    /** The "Check prices" button (else the daily check). */
    val manual: Boolean,
)

/**
 * "Check prices": checks every item now, at most once per 12 hours per account. Also keeps what
 * the menu shows under it: the account's last price check, from any of its phones.
 */
interface ManualPriceCheck {
    /** When the button can be used again, as far as this phone knows; null: now. */
    val nextAllowedAt: Flow<Long?>

    /** The account's last price check, as far as this phone knows; null: none yet. */
    val lastCheck: Flow<LastPriceCheck?>

    suspend fun request(): ManualCheckResult

    /** Asks the server for the account's latest (another phone may have checked or used the button). */
    suspend fun refresh()

    /** A check on this phone finished: remember it and tell the account's other phones (via the server). */
    suspend fun checkFinished(check: LastPriceCheck)
}

/** The account's slot as the server answered. */
data class ServerSlot(val granted: Boolean, val nextAllowedAt: Long)

/** The account's price checks as the server knows them; [nextAllowedAt] null: the button is free. */
data class ServerStatus(val lastCheck: LastPriceCheck?, val nextAllowedAt: Long?)

/** The server side of [RationedPriceCheck]; null answers: it couldn't be reached. */
interface PriceCheckServer {
    suspend fun takeSlot(): ServerSlot?
    suspend fun status(): ServerStatus?

    /** Best effort: a check that doesn't reach the server is still shown on this phone. */
    suspend fun reportCheck(check: LastPriceCheck)
}

/** What this phone remembers, and for which account. */
data class SavedPriceChecks(val owner: String, val nextAllowedAt: Long?, val lastCheck: LastPriceCheck?)

interface RationStore {
    val saved: Flow<SavedPriceChecks?>

    /** Replaces the saved value with [transform] of it, atomically. */
    suspend fun update(transform: (SavedPriceChecks?) -> SavedPriceChecks)
}

/**
 * [ManualPriceCheck] rules: the server hands out the slot, so the account's devices share it.
 * Signed out there is no check (the phone holds no wishlist then).
 */
class RationedPriceCheck(
    private val currentUid: () -> String?,
    private val uidFlow: Flow<String?>,
    private val server: PriceCheckServer,
    private val store: RationStore,
    private val startCheck: () -> Unit,
) : ManualPriceCheck {

    private val mine = combine(store.saved, uidFlow) { saved, uid -> saved?.takeIf { uid != null && it.owner == uid } }

    override val nextAllowedAt: Flow<Long?> = mine.map { it?.nextAllowedAt }

    override val lastCheck: Flow<LastPriceCheck?> = mine.map { it?.lastCheck }

    override suspend fun request(): ManualCheckResult {
        val uid = currentUid() ?: return ManualCheckResult.Offline
        val slot = server.takeSlot() ?: return ManualCheckResult.Offline
        update(uid) { it.copy(nextAllowedAt = slot.nextAllowedAt) }
        if (!slot.granted) return ManualCheckResult.TooSoon(slot.nextAllowedAt)
        startCheck()
        return ManualCheckResult.Started(slot.nextAllowedAt)
    }

    override suspend fun refresh() {
        val uid = currentUid() ?: return
        val status = server.status() ?: return
        update(uid) { it.copy(nextAllowedAt = status.nextAllowedAt, lastCheck = latest(status.lastCheck, it.lastCheck)) }
    }

    override suspend fun checkFinished(check: LastPriceCheck) {
        val uid = currentUid() ?: return
        update(uid) { it.copy(lastCheck = latest(check, it.lastCheck)) }
        server.reportCheck(check)
    }

    /** Another account's leftovers are replaced, not merged. */
    private suspend fun update(uid: String, change: (SavedPriceChecks) -> SavedPriceChecks) = store.update { saved ->
        change(saved?.takeIf { it.owner == uid } ?: SavedPriceChecks(uid, null, null))
    }

    private fun latest(a: LastPriceCheck?, b: LastPriceCheck?): LastPriceCheck? =
        if (a == null || (b != null && b.at >= a.at)) b else a
}
