package com.sbdev.project.wishvault.api

import com.sbdev.project.wishvault.api.config.AppConfig
import com.sbdev.project.wishvault.api.config.DatabaseConfig
import com.sbdev.project.wishvault.api.config.appModule
import com.sbdev.project.wishvault.api.model.DueItemsResponse
import com.sbdev.project.wishvault.api.model.ItemBody
import com.sbdev.project.wishvault.api.model.ManualCheckResponse
import com.sbdev.project.wishvault.api.model.PriceCheckStatusResponse
import com.sbdev.project.wishvault.api.model.PriceObservationsResult
import com.sbdev.project.wishvault.api.model.WishlistBody
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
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
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/** The phone price-check API end to end (only sign-in is faked). */
class PriceApiTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val config = AppConfig(port = 0, database = DatabaseConfig.fromUrl(TestDatabase.jdbcUrl(), user = "postgres"))

    private fun ApplicationTestBuilder.setUp() {
        application { module(appModule(config), fakeFirebaseModule()) }
    }

    private inner class Device(private val client: HttpClient, val uid: String = "uid-" + Uuid.random()) {
        private val token = "Bearer good:$uid:$uid@example.com"

        suspend fun send(method: String, path: String, body: String? = null): HttpResponse {
            val url = "/api/v1$path"
            return when (method) {
                "GET" -> client.get(url) { header(HttpHeaders.Authorization, token) }
                "PUT" -> client.put(url) {
                    header(HttpHeaders.Authorization, token); contentType(ContentType.Application.Json); setBody(body!!)
                }
                else -> client.post(url) {
                    header(HttpHeaders.Authorization, token)
                    if (body != null) { contentType(ContentType.Application.Json); setBody(body) }
                }
            }
        }

        /** An item tracking product [hash] at [price]; returns its id. */
        suspend fun newItem(hash: String, price: Double): String {
            val listId = Uuid.random().toString()
            send("PUT", "/lists/$listId", json.encodeToString(WishlistBody.serializer(), WishlistBody(name = "L", createdAt = T0, updatedAt = T0)))
                .also { assertEquals(HttpStatusCode.OK, it.status, it.bodyAsText()) }
            val id = Uuid.random().toString()
            val item = ItemBody(
                listId = listId, name = "Shoes", url = "https://www.flipkart.com/p/$hash",
                normalizedUrl = "https://www.flipkart.com/p/$hash", productHash = hash,
                currentPrice = price, currency = "INR", createdAt = T0, updatedAt = T0,
            )
            send("PUT", "/items/$id", json.encodeToString(ItemBody.serializer(), item))
                .also { assertEquals(HttpStatusCode.OK, it.status, it.bodyAsText()) }
            return id
        }
    }

    private suspend inline fun <reified T> HttpResponse.decodeOk(): T {
        val text = bodyAsText()
        assertEquals(HttpStatusCode.OK, status, text)
        return json.decodeFromString(text)
    }

    @Test
    fun `a reading is shared, the product leaves the due list, and check prices is rationed`() = testApplication {
        setUp()
        val hash = "hash-" + Uuid.random()
        val alice = Device(client)
        val bob = Device(client)
        val aliceItem = alice.newItem(hash, 3000.0)
        val bobItem = bob.newItem(hash, 3199.0)
        assertEquals(listOf(bobItem), bob.send("GET", "/prices/due").decodeOk<DueItemsResponse>().itemIds)

        val reading = """{"observations":[{"itemId":"$aliceItem","price":2899.0,"currency":"INR","checkedAt":${System.currentTimeMillis()},"source":"CHECK"}]}"""
        assertEquals(1, alice.send("POST", "/prices/observations", reading).decodeOk<PriceObservationsResult>().accepted)

        assertEquals(emptyList(), bob.send("GET", "/prices/due").decodeOk<DueItemsResponse>().itemIds)
        val bobChanges = bob.send("GET", "/changes?since=0").bodyAsText()
        assertTrue("\"currentPrice\":2899.0" in bobChanges, bobChanges)

        val first = alice.send("POST", "/prices/manual-check").decodeOk<ManualCheckResponse>()
        val second = alice.send("POST", "/prices/manual-check").decodeOk<ManualCheckResponse>()
        assertEquals(true, first.granted)
        assertEquals(false, second.granted)
        assertEquals(first.nextAllowedAt, second.nextAllowedAt)

        val finished = System.currentTimeMillis()
        assertEquals(HttpStatusCode.NoContent, alice.send("POST", "/prices/checks", """{"kind":"MANUAL","finishedAt":$finished}""").status)
        val status = alice.send("GET", "/prices/status").decodeOk<PriceCheckStatusResponse>()
        assertEquals(PriceCheckStatusResponse(finished, "MANUAL", first.nextAllowedAt), status)
        assertEquals(PriceCheckStatusResponse(), bob.send("GET", "/prices/status").decodeOk<PriceCheckStatusResponse>())
        assertEquals(HttpStatusCode.BadRequest, alice.send("POST", "/prices/checks", """{"kind":"SOMETIMES","finishedAt":$finished}""").status)
    }

    @Test
    fun `bad readings are rejected`() = testApplication {
        setUp()
        val alice = Device(client)
        val now = System.currentTimeMillis()
        listOf(
            """{"observations":[{"itemId":"not-a-uuid","price":1.0,"checkedAt":$now}]}""",
            """{"observations":[{"itemId":"${Uuid.random()}","price":-1.0,"checkedAt":$now}]}""",
            """{"observations":[{"itemId":"${Uuid.random()}","price":1.0,"checkedAt":$now,"source":"TYPED"}]}""",
            """{"observations":[${(1..51).joinToString(",") { """{"itemId":"${Uuid.random()}","checkedAt":$now}""" }}]}""",
        ).forEach { body ->
            assertEquals(HttpStatusCode.BadRequest, alice.send("POST", "/prices/observations", body).status, body.take(80))
        }
    }

    @Test
    fun `price endpoints need sign-in`() = testApplication {
        setUp()
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/prices/due").status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/v1/prices/manual-check").status)
    }

    private companion object {
        const val T0 = 1_793_491_200_000L
    }
}
