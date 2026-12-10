package com.sbdev.project.wishvault.api

import com.sbdev.project.wishvault.api.config.AppConfig
import com.sbdev.project.wishvault.api.config.DatabaseConfig
import com.sbdev.project.wishvault.api.config.appModule
import com.sbdev.project.wishvault.api.db.Categories
import com.sbdev.project.wishvault.api.db.FcmTokens
import com.sbdev.project.wishvault.api.db.PriceHistory
import com.sbdev.project.wishvault.api.db.Users
import com.sbdev.project.wishvault.api.db.WishlistItems
import com.sbdev.project.wishvault.api.db.Wishlists
import com.sbdev.project.wishvault.api.repository.DeviceRepository
import com.sbdev.project.wishvault.api.routes.MeResponse
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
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
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/** Device tokens and account deletion, end to end on PostgreSQL (only Firebase is faked). */
class AccountApiTest {

    private val config = AppConfig(port = 0, database = DatabaseConfig.fromUrl(TestDatabase.jdbcUrl(), user = "postgres"))
    private val identity = FakeIdentityProvider()
    private val devices = DeviceRepository(TestDatabase.db)

    private fun ApplicationTestBuilder.setUp() {
        application { module(appModule(config), fakeFirebaseModule(identity)) }
    }

    private class Caller(private val client: HttpClient, val uid: String = "uid-" + Uuid.random()) {
        private val token = "Bearer good:$uid:$uid@example.com"

        suspend fun send(method: String, path: String, body: String? = null): HttpResponse {
            val build: io.ktor.client.request.HttpRequestBuilder.() -> Unit = {
                header(HttpHeaders.Authorization, token)
                if (body != null) {
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
            }
            return when (method) {
                "GET" -> client.get("/api/v1$path", build)
                "POST" -> client.post("/api/v1$path", build)
                "PUT" -> client.put("/api/v1$path", build)
                "DELETE" -> client.delete("/api/v1$path", build)
                else -> error(method)
            }
        }

        suspend fun registerToken(token: String, model: String? = "Pixel 9") =
            send("POST", "/devices/token", """{"token":"$token"${model?.let { ""","deviceModel":"$it"""" } ?: ""}}""")

        suspend fun unregisterToken(token: String) = send("DELETE", "/devices/token", """{"token":"$token"}""")
    }

    private fun tokensOf(uid: String) = runBlocking { devices.tokensOf(uid) }.toSet()

    // Device tokens

    @Test
    fun `registering a token is idempotent`() = testApplication {
        setUp()
        val caller = Caller(client)
        assertEquals(HttpStatusCode.NoContent, caller.registerToken("tok-a").status)
        assertEquals(HttpStatusCode.NoContent, caller.registerToken("tok-a", model = "Pixel 10").status)
        assertEquals(setOf("tok-a"), tokensOf(caller.uid))
        val model = transaction(TestDatabase.db) {
            FcmTokens.selectAll().where { FcmTokens.token eq "tok-a" }.single()[FcmTokens.deviceModel]
        }
        assertEquals("Pixel 10", model)
    }

    @Test
    fun `a token moves to whoever signs in on that phone`() = testApplication {
        setUp()
        val alice = Caller(client)
        val bob = Caller(client)
        val token = "shared-${Uuid.random()}"
        alice.registerToken(token)
        bob.registerToken(token)
        assertEquals(emptySet(), tokensOf(alice.uid))
        assertEquals(setOf(token), tokensOf(bob.uid))
    }

    @Test
    fun `sign-out removes only the caller's own token`() = testApplication {
        setUp()
        val alice = Caller(client)
        val bob = Caller(client)
        val aliceToken = "a-${Uuid.random()}"
        alice.registerToken(aliceToken)
        bob.registerToken("b-${Uuid.random()}")

        assertEquals(HttpStatusCode.NoContent, bob.unregisterToken(aliceToken).status)
        assertEquals(setOf(aliceToken), tokensOf(alice.uid))

        assertEquals(HttpStatusCode.NoContent, alice.unregisterToken(aliceToken).status)
        assertEquals(HttpStatusCode.NoContent, alice.unregisterToken(aliceToken).status) // already gone
        assertEquals(emptySet(), tokensOf(alice.uid))
    }

    @Test
    fun `only the newest tokens per user are kept`() = testApplication {
        setUp()
        val caller = Caller(client)
        val tokens = (1..DeviceRepository.MAX_TOKENS_PER_USER + 3).map { "t$it-${Uuid.random()}" }
        tokens.forEach { caller.registerToken(it) }
        assertEquals(tokens.takeLast(DeviceRepository.MAX_TOKENS_PER_USER).toSet(), tokensOf(caller.uid))
    }

