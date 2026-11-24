package com.sbdev.project.wishvault.api

import com.sbdev.project.wishvault.api.auth.TokenVerifier
import com.sbdev.project.wishvault.api.config.AppConfig
import com.sbdev.project.wishvault.api.config.DatabaseConfig
import com.sbdev.project.wishvault.api.config.appModule
import com.sbdev.project.wishvault.api.routes.MeResponse
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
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
            module(appModule(config), module { single<TokenVerifier> { FakeTokenVerifier() } })
        }
        assertEquals(HttpStatusCode.OK, client.get("/health/ready").status)

        val uid = "uid-" + Uuid.random()
        val response = client.get("/api/v1/me") { header(HttpHeaders.Authorization, "Bearer good:$uid:grace@example.com") }
        assertEquals(HttpStatusCode.OK, response.status)
        val me = Json.decodeFromString<MeResponse>(response.bodyAsText())
        assertEquals(uid, me.uid)
        assertEquals("grace@example.com", me.email)
    }
}
