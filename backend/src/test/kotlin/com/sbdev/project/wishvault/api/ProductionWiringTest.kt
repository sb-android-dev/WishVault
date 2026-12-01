package com.sbdev.project.wishvault.api

import com.sbdev.project.wishvault.api.config.AppConfig
import com.sbdev.project.wishvault.api.config.CronConfig
import com.sbdev.project.wishvault.api.config.DatabaseConfig
import com.sbdev.project.wishvault.api.config.appModule
import com.sbdev.project.wishvault.api.jobs.DatabasePriceSweep
import com.sbdev.project.wishvault.api.jobs.PriceSweep
import com.sbdev.project.wishvault.api.routes.CRON_SECRET_HEADER
import com.sbdev.project.wishvault.api.routes.IDEMPOTENCY_KEY_HEADER
import com.sbdev.project.wishvault.api.routes.MeResponse
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.uuid.Uuid

/** The real Koin graph (pool, Flyway, repositories) on PostgreSQL; only token checks are faked. */
class ProductionWiringTest {

    private val config = AppConfig(
        port = 0,
        database = DatabaseConfig.fromUrl(TestDatabase.jdbcUrl(), user = "postgres"),
    )

    @Test
    fun `migrates on boot, reports ready, and provisions signed-in users`() = testApplication {
        application {
            module(appModule(config), fakeFirebaseModule())
        }
        assertEquals(HttpStatusCode.OK, client.get("/health/ready").status)

        val uid = "uid-" + Uuid.random()
        val response = client.get("/api/v1/me") { header(HttpHeaders.Authorization, "Bearer good:$uid:grace@example.com") }
        assertEquals(HttpStatusCode.OK, response.status)
        val me = Json.decodeFromString<MeResponse>(response.bodyAsText())
        assertEquals(uid, me.uid)
        assertEquals("grace@example.com", me.email)
    }

    @Test
    fun `with CRON_SECRET set, the sweep trigger is wired and accepts`() = testApplication {
        val secret = "c".repeat(CronConfig.MIN_LENGTH)
        val ran = CompletableDeferred<String>()
        application {
            module(
                appModule(config.copy(cron = CronConfig(secret))),
                fakeFirebaseModule(),
                // The real sweep would claim (and fetch) items of the other tests in this shared
                // database; SweepTest covers it on its own database.
                module {
                    single<PriceSweep> { PriceSweep { ran.complete(it) } }
                },
            )
        }
        val response = client.post("/internal/jobs/price-sweep") {
            header(CRON_SECRET_HEADER, secret)
            header(IDEMPOTENCY_KEY_HEADER, "wiring-1")
        }
        assertEquals(HttpStatusCode.Accepted, response.status)
        assertEquals("wiring-1", withTimeout(5_000) { ran.await() })
    }

    @Test
    fun `with CRON_SECRET set, production wiring builds the database sweep`() {
        val app = koinApplication {
            allowOverride(true)
            modules(appModule(config.copy(cron = CronConfig("c".repeat(CronConfig.MIN_LENGTH)))), fakeFirebaseModule())
        }
        try {
            assertIs<DatabasePriceSweep>(app.koin.get<PriceSweep>())
        } finally {
            app.close()
        }
    }

    @Test
    fun `without CRON_SECRET there is no sweep trigger`() = testApplication {
        application {
            module(appModule(config), fakeFirebaseModule())
        }
        assertEquals(HttpStatusCode.NotFound, client.post("/internal/jobs/price-sweep").status)
    }
}
