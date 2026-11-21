package com.sbdev.example.mywishlist.domain.url

/** Outcome of following a short link to the page it points at. */
sealed interface ResolveResult {
    data class Resolved(val url: String) : ResolveResult
    /** Network problem or server error; worth trying again later. */
    data object Retryable : ResolveResult
    /** Dead link, redirect loop or too many hops; retrying won't help. */
    data object Permanent : ResolveResult
}

fun interface LinkResolver {
    suspend fun resolve(url: String): ResolveResult
}

/** Schedules background resolution of items whose short links haven't been resolved yet. */
interface LinkResolutionScheduler {
    fun schedule(itemId: Long)

    /** Finds every item still waiting for resolution (e.g. after an update or restore) and schedules it. */
    fun schedulePending()
}
