package com.sbdev.project.wishvault.api

import com.sbdev.project.wishvault.api.config.AppConfig
import com.sbdev.project.wishvault.api.config.CronConfig
import com.sbdev.project.wishvault.api.jobs.PriceSweep
import com.sbdev.project.wishvault.api.jobs.SweepLauncher
import com.sbdev.project.wishvault.api.routes.CRON_SECRET_HEADER
import com.sbdev.project.wishvault.api.routes.IDEMPOTENCY_KEY_HEADER
import com.sbdev.project.wishvault.api.routes.SweepAccepted
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.koin.dsl.module
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class JobRoutesTest {

    private val secret = "s".repeat(CronConfig.MIN_LENGTH)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val runs = Collections.synchronizedList(mutableListOf<String>())

    /** Each sweep waits until the test releases it, so "in progress" can be observed. */
    private var release = CompletableDeferred<Unit>()
    private val sweep = PriceSweep { key ->
        runs += key
        release.await()
    }
    private val launcher = SweepLauncher(sweep, scope)

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun ApplicationTestBuilder.setUp(cron: Boolean = true) {
        application {
            module(
                fakeModule(),
                module {
                    if (cron) {
                        single { CronConfig(secret) }
                        single { launcher }
                    }
                },
            )
        }
    }

    private suspend fun ApplicationTestBuilder.trigger(secret: String? = this@JobRoutesTest.secret, key: String? = "run-1-1"): HttpResponse =
        client.post("/internal/jobs/price-sweep") {
            secret?.let { header(CRON_SECRET_HEADER, it) }
            key?.let { header(IDEMPOTENCY_KEY_HEADER, it) }
        }

    private suspend fun awaitIdle() = withTimeout(5_000) {
        while (launcher.current != null) kotlinx.coroutines.delay(10)
    }

    @Test
    fun `accepts at once and sweeps in the background`() = testApplication {
        setUp()
        val response = trigger(key = "sweep-42-1")
        assertEquals(HttpStatusCode.Accepted, response.status)
        assertEquals(SweepAccepted("sweep-42-1", "STARTED"), Json.decodeFromString<SweepAccepted>(response.bodyAsText()))

        // The request returned while the sweep is still running.
        assertEquals("sweep-42-1", launcher.current)
        release.complete(Unit)
        awaitIdle()
        assertEquals(listOf("sweep-42-1"), runs)
    }

    @Test
    fun `a second trigger while a sweep runs starts nothing`() = testApplication {
        setUp()
        assertEquals(HttpStatusCode.Accepted, trigger(key = "a").status)
        val second = trigger(key = "b")
        assertEquals(HttpStatusCode.Accepted, second.status)
        assertEquals("ALREADY_RUNNING", Json.decodeFromString<SweepAccepted>(second.bodyAsText()).status)

        release.complete(Unit)
        awaitIdle()
        assertEquals(listOf("a"), runs)

        // Once it's done, the next trigger runs again.
        release = CompletableDeferred(Unit)
        assertEquals("STARTED", Json.decodeFromString<SweepAccepted>(trigger(key = "c").bodyAsText()).status)
        awaitIdle()
        assertEquals(listOf("a", "c"), runs)
    }

    @Test
    fun `a failed sweep doesn't block the next one`() = testApplication {
        val failing = SweepLauncher({ error("boom") }, scope)
        application {
            module(fakeModule(), module { single { CronConfig(secret) }; single { failing } })
        }
        assertEquals(HttpStatusCode.Accepted, trigger().status)
        withTimeout(5_000) { while (failing.current != null) kotlinx.coroutines.delay(10) }
        assertEquals("STARTED", Json.decodeFromString<SweepAccepted>(trigger(key = "next").bodyAsText()).status)
    }

    @Test
    fun `needs the right secret`() = testApplication {
        setUp()
        assertEquals(HttpStatusCode.Forbidden, trigger(secret = null).status)
        assertEquals(HttpStatusCode.Forbidden, trigger(secret = "wrong").status)
        assertEquals(HttpStatusCode.Forbidden, trigger(secret = secret + "x").status)
        assertEquals(emptyList(), runs)
        assertNull(launcher.current)
    }

    @Test
    fun `needs a usable idempotency key`() = testApplication {
        setUp()
        assertEquals(HttpStatusCode.BadRequest, trigger(key = null).status)
        assertEquals(HttpStatusCode.BadRequest, trigger(key = "has space").status)
        assertEquals(HttpStatusCode.BadRequest, trigger(key = "k".repeat(129)).status)
        assertNull(launcher.current)
    }

    @Test
    fun `without a configured secret the endpoint doesn't exist`() = testApplication {
        setUp(cron = false)
        assertEquals(HttpStatusCode.NotFound, trigger().status)
    }

    @Test
    fun `the secret comes from CRON_SECRET and must be long`() {
        val base = mapOf("DATABASE_URL" to "jdbc:postgresql://localhost/db", "FIREBASE_SERVICE_ACCOUNT_JSON" to "{}")
        assertNull(AppConfig.fromEnv(base).cron)
        assertNull(AppConfig.fromEnv(base + ("CRON_SECRET" to "  ")).cron)
        assertEquals(secret, AppConfig.fromEnv(base + ("CRON_SECRET" to secret)).cron?.secret)
        assertFailsWith<IllegalArgumentException> { AppConfig.fromEnv(base + ("CRON_SECRET" to "short")) }
        assertEquals("CronConfig(secret=***)", CronConfig(secret).toString())
    }
}
