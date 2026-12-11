package com.sbdev.project.wishvault.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit

class WishVaultApiTest {

    private val server = MockWebServer()

    /** Hands out "token-1", "token-2", … on each forced refresh; records the calls. */
    private class FakeTokens(var signedIn: Boolean = true) : IdTokenSource {
        var refreshes = 0
        var failWith: IOException? = null
        override fun idToken(forceRefresh: Boolean): String? {
            failWith?.let { throw it }
            if (!signedIn) return null
            if (forceRefresh) refreshes++
            return "token-${refreshes + 1}"
        }
    }

    private val tokens = FakeTokens()
    private lateinit var api: WishVaultApi

    @Before
    fun setUp() {
        server.start()
        val client = OkHttpClient.Builder()
            .addInterceptor(FirebaseAuthInterceptor(tokens))
            .authenticator(TokenRefreshAuthenticator(tokens))
            .readTimeout(2, TimeUnit.SECONDS)
            .build()
        api = WishVaultApi(client, server.url("/").toString(), Dispatchers.Unconfined)
    }

    @After
    fun tearDown() = server.shutdown()

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun problem(code: Int, detail: String, requestId: String = "req-1") =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/problem+json")
            .setBody("""{"title":"Error","status":$code,"detail":"$detail","requestId":"$requestId"}""")

    @Test
    fun `sends the ID token and decodes the response`() = runTest {
        server.enqueue(json("""{"uid":"u1","email":"a@b.c","createdAt":"2026-01-01T00:00:00Z","extra":1}"""))

        val result = api.me()

        assertEquals(ApiResult.Success(MeDto("u1", "a@b.c", null, "2026-01-01T00:00:00Z")), result)
        val request = server.takeRequest()
        assertEquals("/api/v1/me", request.path)
        assertEquals("Bearer token-1", request.getHeader("Authorization"))
    }

    @Test
    fun `on 401 refreshes the token and retries once`() = runTest {
        server.enqueue(problem(401, "expired"))
        server.enqueue(json("""{"uid":"u1","createdAt":"x"}"""))

        val result = api.me()

        assertTrue(result is ApiResult.Success)
        assertEquals("Bearer token-1", server.takeRequest().getHeader("Authorization"))
        assertEquals("Bearer token-2", server.takeRequest().getHeader("Authorization"))
        assertEquals(1, tokens.refreshes)
    }

    @Test
    fun `a second 401 is final`() = runTest {
        server.enqueue(problem(401, "invalid", requestId = "r1"))
        server.enqueue(problem(401, "still invalid", requestId = "r2"))
        server.enqueue(json("""{"uid":"u1","createdAt":"x"}""")) // must not be reached

        val result = api.me()

        assertEquals(ApiResult.Failure(ApiError.Unauthorized("still invalid", "r2")), result)
        assertEquals(2, server.requestCount)
        assertEquals(1, tokens.refreshes)
    }

    @Test
    fun `410 means the account was deleted, and says so`() = runTest {
        var deletedCalls = 0
        val client = OkHttpClient.Builder().addInterceptor(FirebaseAuthInterceptor(tokens)).build()
        val api = WishVaultApi(client, server.url("/").toString(), Dispatchers.Unconfined) { deletedCalls++ }
        server.enqueue(problem(410, "This account was deleted", requestId = "r9"))

        assertEquals(ApiResult.Failure(ApiError.AccountDeleted("r9")), api.changes(since = 0))
        assertEquals(1, deletedCalls)
        assertFalse(ApiError.AccountDeleted("r9").isRetryable)
    }

    @Test
    fun `signed out fails without calling the server`() = runTest {
        tokens.signedIn = false

        assertEquals(ApiResult.Failure(ApiError.NotSignedIn), api.me())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `failing to get a token is a network error`() = runTest {
        tokens.failWith = IOException("offline")

        val error = (api.me() as ApiResult.Failure).error

        assertTrue(error is ApiError.Network)
        assertTrue(error.isRetryable)
    }

    @Test
    fun `dropped connection is a network error`() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))

        val error = (api.changes(since = 0) as ApiResult.Failure).error

        assertTrue(error is ApiError.Network)
    }

    @Test
    fun `problem details map to typed errors`() = runTest {
        server.enqueue(problem(422, "name must not be blank", requestId = "r-422"))
        server.enqueue(problem(404, "No such item"))
        server.enqueue(problem(503, "Can't verify sign-in right now"))
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "30").setHeader("X-Request-Id", "r-429"))

        val body = WishlistBody(name = "", createdAt = 1, updatedAt = 1)
        val rejected = (api.putList("id", body) as ApiResult.Failure).error
        assertEquals(ApiError.Rejected(422, "name must not be blank", "r-422"), rejected)
        assertFalse(rejected.isRetryable)

        assertEquals(ApiError.NotFound("No such item", "req-1"), (api.itemHistory("id") as ApiResult.Failure).error)

        val server503 = (api.changes(0) as ApiResult.Failure).error
        assertEquals(ApiError.Server(503, "Can't verify sign-in right now", "req-1"), server503)
        assertTrue(server503.isRetryable)

        assertEquals(ApiError.RateLimited(30, "r-429"), (api.changes(0) as ApiResult.Failure).error)
    }

    @Test
    fun `malformed JSON is unexpected, not a crash`() = runTest {
        server.enqueue(json("""<html>Bad gateway</html>"""))

        val error = (api.me() as ApiResult.Failure).error

        assertTrue(error is ApiError.Unexpected)
        assertEquals(200, (error as ApiError.Unexpected).status)
    }

    @Test
    fun `put sends the body and decodes the upsert result`() = runTest {
        server.enqueue(
            json(
                """{"applied":false,"entity":{"id":"L1","name":"Server name","emoji":"🎁","sortIndex":2,
                   |"createdAt":1,"updatedAt":9,"changeSeq":42}}""".trimMargin()
            )
        )

        val result = api.putList("L1", WishlistBody(name = "Mine", createdAt = 1, updatedAt = 5))

        val upsert = (result as ApiResult.Success).value
        assertFalse(upsert.applied)
        assertEquals("Server name", upsert.entity.name)
        assertNull(upsert.entity.deletedAt)
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/api/v1/lists/L1", request.path)
        val sent = request.body.readUtf8()
        // Defaults are sent; null fields are left out.
        assertEquals("""{"name":"Mine","emoji":"","sortIndex":0,"createdAt":1,"updatedAt":5}""", sent)
    }

    @Test
    fun `delete and changes put their parameters in the query`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(json("""{"lists":[],"categories":[],"items":[],"nextCursor":7,"hasMore":false}"""))

        assertEquals(ApiResult.Success(Unit), api.deleteItem("I1", deletedAt = 123))
        val changes = (api.changes(since = 5, limit = 100) as ApiResult.Success).value

        assertEquals(7, changes.nextCursor)
        val delete = server.takeRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("/api/v1/items/I1?deletedAt=123", delete.path)
        assertEquals("/api/v1/changes?since=5&limit=100", server.takeRequest().path)
    }

    @Test
    fun `device token removal sends the token in the body`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))

        assertEquals(ApiResult.Success(Unit), api.unregisterDeviceToken("fcm-token"))

        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/api/v1/devices/token", request.path)
        assertEquals("""{"token":"fcm-token"}""", request.body.readUtf8())
    }
}
