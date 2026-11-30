package com.sbdev.project.wishvault.data.notifications

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationPromptControllerTest {

    private var needed = true
    private var now = 1_000_000L
    private val store = object : PromptMemoryStore {
        var value = PromptMemory()
        override suspend fun get() = value
        override suspend fun set(memory: PromptMemory) { value = memory }
    }
    private val controller = NotificationPromptController({ needed }, store, { now })

    @Test
    fun `asks when the permission is needed`() = runTest {
        controller.consider(PromptReason.FIRST_WISH)
        assertEquals(PromptReason.FIRST_WISH, controller.request.value)
    }

    @Test
    fun `doesn't ask when already allowed or not needed on this Android version`() = runTest {
        needed = false
        controller.consider(PromptReason.TARGET_PRICE)
        assertNull(controller.request.value)
    }

    @Test
    fun `a request in progress isn't replaced`() = runTest {
        controller.consider(PromptReason.TARGET_PRICE)
        controller.consider(PromptReason.FIRST_WISH)
        assertEquals(PromptReason.TARGET_PRICE, controller.request.value)
    }

    @Test
    fun `not now waits thirty days`() = runTest {
        controller.consider(PromptReason.FIRST_WISH)
        controller.notNow()
        assertNull(controller.request.value)

        now += NotificationPromptController.SNOOZE_MS - 1
        controller.consider(PromptReason.TARGET_PRICE)
        assertNull(controller.request.value)

        now += 1
        controller.consider(PromptReason.TARGET_PRICE)
        assertEquals(PromptReason.TARGET_PRICE, controller.request.value)
    }

    @Test
    fun `a denial in the system dialog stops asking`() = runTest {
        controller.consider(PromptReason.FIRST_WISH)
        controller.onPermissionResult(granted = false)
        assertNull(controller.request.value)

        now += 10 * NotificationPromptController.SNOOZE_MS
        controller.consider(PromptReason.TARGET_DATE)
        assertNull(controller.request.value)
    }

    @Test
    fun `allowing just closes the request`() = runTest {
        controller.consider(PromptReason.FIRST_WISH)
        controller.onPermissionResult(granted = true)
        assertNull(controller.request.value)
        assertEquals(PromptMemory(), store.value)
    }
}
