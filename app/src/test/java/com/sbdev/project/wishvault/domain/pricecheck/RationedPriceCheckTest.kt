package com.sbdev.project.wishvault.domain.pricecheck

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RationedPriceCheckTest {

    private class MemoryStore : RationStore {
        override val saved = MutableStateFlow<SavedPriceChecks?>(null)
        override suspend fun update(transform: (SavedPriceChecks?) -> SavedPriceChecks) {
            saved.value = transform(saved.value)
        }
    }

    private class FakeServer : PriceCheckServer {
        var slot: ServerSlot? = null
        var status: ServerStatus? = null
        val reported = mutableListOf<LastPriceCheck>()
        var calls = 0
        override suspend fun takeSlot(): ServerSlot? { calls++; return slot }
        override suspend fun status(): ServerStatus? { calls++; return status }
        override suspend fun reportCheck(check: LastPriceCheck) { calls++; reported += check }
    }

    private class Setup(uid: String?) {
        val uidFlow = MutableStateFlow(uid)
        val store = MemoryStore()
        val server = FakeServer()
        var started = 0
        val check = RationedPriceCheck(
            currentUid = { uidFlow.value },
            uidFlow = uidFlow,
            server = server,
            store = store,
            startCheck = { started++ },
        )
    }

    @Test
    fun `a granted slot starts the check and is remembered`() = runTest {
        val s = Setup("u1").apply { server.slot = ServerSlot(granted = true, nextAllowedAt = 50_000L) }
        assertEquals(ManualCheckResult.Started(50_000L), s.check.request())
        assertEquals(1, s.started)
        assertEquals(50_000L, s.check.nextAllowedAt.first())
    }

    @Test
    fun `a refused slot does not start the check`() = runTest {
        val s = Setup("u1").apply { server.slot = ServerSlot(granted = false, nextAllowedAt = 70_000L) }
        assertEquals(ManualCheckResult.TooSoon(70_000L), s.check.request())
        assertEquals(0, s.started)
        assertEquals(70_000L, s.check.nextAllowedAt.first())
    }

    @Test
    fun `offline, nothing starts`() = runTest {
        val s = Setup("u1")
        assertEquals(ManualCheckResult.Offline, s.check.request())
        assertEquals(0, s.started)
        assertNull(s.check.nextAllowedAt.first())
    }

    @Test
    fun `signed out, nothing is checked, asked or reported`() = runTest {
        val s = Setup(null).apply { server.slot = ServerSlot(granted = true, nextAllowedAt = 50_000L) }
        assertEquals(ManualCheckResult.Offline, s.check.request())
        s.check.refresh()
        s.check.checkFinished(LastPriceCheck(10L, manual = false))
        assertEquals(0, s.started)
        assertEquals(0, s.server.calls)
        assertNull(s.store.saved.value)
    }

    @Test
    fun `a finished check is shown here and reported to the account's other phones`() = runTest {
        val s = Setup("u1")
        s.check.checkFinished(LastPriceCheck(10_000L, manual = true))
        assertEquals(LastPriceCheck(10_000L, manual = true), s.check.lastCheck.first())
        assertEquals(listOf(LastPriceCheck(10_000L, manual = true)), s.server.reported)
    }

    @Test
    fun `refresh shows another phone's later check and frees the button`() = runTest {
        val s = Setup("u1").apply { server.slot = ServerSlot(granted = true, nextAllowedAt = 50_000L) }
        s.check.request()
        s.check.checkFinished(LastPriceCheck(10_000L, manual = true))

        s.server.status = ServerStatus(LastPriceCheck(20_000L, manual = false), nextAllowedAt = null)
        s.check.refresh()
        assertEquals(LastPriceCheck(20_000L, manual = false), s.check.lastCheck.first())
        assertNull(s.check.nextAllowedAt.first())
    }

    @Test
    fun `refresh keeps this phone's check if the server hasn't heard of it yet`() = runTest {
        val s = Setup("u1")
        s.check.checkFinished(LastPriceCheck(30_000L, manual = false))
        s.server.status = ServerStatus(LastPriceCheck(20_000L, manual = true), nextAllowedAt = 90_000L)
        s.check.refresh()
        assertEquals(LastPriceCheck(30_000L, manual = false), s.check.lastCheck.first())
        assertEquals(90_000L, s.check.nextAllowedAt.first())
    }

    @Test
    fun `refresh while offline changes nothing`() = runTest {
        val s = Setup("u1")
        s.check.checkFinished(LastPriceCheck(30_000L, manual = false))
        s.check.refresh()
        assertEquals(LastPriceCheck(30_000L, manual = false), s.check.lastCheck.first())
    }

    @Test
    fun `another account's saved times are not shown or kept`() = runTest {
        val s = Setup("u1").apply { server.slot = ServerSlot(granted = true, nextAllowedAt = 50_000L) }
        s.check.request()
        s.check.checkFinished(LastPriceCheck(10_000L, manual = true))

        s.uidFlow.value = "u2"
        assertNull(s.check.nextAllowedAt.first())
        assertNull(s.check.lastCheck.first())

        s.check.checkFinished(LastPriceCheck(5_000L, manual = false))
        assertEquals(SavedPriceChecks("u2", null, LastPriceCheck(5_000L, manual = false)), s.store.saved.value)
    }
}
