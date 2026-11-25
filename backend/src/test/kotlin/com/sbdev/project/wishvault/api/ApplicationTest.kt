package com.sbdev.project.wishvault.api

import com.sbdev.project.wishvault.api.config.AppConfig
import com.sbdev.project.wishvault.api.config.DatabaseConfig
import com.sbdev.project.wishvault.api.model.ApiException
import com.sbdev.project.wishvault.api.model.ProblemDetail
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ApplicationTest {

    private fun ApplicationTestBuilder.setUp(ready: Boolean = true) {
        application {
            module(fakeModule(ready = ready))
            routing {
                get("/test/missing") { throw ApiException(HttpStatusCode.NotFound, "No such wish") }
                get("/test/crash") { error("boom") }
            }
        }
    }

    @Test
    fun `liveness is up`() = testApplication {
        setUp()
        val response = client.get("/health/live")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"status":"UP"}""", response.bodyAsText())
    }

    @Test
    fun `liveness reports the running build when it is known`() = testApplication {
        application {
            module(
                fakeModule(),
                module {
                    single { AppConfig(port = 0, database = DatabaseConfig("jdbc:postgresql://unused/db", null, null), version = "abc123") }
                },
            )
        }
        assertEquals("""{"status":"UP","version":"abc123"}""", client.get("/health/live").bodyAsText())
    }

    @Test
    fun `readiness reflects the database`() = testApplication {
        setUp(ready = true)
        assertEquals(HttpStatusCode.OK, client.get("/health/ready").status)
    }

    @Test
    fun `readiness is 503 when the database is down`() = testApplication {
        setUp(ready = false)
        val response = client.get("/health/ready")
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertEquals(503, response.problem().status)
    }

    @Test
    fun `unknown routes return a problem response`() = testApplication {
        setUp()
        val response = client.get("/nope")
        val problem = response.problem()
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals("Not Found", problem.title)
        assertEquals("/nope", problem.instance)
    }

    @Test
    fun `ApiException keeps its message`() = testApplication {
        setUp()
        val problem = client.get("/test/missing").problem()
        assertEquals(404, problem.status)
        assertEquals("No such wish", problem.detail)
    }

    @Test
    fun `unexpected errors are 500 without leaking details`() = testApplication {
        setUp()
        val response = client.get("/test/crash")
        assertEquals(HttpStatusCode.InternalServerError, response.status)
        assertTrue("boom" !in response.bodyAsText())
    }

    @Test
    fun `echoes a valid request ID and puts it in problems`() = testApplication {
        setUp()
        val response = client.get("/nope") { header(HttpHeaders.XRequestId, "abc-123") }
        assertEquals("abc-123", response.headers[HttpHeaders.XRequestId])
        assertEquals("abc-123", response.problem().requestId)
    }

    @Test
    fun `replaces a missing or unsafe request ID`() = testApplication {
        setUp()
        val generated = client.get("/health/live").headers[HttpHeaders.XRequestId]
        assertNotNull(generated)

        val unsafe = "bad id; with spaces"
        val replaced = client.get("/health/live") { header(HttpHeaders.XRequestId, unsafe) }
            .headers[HttpHeaders.XRequestId]
        assertNotNull(replaced)
        assertNotEquals(unsafe, replaced)
    }

    private suspend fun HttpResponse.problem(): ProblemDetail {
        assertEquals(ContentType("application", "problem+json"), contentType()?.withoutParameters())
        return Json.decodeFromString(bodyAsText())
    }
}
