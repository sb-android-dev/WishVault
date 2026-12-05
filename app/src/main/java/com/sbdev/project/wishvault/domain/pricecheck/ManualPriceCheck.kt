package com.sbdev.project.wishvault.domain.pricecheck

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** What pressing "Check prices" did. */
sealed interface ManualCheckResult {
    /** The check started; the button can be used again at [nextAllowedAt]. */
    data class Started(val nextAllowedAt: Long) : ManualCheckResult

    /** Used within the last 12 hours (on any of the account's devices). */
    data class TooSoon(val nextAllowedAt: Long) : ManualCheckResult

    /** The server couldn't be asked (or no one is signed in): try again when online. */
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

/** Where this phone remembers the next allowed time, and for which account. */
interface RationStore {
    val saved: Flow<Pair<String, Long>?>
    suspend fun save(owner: String, nextAllowedAt: Long)
}

/**
 * [ManualPriceCheck] rules: the server hands out the slot, so the account's devices share it.
 * Signed out there is no check (the phone holds no wishlist then).
 */
class RationedPriceCheck(
    private val currentUid: () -> String?,
    private val uidFlow: Flow<String?>,
    private val server: suspend () -> ServerSlot?,
    private val store: RationStore,
    private val startCheck: () -> Unit,
) : ManualPriceCheck {

    override val nextAllowedAt: Flow<Long?> = combine(store.saved, uidFlow) { saved, uid ->
        saved?.takeIf { uid != null && it.first == uid }?.second
    }

    override suspend fun request(): ManualCheckResult {
        val uid = currentUid() ?: return ManualCheckResult.Offline
        val slot = server() ?: return ManualCheckResult.Offline
        store.save(uid, slot.nextAllowedAt)
        if (!slot.granted) return ManualCheckResult.TooSoon(slot.nextAllowedAt)
        startCheck()
        return ManualCheckResult.Started(slot.nextAllowedAt)
    }
}
