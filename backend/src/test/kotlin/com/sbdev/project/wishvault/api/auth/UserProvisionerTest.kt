package com.sbdev.project.wishvault.api.auth

import com.sbdev.project.wishvault.api.InMemoryUserRepository
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class UserProvisionerTest {

    private val users = InMemoryUserRepository()
    private var clock = 0L
    private val provisioner = UserProvisioner(users, ttlMillis = 1_000, maxEntries = 2, now = { clock })
    private val ada = FirebaseUserPrincipal("uid-ada", "ada@example.com", "Ada")

    @Test
    fun `provisions once per TTL`() = runBlocking {
        provisioner.ensure(ada)
        clock = 999
        provisioner.ensure(ada)
        assertEquals(1, users.provisionCalls)

        clock = 1_000
        provisioner.ensure(ada)
        assertEquals(2, users.provisionCalls)
    }

    @Test
    fun `changed details bypass the cache`() = runBlocking {
        provisioner.ensure(ada)
        provisioner.ensure(ada.copy(name = "Ada L."))
        assertEquals(2, users.provisionCalls)
        assertEquals("Ada L.", users.users.getValue("uid-ada").displayName)
    }

    @Test
    fun `forget makes the next request provision again`() = runBlocking {
        provisioner.ensure(ada)
        provisioner.forget(ada.uid)
        provisioner.ensure(ada)
        assertEquals(2, users.provisionCalls)
    }

    @Test
    fun `cache stays bounded`() = runBlocking {
        provisioner.ensure(ada)
        provisioner.ensure(ada.copy(uid = "uid-2"))
        provisioner.ensure(ada.copy(uid = "uid-3")) // full: cache cleared, then uid-3 added
        provisioner.ensure(ada)
        assertEquals(4, users.provisionCalls)
    }
}
