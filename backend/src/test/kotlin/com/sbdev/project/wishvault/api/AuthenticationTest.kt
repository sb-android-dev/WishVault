package com.sbdev.project.wishvault.api

import com.sbdev.project.wishvault.api.model.ProblemDetail
import com.sbdev.project.wishvault.api.routes.MeResponse
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AuthenticationTest {

    private val users = InMemoryUserRepository()

    private fun ApplicationTestBuilder.setUp() {
        application { module(fakeModule(users = users)) }
    }

    private suspend fun ApplicationTestBuilder.getMe(authorization: String?): HttpResponse =
        client.get("/api/v1/me") { authorization?.let { header(HttpHeaders.Authorization, it) } }

    @Test
    fun `no credentials is 401 with a Bearer challenge`() = testApplication {
        setUp()
        val response = getMe(null)
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals("""Bearer realm="wishvault"""", response.headers[HttpHeaders.WWWAuthenticate])
        assertEquals(401, response.problem().status)
    }

    @Test
    fun `non-Bearer or empty credentials are treated as missing`() = testApplication {
        setUp()
        for (header in listOf("Basic dXNlcjpwYXNz", "Bearer", "Bearer   ", "garbage")) {
            val response = getMe(header)
            assertEquals(HttpStatusCode.Unauthorized, response.status, header)
            assertEquals("""Bearer realm="wishvault"""", response.headers[HttpHeaders.WWWAuthenticate], header)
        }
    }

    @Test
    fun `invalid token is 401 invalid_token`() = testApplication {
        setUp()
        val response = getMe("Bearer expired")
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals(
            """Bearer realm="wishvault", error="invalid_token"""",
            response.headers[HttpHeaders.WWWAuthenticate],
        )
        assertEquals(0, users.provisionCalls)
    }

    @Test
    fun `verification outage is 503, not 401`() = testApplication {
        setUp()
        val response = getMe("Bearer outage")
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertNull(response.headers[HttpHeaders.WWWAuthenticate])
        assertEquals(503, response.problem().status)
    }

    @Test
    fun `valid token provisions the user and returns their profile`() = testApplication {
        setUp()
        val response = getMe("Bearer good:uid-1:ada@example.com")
        assertEquals(HttpStatusCode.OK, response.status)
        val me = Json.decodeFromString<MeResponse>(response.bodyAsText())
        assertEquals(MeResponse("uid-1", "ada@example.com", "Test User", "2026-01-02T03:04:05Z"), me)
        assertEquals(1, users.provisionCalls)
    }

    @Test
    fun `scheme is case-insensitive`() = testApplication {
        setUp()
        assertEquals(HttpStatusCode.OK, getMe("bearer good:uid-2").status)
    }

    @Test
    fun `repeat requests skip the database provisioning`() = testApplication {
        setUp()
        repeat(3) { getMe("Bearer good:uid-3:a@example.com") }
        assertEquals(1, users.provisionCalls)

        // A changed email is written straight away.
        getMe("Bearer good:uid-3:b@example.com")
        assertEquals(2, users.provisionCalls)
        assertEquals("b@example.com", users.users.getValue("uid-3").email)
    }

    @Test
    fun `health endpoints stay public`() = testApplication {
        setUp()
        assertEquals(HttpStatusCode.OK, client.get("/health/live").status)
        assertEquals(HttpStatusCode.OK, client.get("/health/ready").status)
    }

    private suspend fun HttpResponse.problem(): ProblemDetail = Json.decodeFromString(bodyAsText())
}
