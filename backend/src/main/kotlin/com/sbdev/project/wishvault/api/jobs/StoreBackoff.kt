package com.sbdev.project.wishvault.api.jobs

import java.net.URI
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.toJavaDuration

/**
 * Leaves a store alone for a while after it answers with a bot check, instead of hammering it
 * with the rest of the sweep's requests. Each block in a row doubles the pause, from [initial]
 * up to [max]; a successful page load ends it. Kept for the life of the server process.
 */
class StoreBackoff(
    private val initial: Duration,
    private val max: Duration,
    private val now: () -> Instant = Instant::now,
) {
    private data class State(val until: Instant, val strikes: Int)

    private val states = ConcurrentHashMap<String, State>()

    fun isBackingOff(store: String): Boolean = states[store]?.until?.isAfter(now()) == true

    fun blocked(store: String) {
        states.compute(store) { _, old ->
            val strikes = (old?.strikes ?: 0) + 1
            val pause = (initial * (1L shl (strikes - 1).coerceAtMost(20)).toDouble()).coerceAtMost(max)
            State(now().plus(pause.toJavaDuration()), strikes)
        }
    }

    fun succeeded(store: String) {
        states.remove(store)
    }

    companion object {
        /** Two-part public suffixes common among the shops users save (amazon.co.uk, …). */
        private val twoPartSuffixes = setOf("co.uk", "co.in", "co.jp", "com.au", "com.br", "com.mx", "com.sg", "co.nz", "com.tr")

        /**
         * The store a link belongs to: its registrable domain, so `www.amazon.in`, `m.amazon.in`
         * and `amazon.in` are one store. Null for unusable links.
         */
        fun storeOf(url: String): String? {
            val host = runCatching { URI(url).host }.getOrNull()?.lowercase()?.trimEnd('.') ?: return null
            val labels = host.split('.').filter { it.isNotEmpty() }
            if (labels.size <= 2) return labels.joinToString(".")
            val lastTwo = labels.takeLast(2).joinToString(".")
            return if (lastTwo in twoPartSuffixes) labels.takeLast(3).joinToString(".") else lastTwo
        }
    }
}
