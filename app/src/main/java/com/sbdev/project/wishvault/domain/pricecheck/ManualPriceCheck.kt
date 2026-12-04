package com.sbdev.project.wishvault.domain.pricecheck

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/** What pressing "Check prices" did. */
sealed interface ManualCheckResult {
    /** The check started; the button can be used again at [nextAllowedAt]. */
    data class Started(val nextAllowedAt: Long) : ManualCheckResult

    /** Used within the last 12 hours (on any of the account's devices). */
    data class TooSoon(val nextAllowedAt: Long) : ManualCheckResult

    /** Signed in but the server couldn't be asked: try again when online. */
    data object Offline : ManualCheckResult
}

/** "Check prices": checks every item now, at most once per 12 hours per account. */
interface ManualPriceCheck {
    /** When the button can be used again, as far as this phone knows; null: now. */
    val nextAllowedAt: Flow<Long?>

    suspend fun request(): ManualCheckResult
}

/** The account's slot as the server answered, or null if it couldn't be reached. */
data class ServerSlot(val granted: Boolean, val nextAllowedAt: Long)

/** Where this phone remembers the next allowed time, and for which account ("" signed out). */
interface RationStore {
    val saved: Flow<Pair<String, Long>?>
    suspend fun save(owner: String, nextAllowedAt: Long)
}

/**
 * [ManualPriceCheck] rules. Signed in, the server hands out the slot, so the account's other
 * devices share it; signed out, the phone keeps the 12 hours itself.
 */
class RationedPriceCheck(
    private val currentUid: () -> String?,
    private val uidFlow: Flow<String?>,
    private val server: suspend () -> ServerSlot?,
    private val store: RationStore,
    private val startCheck: () -> Unit,
    private val now: () -> Long,
) : ManualPriceCheck {

    override val nextAllowedAt: Flow<Long?> = combine(store.saved, uidFlow) { saved, uid ->
        saved?.takeIf { it.first == (uid ?: SIGNED_OUT) }?.second
    }

    override suspend fun request(): ManualCheckResult {
        val uid = currentUid()
        if (uid == null) return requestLocally()
        val slot = server() ?: return ManualCheckResult.Offline
        store.save(uid, slot.nextAllowedAt)
        if (!slot.granted) return ManualCheckResult.TooSoon(slot.nextAllowedAt)
        startCheck()
        return ManualCheckResult.Started(slot.nextAllowedAt)
    }

    private suspend fun requestLocally(): ManualCheckResult {
        val time = now()
        val next = store.saved.first()?.takeIf { it.first == SIGNED_OUT }?.second
        if (next != null && next > time) return ManualCheckResult.TooSoon(next)
        val allowedAt = time + COOLDOWN_MS
        store.save(SIGNED_OUT, allowedAt)
        startCheck()
        return ManualCheckResult.Started(allowedAt)
    }

    companion object {
        const val COOLDOWN_MS = 12 * 60 * 60 * 1000L
        private const val SIGNED_OUT = ""
    }
}
