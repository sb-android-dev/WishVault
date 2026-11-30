package com.sbdev.project.wishvault.data.push

import com.sbdev.project.wishvault.data.remote.ApiError
import com.sbdev.project.wishvault.data.remote.ApiResult
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.domain.auth.AuthUser
import com.sbdev.project.wishvault.domain.auth.SignInResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PushRegistrationTest {

    private class FakeRemote : DeviceRemote {
        val calls = mutableListOf<String>()
        var failWith: ApiError? = null
        override suspend fun registerDeviceToken(token: String, deviceModel: String?): ApiResult<Unit> {
            calls += "register $token $deviceModel"
            return failWith?.let { ApiResult.Failure(it) } ?: ApiResult.Success(Unit)
        }
        override suspend fun unregisterDeviceToken(token: String): ApiResult<Unit> {
            calls += "unregister $token"
            return failWith?.let { ApiResult.Failure(it) } ?: ApiResult.Success(Unit)
        }
    }

    private class FakeTokens : PushTokenSource {
        var token: String? = "t1"
        var deleted = 0
        override suspend fun token() = token
        override suspend fun deleteToken() { deleted++; token = "t${deleted + 1}" }
    }

    private class MemoryStore : PushTokenStore {
        var value: RegisteredToken? = null
        override suspend fun get() = value
        override suspend fun set(value: RegisteredToken?) { this.value = value }
    }

    private class FakeAuth : AuthRepository {
        override val currentUser = MutableStateFlow<AuthUser?>(AuthUser("uid-1", null, null, null))
        override suspend fun signInWithGoogle(idToken: String) = SignInResult.Success
        override suspend fun signOut() { currentUser.value = null }
    }

    private val remote = FakeRemote()
    private val tokens = FakeTokens()
    private val store = MemoryStore()
    private val auth = FakeAuth()
    private val registration = PushRegistration(remote, tokens, store, auth) { "motorola edge 30" }

    @Test
    fun `registers the token once per token and account`() = runTest {
        assertEquals(PushRegistrationResult.Registered, registration.register())
        assertEquals(RegisteredToken("t1", "uid-1"), store.value)
        assertEquals(listOf("register t1 motorola edge 30"), remote.calls)

        assertEquals(PushRegistrationResult.AlreadyRegistered, registration.register())
        assertEquals(1, remote.calls.size)

        tokens.token = "t-new" // Firebase rotated the token
        assertEquals(PushRegistrationResult.Registered, registration.register())
        auth.currentUser.value = AuthUser("uid-2", null, null, null) // another account on this phone
        assertEquals(PushRegistrationResult.Registered, registration.register())
        assertEquals(RegisteredToken("t-new", "uid-2"), store.value)
    }

    @Test
    fun `nothing to do when signed out or without a token`() = runTest {
        auth.currentUser.value = null
        assertEquals(PushRegistrationResult.Skipped, registration.register())
        auth.currentUser.value = AuthUser("uid-1", null, null, null)
        tokens.token = null
        assertEquals(PushRegistrationResult.Skipped, registration.register())
        assertTrue(remote.calls.isEmpty())
    }

    @Test
    fun `a failed registration is retried later`() = runTest {
        remote.failWith = ApiError.Network(IOException("offline"))
        val result = registration.register()
        assertTrue(result is PushRegistrationResult.Failed && result.error.isRetryable)
        assertNull(store.value)

        remote.failWith = null
        assertEquals(PushRegistrationResult.Registered, registration.register())
    }

    @Test
    fun `unregister removes the token from the account and invalidates it`() = runTest {
        registration.register()

        registration.unregister()

        assertEquals("unregister t1", remote.calls.last())
        assertEquals(1, tokens.deleted)
        assertNull(store.value)
    }

    @Test
    fun `unregister still invalidates the token when the server can't be reached`() = runTest {
        registration.register()
        remote.failWith = ApiError.Network(IOException("offline"))

        registration.unregister()

        assertEquals(1, tokens.deleted)
        assertNull(store.value)
    }

    @Test
    fun `unregister doesn't remove a token registered for another account`() = runTest {
        store.value = RegisteredToken("t1", "someone-else")

        registration.unregister()

        assertTrue(remote.calls.none { it.startsWith("unregister") })
        assertEquals(1, tokens.deleted)
    }
}
