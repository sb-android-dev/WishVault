package com.sbdev.project.wishvault.domain.pricecheck

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RationedPriceCheckTest {

    private class MemoryStore : RationStore {
        override val saved = MutableStateFlow<Pair<String, Long>?>(null)
        override suspend fun save(owner: String, nextAllowedAt: Long) {
            saved.value = owner to nextAllowedAt
        }
    }

    private val hours12 = RationedPriceCheck.COOLDOWN_MS

    private class Setup(uid: String?, var slot: ServerSlot? = null, var time: Long = 1_000L) {
        val uidFlow = MutableStateFlow(uid)
        val store = MemoryStore()
        var started = 0
        var serverCalls = 0
        val check = RationedPriceCheck(
            currentUid = { uidFlow.value },
            uidFlow = uidFlow,
            server = { serverCalls++; slot },
            store = store,
            startCheck = { started++ },
            now = { time },
        )
    }

    @Test
    fun `signed in, a granted slot starts the check and is remembered`() = runTest {
        val s = Setup("u1", slot = ServerSlot(granted = true, nextAllowedAt = 50_000L))
        assertEquals(ManualCheckResult.Started(50_000L), s.check.request())
        assertEquals(1, s.started)
        assertEquals(50_000L, s.check.nextAllowedAt.first())
    }

    @Test
    fun `signed in, a refused slot does not start the check`() = runTest {
        val s = Setup("u1", slot = ServerSlot(granted = false, nextAllowedAt = 70_000L))
        assertEquals(ManualCheckResult.TooSoon(70_000L), s.check.request())
        assertEquals(0, s.started)
        assertEquals(70_000L, s.check.nextAllowedAt.first())
    }

    @Test
    fun `signed in and offline, nothing starts`() = runTest {
        val s = Setup("u1", slot = null)
        assertEquals(ManualCheckResult.Offline, s.check.request())
        assertEquals(0, s.started)
        assertNull(s.check.nextAllowedAt.first())
    }

    @Test
    fun `signed out, the phone keeps the 12 hours itself`() = runTest {
        val s = Setup(null)
        assertEquals(ManualCheckResult.Started(1_000L + hours12), s.check.request())
        s.time = 1_000L + hours12 - 1
        assertEquals(ManualCheckResult.TooSoon(1_000L + hours12), s.check.request())
        s.time = 1_000L + hours12
        assertEquals(ManualCheckResult.Started(1_000L + 2 * hours12), s.check.request())
        assertEquals(2, s.started)
        assertEquals(0, s.serverCalls)
    }

    @Test
    fun `another account's saved time is not shown or used`() = runTest {
        val s = Setup("u1", slot = ServerSlot(granted = true, nextAllowedAt = 50_000L))
        s.check.request()
        s.uidFlow.value = "u2"
        assertNull(s.check.nextAllowedAt.first())
        s.uidFlow.value = null
        assertNull(s.check.nextAllowedAt.first())
        assertEquals(ManualCheckResult.Started(1_000L + hours12), s.check.request())
    }
}
