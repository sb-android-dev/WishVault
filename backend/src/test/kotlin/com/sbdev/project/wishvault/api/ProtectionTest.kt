package com.sbdev.project.wishvault.api

import com.sbdev.project.wishvault.api.config.AppConfig
import com.sbdev.project.wishvault.api.model.ProblemDetail
import com.sbdev.project.wishvault.api.plugins.ProtectionConfig
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class ProtectionTest {

    private fun ApplicationTestBuilder.setUp(protection: ProtectionConfig) {
        application { module(fakeModule(protection = protection)) }
    }

    private suspend fun ApplicationTestBuilder.me(uid: String, forwardedFor: String? = null): HttpResponse =
        client.get("/api/v1/me") {
            header(HttpHeaders.Authorization, "Bearer good:$uid")
            forwardedFor?.let { header(HttpHeaders.XForwardedFor, it) }
        }

    @Test
    fun `each user has their own budget`() = testApplication {
        setUp(ProtectionConfig(userRequests = 3, ipRequests = 1_000))
        repeat(3) { assertEquals(HttpStatusCode.OK, me("alice").status) }

        val limited = me("alice")
        assertEquals(HttpStatusCode.TooManyRequests, limited.status)
        val retryAfter = limited.headers[HttpHeaders.RetryAfter]?.toLongOrNull()
        assertNotNull(retryAfter, "Retry-After missing")
        assertTrue(retryAfter in 1..60)
        val problem = Json.decodeFromString<ProblemDetail>(limited.bodyAsText())
        assertEquals(429, problem.status)

        assertEquals(HttpStatusCode.OK, me("bob").status)
    }

    @Test
    fun `an IP's budget covers everyone behind it, signed in or not`() = testApplication {
        setUp(ProtectionConfig(userRequests = 1_000, ipRequests = 4))
        repeat(2) { assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/me").status) }
        assertEquals(HttpStatusCode.OK, me("alice").status)
        assertEquals(HttpStatusCode.OK, me("bob").status)
        assertEquals(HttpStatusCode.TooManyRequests, me("carol").status)
    }

    @Test
    fun `liveness is never limited, readiness is`() = testApplication {
        setUp(ProtectionConfig(ipRequests = 2))
        repeat(20) { assertEquals(HttpStatusCode.OK, client.get("/health/live").status) }
        repeat(2) { assertEquals(HttpStatusCode.OK, client.get("/health/ready").status) }
        assertEquals(HttpStatusCode.TooManyRequests, client.get("/health/ready").status)
    }

    @Test
    fun `X-Forwarded-For is ignored unless behind a proxy`() = testApplication {
        setUp(ProtectionConfig(userRequests = 1_000, ipRequests = 2, behindProxy = false))
        // Faking a different IP per request doesn't help: they all count as this connection.
        assertEquals(HttpStatusCode.OK, me("a", forwardedFor = "1.1.1.1").status)
        assertEquals(HttpStatusCode.OK, me("b", forwardedFor = "2.2.2.2").status)
        assertEquals(HttpStatusCode.TooManyRequests, me("c", forwardedFor = "3.3.3.3").status)
    }

    @Test
    fun `behind a proxy, the last forwarded hop is the client`() = testApplication {
        setUp(ProtectionConfig(userRequests = 1_000, ipRequests = 2, behindProxy = true))
        // The proxy appends the real client IP last; a client-supplied first entry is ignored.
        repeat(2) { assertEquals(HttpStatusCode.OK, me("a", forwardedFor = "6.6.6.6, 10.0.0.1").status) }
        assertEquals(HttpStatusCode.TooManyRequests, me("a2", forwardedFor = "7.7.7.7, 10.0.0.1").status)
        assertEquals(HttpStatusCode.OK, me("b", forwardedFor = "10.0.0.2").status)
    }

    @Test
    fun `oversized bodies are rejected with 413`() = testApplication {
        setUp(ProtectionConfig(maxBodyBytes = 1_024))
        val note = "x".repeat(2_000)
        val response = client.put("/api/v1/lists/${Uuid.random()}") {
            header(HttpHeaders.Authorization, "Bearer good:alice")
            contentType(ContentType.Application.Json)
            setBody("""{"name":"$note","createdAt":1793491200000,"updatedAt":1793491200000}""")
        }
        assertEquals(HttpStatusCode.PayloadTooLarge, response.status)
        assertEquals(413, Json.decodeFromString<ProblemDetail>(response.bodyAsText()).status)
    }

    @Test
    fun `BEHIND_PROXY comes from the environment`() {
        val base = mapOf("DATABASE_URL" to "postgresql://localhost/db", "FIREBASE_SERVICE_ACCOUNT_JSON" to "{}")
        assertEquals(false, AppConfig.fromEnv(base).behindProxy)
        assertEquals(true, AppConfig.fromEnv(base + ("BEHIND_PROXY" to "true")).behindProxy)
    }
}