    @Test
    fun `bad token requests are rejected`() = testApplication {
        setUp()
        val caller = Caller(client)
        assertEquals(HttpStatusCode.UnprocessableEntity, caller.registerToken("   ").status)
        assertEquals(HttpStatusCode.BadRequest, caller.send("POST", "/devices/token", """{"deviceModel":"x"}""").status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/v1/devices/token").status)
    }

    // Account deletion

    @Test
    fun `deleting the account removes every trace of it`() = testApplication {
        setUp()
        val caller = Caller(client)
        val other = Caller(client)
        val (_, itemId) = caller.createListAndItem()
        caller.send("PUT", "/categories/${Uuid.random()}", """{"name":"Audio","color":1,"background":2,"icon":"h","createdAt":$T0,"updatedAt":$T0}""")
        caller.registerToken("tok-${Uuid.random()}")
        other.createListAndItem()

        assertEquals(HttpStatusCode.NoContent, caller.send("DELETE", "/me").status)

        transaction(TestDatabase.db) {
            assertEquals(0, Users.selectAll().where { Users.id eq caller.uid }.count())
            assertEquals(0, Wishlists.selectAll().where { Wishlists.userId eq caller.uid }.count())
            assertEquals(0, Categories.selectAll().where { Categories.userId eq caller.uid }.count())
            assertEquals(0, WishlistItems.selectAll().where { WishlistItems.userId eq caller.uid }.count())
            assertEquals(0, PriceHistory.selectAll().where { PriceHistory.itemId inList listOf(Uuid.parse(itemId)) }.count())
            assertEquals(0, FcmTokens.selectAll().where { FcmTokens.userId eq caller.uid }.count())
            // Someone else's data is untouched.
            assertEquals(1, Wishlists.selectAll().where { Wishlists.userId eq other.uid }.count())
        }
        assertEquals(listOf(caller.uid), identity.deleted)
    }

    @Test
    fun `only accounts switched on in the database are developers`() = testApplication {
        setUp()
        val caller = Caller(client)
        fun developer() = runBlocking { Json.decodeFromString<MeResponse>(caller.send("GET", "/me").bodyAsText()).developer }
        assertEquals(false, developer())

        transaction(TestDatabase.db) { Users.update({ Users.id eq caller.uid }) { it[developer] = true } }
        assertEquals(true, developer())
    }

    @Test
    fun `an old token of a deleted account gets 410 and recreates nothing`() = testApplication {
        setUp()
        val caller = Caller(client)
        val (listId, _) = caller.createListAndItem()
        assertEquals(HttpStatusCode.NoContent, caller.send("DELETE", "/me").status)

        // Another phone still signed in: its ID token stays valid for up to an hour.
        assertEquals(HttpStatusCode.Gone, caller.send("GET", "/changes").status)
        assertEquals(
            HttpStatusCode.Gone,
            caller.send("PUT", "/lists/$listId", """{"name":"Gadgets","createdAt":$T0,"updatedAt":$T0}""").status,
        )
        transaction(TestDatabase.db) {
            assertEquals(0, Users.selectAll().where { Users.id eq caller.uid }.count())
            assertEquals(0, Wishlists.selectAll().where { Wishlists.userId eq caller.uid }.count())
        }
    }

    @Test
    fun `signing in again after deletion starts a fresh, working account`() = testApplication {
        setUp()
        val caller = Caller(client)
        caller.createListAndItem()
        caller.send("DELETE", "/me")

        // Signing in with the same Google account creates a new Firebase account: a new UID.
        val again = Caller(client)
        val me = again.send("GET", "/me")
        assertEquals(HttpStatusCode.OK, me.status)
        assertEquals(again.uid, Json.decodeFromString<MeResponse>(me.bodyAsText()).uid)
        val changes = again.send("GET", "/changes")
        assertEquals(HttpStatusCode.OK, changes.status)
        assertTrue(""""lists":[]""" in changes.bodyAsText())
    }

    @Test
    fun `if Firebase fails the data is still gone and a retry finishes the job`() = testApplication {
        setUp()
        val caller = Caller(client)
        caller.createListAndItem()

        identity.failNext = true
        assertEquals(HttpStatusCode.InternalServerError, caller.send("DELETE", "/me").status)
        transaction(TestDatabase.db) {
            assertEquals(0, Wishlists.selectAll().where { Wishlists.userId eq caller.uid }.count())
        }

        assertEquals(HttpStatusCode.NoContent, caller.send("DELETE", "/me").status)
        assertEquals(listOf(caller.uid), identity.deleted)
        assertEquals(HttpStatusCode.Gone, caller.send("DELETE", "/me").status, "now it is gone for good")
    }

    private suspend fun Caller.createListAndItem(): Pair<String, String> {
        val listId = Uuid.random().toString()
        val itemId = Uuid.random().toString()
        assertEquals(HttpStatusCode.OK, send("PUT", "/lists/$listId", """{"name":"Gadgets","createdAt":$T0,"updatedAt":$T0}""").status)
        assertEquals(
            HttpStatusCode.OK,
            send("PUT", "/items/$itemId", """{"listId":"$listId","name":"Buds","currentPrice":1899.0,"createdAt":$T0,"updatedAt":$T0}""").status,
        )
        return listId to itemId
    }

    private companion object {
        const val T0 = 1_793_491_200_000L
    }
}
