package com.sbdev.project.wishvault.api

import com.sbdev.project.wishvault.api.config.AppConfig
import com.sbdev.project.wishvault.api.config.DatabaseConfig
import com.sbdev.project.wishvault.api.config.appModule
import com.sbdev.project.wishvault.api.model.CategoryBody
import com.sbdev.project.wishvault.api.model.CategoryDto
import com.sbdev.project.wishvault.api.model.ChangesResponse
import com.sbdev.project.wishvault.api.model.ItemBody
import com.sbdev.project.wishvault.api.model.ItemDto
import com.sbdev.project.wishvault.api.model.PricePointDto
import com.sbdev.project.wishvault.api.model.UpsertResult
import com.sbdev.project.wishvault.api.model.WishlistBody
import com.sbdev.project.wishvault.api.model.WishlistDto
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import com.sbdev.project.wishvault.api.db.WishlistItems
import com.sbdev.project.wishvault.api.jobs.FetchResult
import com.sbdev.project.wishvault.api.jobs.PriceRecorder
import java.time.Instant
import java.time.ZoneOffset
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/** The sync API end to end: HTTP, validation, repositories and PostgreSQL (only sign-in is faked). */
class SyncApiTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val config = AppConfig(port = 0, database = DatabaseConfig.fromUrl(TestDatabase.jdbcUrl(), user = "postgres"))

    private fun ApplicationTestBuilder.setUp() {
        application { module(appModule(config), fakeFirebaseModule()) }
    }

    /** A signed-in user talking to the API. */
    private inner class Device(private val client: HttpClient, val uid: String = "uid-" + Uuid.random()) {
        private val token = "Bearer good:$uid:$uid@example.com"

        suspend fun put(path: String, body: String): HttpResponse = client.put("/api/v1$path") {
            header(HttpHeaders.Authorization, token)
            contentType(ContentType.Application.Json)
            setBody(body)
        }

        suspend fun delete(path: String): HttpResponse =
            client.delete("/api/v1$path") { header(HttpHeaders.Authorization, token) }

        suspend fun get(path: String): HttpResponse =
            client.get("/api/v1$path") { header(HttpHeaders.Authorization, token) }

        suspend fun putList(id: String, body: WishlistBody): UpsertResult<WishlistDto> =
            put("/lists/$id", json.encodeToString(WishlistBody.serializer(), body)).decodeOk()

        suspend fun putCategory(id: String, body: CategoryBody): UpsertResult<CategoryDto> =
            put("/categories/$id", json.encodeToString(CategoryBody.serializer(), body)).decodeOk()

        suspend fun putItem(id: String, body: ItemBody): UpsertResult<ItemDto> =
            put("/items/$id", json.encodeToString(ItemBody.serializer(), body)).decodeOk()

        suspend fun changes(since: Long = 0, limit: Int? = null): ChangesResponse =
            get("/changes?since=$since" + (limit?.let { "&limit=$it" } ?: "")).decodeOk()

        suspend fun history(itemId: String): List<PricePointDto> = get("/items/$itemId/history").decodeOk()

        /** Creates a list and returns its ID. */
        suspend fun newList(name: String = "Gadgets"): String =
            Uuid.random().toString().also { putList(it, list(name)) }
    }

    private suspend inline fun <reified T> HttpResponse.decodeOk(): T {
        val text = bodyAsText()
        assertEquals(HttpStatusCode.OK, status, text)
        return json.decodeFromString(text)
    }

    private fun list(name: String = "Gadgets", updatedAt: Long = T0, deletedAt: Long? = null) =
        WishlistBody(name = name, emoji = "🎧", sortIndex = 1, createdAt = T0, updatedAt = updatedAt, deletedAt = deletedAt)

    private fun item(listId: String, name: String = "Headphones", price: Double? = 1899.0, updatedAt: Long = T0, categoryId: String? = null) =
        ItemBody(
            listId = listId, categoryId = categoryId, name = name, url = "https://amzn.in/d/abc",
            currentPrice = price, targetPrice = 1500.0, currency = "INR", priority = 2,
            createdAt = T0, updatedAt = updatedAt,
        )

    // Upserts and last-write-wins

    @Test
    fun `put creates, and a retry is a harmless no-op`() = testApplication {
        setUp()
        val device = Device(client)
        val id = Uuid.random().toString()

        val first = device.putList(id, list())
        assertTrue(first.applied)
        assertEquals("Gadgets", first.entity.name)
        assertEquals(T0, first.entity.updatedAt)

        val retry = device.putList(id, list())
        assertFalse(retry.applied)
        assertEquals(first.entity, retry.entity)
        assertEquals(1, device.changes().lists.size)
    }

    @Test
    fun `newer edit wins, older edit gets the server version back`() = testApplication {
        setUp()
        val device = Device(client)
        val id = Uuid.random().toString()
        device.putList(id, list("v1", updatedAt = T0))

        val newer = device.putList(id, list("v2", updatedAt = T0 + 1_000))
        assertTrue(newer.applied)
        assertEquals("v2", newer.entity.name)

        val stale = device.putList(id, list("stale", updatedAt = T0 + 500))
        assertFalse(stale.applied)
        assertEquals("v2", stale.entity.name)
    }

    @Test
    fun `concurrent edits of one item converge on the newest`() = testApplication {
        setUp()
        val device = Device(client)
        val listId = device.newList()
        val itemId = Uuid.random().toString()
        coroutineScope {
            (1..8).map { n -> async { device.putItem(itemId, item(listId, name = "v$n", updatedAt = T0 + n)) } }.awaitAll()
        }
        assertEquals("v8", device.changes().items.single().name)
    }

    @Test
    fun `items round-trip every field`() = testApplication {
        setUp()
        val device = Device(client)
        val listId = device.newList()
        val categoryId = Uuid.random().toString()
        device.putCategory(categoryId, CategoryBody("Audio", color = -16711936, background = -1, icon = "headphones", createdAt = T0, updatedAt = T0))

        val body = item(listId, categoryId = categoryId).copy(
            note = "Wait for a sale", normalizedUrl = "https://amazon.in/dp/B0FMDL81GS", productHash = "abc123",
            imageUrl = "https://m.media-amazon.com/images/I/x.jpg", initialPrice = 2499.0, previousPrice = 1999.0,
            status = "PAUSED", isPurchased = true, purchasedAt = T0 + 5, targetDate = T0 + 86_400_000,
        )
        val saved = device.putItem(Uuid.random().toString(), body).entity
        assertEquals(categoryId, saved.categoryId)
        assertEquals("Wait for a sale", saved.note)
        assertEquals(1899.0, saved.currentPrice)
        assertEquals(2499.0, saved.initialPrice)
        assertEquals("PAUSED", saved.status)
        assertTrue(saved.isPurchased)
        assertEquals(T0 + 86_400_000, saved.targetDate)
        assertNull(saved.lastCheckedAt)
        assertEquals(false, saved.checkBlocked)
    }

    @Test
    fun `items without a price are fine`() = testApplication {
        setUp()
        val device = Device(client)
        val saved = device.putItem(Uuid.random().toString(), item(device.newList(), price = null)).entity
        assertNull(saved.currentPrice)
    }

    @Test
    fun `timestamps from a fast device clock are clamped to now`() = testApplication {
        setUp()
        val device = Device(client)
        val farFuture = System.currentTimeMillis() + 7 * 86_400_000L
        val saved = device.putList(Uuid.random().toString(), list(updatedAt = farFuture)).entity
        assertTrue(saved.updatedAt <= System.currentTimeMillis(), "updatedAt was not clamped")
    }

    // Deletes

    @Test
    fun `delete leaves a tombstone in the feed and is idempotent`() = testApplication {
        setUp()
        val device = Device(client)
        val listId = device.newList()
        val itemId = Uuid.random().toString()
        device.putItem(itemId, item(listId))

        assertEquals(HttpStatusCode.NoContent, device.delete("/items/$itemId?deletedAt=${T0 + 10}").status)
        assertEquals(HttpStatusCode.NoContent, device.delete("/items/$itemId?deletedAt=${T0 + 10}").status)
        assertEquals(HttpStatusCode.NoContent, device.delete("/items/${Uuid.random()}").status)

        assertEquals(T0 + 10, device.changes().items.single().deletedAt)
    }

    @Test
    fun `an edit newer than the delete brings the item back, an older one does not`() = testApplication {
        setUp()
        val device = Device(client)
        val listId = device.newList()
        val itemId = Uuid.random().toString()
        device.putItem(itemId, item(listId, updatedAt = T0))
        device.delete("/items/$itemId?deletedAt=${T0 + 100}")

        assertFalse(device.putItem(itemId, item(listId, updatedAt = T0 + 50)).applied)
        val revived = device.putItem(itemId, item(listId, updatedAt = T0 + 200))
        assertTrue(revived.applied)
        assertNull(revived.entity.deletedAt)
    }

    @Test
    fun `deleting a list deletes its items`() = testApplication {
        setUp()
        val device = Device(client)
        val listId = device.newList()
        repeat(2) { device.putItem(Uuid.random().toString(), item(listId)) }

        device.delete("/lists/$listId?deletedAt=${T0 + 100}")
        val changes = device.changes()
        assertEquals(T0 + 100, changes.lists.single().deletedAt)
        assertTrue(changes.items.all { it.deletedAt == T0 + 100 })
    }

    @Test
    fun `a list tombstone sent by PUT also deletes its items`() = testApplication {
        setUp()
        val device = Device(client)
        val listId = device.newList()
        device.putItem(Uuid.random().toString(), item(listId))

        device.putList(listId, list(updatedAt = T0 + 100, deletedAt = T0 + 100))
        assertEquals(T0 + 100, device.changes().items.single().deletedAt)
    }

    // Owner scoping

    @Test
    fun `users only ever see and change their own data`() = testApplication {
        setUp()
        val alice = Device(client)
        val bob = Device(client)
        val aliceList = alice.newList()
        val aliceItem = Uuid.random().toString()
        alice.putItem(aliceItem, item(aliceList))

        // Bob can't see Alice's rows.
        val bobChanges = bob.changes()
        assertTrue(bobChanges.lists.isEmpty() && bobChanges.items.isEmpty())
        assertEquals(HttpStatusCode.NotFound, bob.get("/items/$aliceItem/history").status)

        // He can't overwrite them, file items under her list, or delete them.
        assertEquals(HttpStatusCode.Conflict, bob.put("/items/$aliceItem", json.encodeToString(ItemBody.serializer(), item(bob.newList(), updatedAt = T0 + 1))).status)
        assertEquals(HttpStatusCode.UnprocessableEntity, bob.put("/items/${Uuid.random()}", json.encodeToString(ItemBody.serializer(), item(aliceList))).status)
        assertEquals(HttpStatusCode.NoContent, bob.delete("/items/$aliceItem?deletedAt=${T0 + 100}").status)

        val aliceView = alice.changes().items.single()
        assertEquals("Headphones", aliceView.name)
        assertNull(aliceView.deletedAt)
    }

    @Test
    fun `items need a known list and category of the caller`() = testApplication {
        setUp()
        val device = Device(client)
        val unknownList = device.put("/items/${Uuid.random()}", json.encodeToString(ItemBody.serializer(), item(Uuid.random().toString())))
        assertEquals(HttpStatusCode.UnprocessableEntity, unknownList.status)

        val unknownCategory = device.put(
            "/items/${Uuid.random()}",
            json.encodeToString(ItemBody.serializer(), item(device.newList(), categoryId = Uuid.random().toString())),
        )
        assertEquals(HttpStatusCode.UnprocessableEntity, unknownCategory.status)
    }

    // Validation

    @Test
    fun `invalid input is rejected`() = testApplication {
        setUp()
        val device = Device(client)
        val listId = device.newList()
        val newItem = { "/items/${Uuid.random()}" }
        fun body(item: ItemBody) = json.encodeToString(ItemBody.serializer(), item)

        assertEquals(HttpStatusCode.UnprocessableEntity, device.put(newItem(), body(item(listId, name = "  "))).status)
        assertEquals(HttpStatusCode.UnprocessableEntity, device.put(newItem(), body(item(listId, price = -1.0))).status)
        assertEquals(HttpStatusCode.UnprocessableEntity, device.put(newItem(), body(item(listId).copy(status = "SOLD"))).status)
        assertEquals(HttpStatusCode.UnprocessableEntity, device.put(newItem(), body(item(listId).copy(listId = "nope"))).status)
        assertEquals(HttpStatusCode.UnprocessableEntity, device.put(newItem(), body(item(listId).copy(createdAt = 5))).status)
        assertEquals(HttpStatusCode.BadRequest, device.put("/items/not-a-uuid", body(item(listId))).status)
        assertEquals(HttpStatusCode.BadRequest, device.put(newItem(), """{"name": """).status)
        assertEquals(HttpStatusCode.BadRequest, device.put(newItem(), """{"name": "x"}""").status) // required fields missing
        assertEquals(HttpStatusCode.BadRequest, device.get("/changes?since=-1").status)
        assertEquals(HttpStatusCode.BadRequest, device.get("/changes?limit=0").status)
    }

    @Test
    fun `sync endpoints need sign-in`() = testApplication {
        setUp()
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/changes").status)
        assertEquals(HttpStatusCode.Unauthorized, client.put("/api/v1/lists/${Uuid.random()}").status)
    }

    // Change feed

    @Test
    fun `the cursor only returns what changed since`() = testApplication {
        setUp()
        val device = Device(client)
        val listId = device.newList()
        val first = device.changes()
        assertEquals(1, first.lists.size)
        assertFalse(first.hasMore)

        val nothing = device.changes(first.nextCursor)
        assertTrue(nothing.lists.isEmpty() && nothing.items.isEmpty())
        assertEquals(first.nextCursor, nothing.nextCursor)

        device.putItem(Uuid.random().toString(), item(listId))
        val next = device.changes(first.nextCursor)
        assertEquals(1, next.items.size)
        assertTrue(next.lists.isEmpty())
        assertTrue(next.nextCursor > first.nextCursor)
    }

    @Test
    fun `paging through the feed returns every change exactly once`() = testApplication {
        setUp()
        val device = Device(client)
        val listIds = (1..3).map { device.newList("List $it") }
        val itemIds = (1..7).map { n -> Uuid.random().toString().also { device.putItem(it, item(listIds[n % 3], name = "Item $n")) } }
        // Interleave: a list edit after the items, so kinds are mixed across pages.
        device.putList(listIds[0], list("Renamed", updatedAt = T0 + 1))

        val seenLists = mutableListOf<String>()
        val seenItems = mutableListOf<String>()
        var cursor = 0L
        var pages = 0
        do {
            val page = device.changes(cursor, limit = 2)
            seenLists += page.lists.map { it.id }
            seenItems += page.items.map { it.id }
            assertTrue(page.nextCursor >= cursor)
            cursor = page.nextCursor
            pages++
        } while (page.hasMore && pages < 50)

        assertEquals(itemIds.sorted(), seenItems.sorted())
        assertEquals(listIds.toSet(), seenLists.toSet())
        assertEquals(seenItems.size, seenItems.toSet().size, "an item was returned twice")
        assertTrue(pages > 3)
    }

    // Price history

    @Test
    fun `every new price becomes a point on the chart`() = testApplication {
        setUp()
        val device = Device(client)
        val listId = device.newList()
        val itemId = Uuid.random().toString()

        device.putItem(itemId, item(listId, price = 1999.0, updatedAt = T0))
        device.putItem(itemId, item(listId, name = "Renamed", price = 1999.0, updatedAt = T0 + 1)) // same price
        device.putItem(itemId, item(listId, price = 1899.0, updatedAt = T0 + 2))
        device.putItem(itemId, item(listId, price = 999.0, updatedAt = T0 + 1)) // stale: ignored

        val history = device.history(itemId)
        assertEquals(listOf(1999.0, 1899.0), history.map { it.price })
        assertEquals(listOf(T0, T0 + 2), history.map { it.recordedAt })
    }

    @Test
    fun `stock status is the server's, and an item pointing at another product starts unknown`() = testApplication {
        setUp()
        val device = Device(client)
        val listId = device.newList()
        val id = Uuid.random().toString()
        device.putItem(id, item(listId).copy(productHash = "shoe"))
        transaction(TestDatabase.db) {
            WishlistItems.update({ WishlistItems.id eq Uuid.parse(id) }) { it[stockStatus] = "OUT_OF_STOCK" }
        }

        val renamed = device.putItem(id, item(listId, name = "Renamed", updatedAt = T0 + 1_000).copy(productHash = "shoe"))
        assertEquals("OUT_OF_STOCK", renamed.entity.stockStatus, "an edit doesn't touch it")

        val relinked = device.putItem(id, item(listId, updatedAt = T0 + 2_000).copy(productHash = "boot"))
        assertNull(relinked.entity.stockStatus)
    }

    // Conflicts: user fields and price fields are won apart

    /** The server finds [price] on the item's page at [at] (as the sweep or another phone would). */
    private suspend fun serverFindsPrice(device: Device, itemId: String, price: Double, at: Long) {
        PriceRecorder(TestDatabase.db).apply(
            Uuid.parse(itemId), device.uid, FetchResult.Found(price, "INR"), Instant.ofEpochMilli(at).atOffset(ZoneOffset.UTC),
        )
    }

    @Test
    fun `a server price change leaves the item's edit time alone`() = testApplication {
        setUp()
        val device = Device(client)
        val listId = device.newList()
        val id = Uuid.random().toString()
        device.putItem(id, item(listId, price = 1899.0))

        serverFindsPrice(device, id, 1499.0, at = T0 + 10_000)

        val item = device.changes().items.single { it.id == id }
        assertEquals(1499.0, item.currentPrice)
        assertEquals(T0, item.updatedAt)
        assertEquals(T0 + 10_000, item.priceUpdatedAt)
    }

    @Test
    fun `an offline edit made before a server price change keeps both`() = testApplication {
        setUp()
        val device = Device(client)
        val listId = device.newList()
        val id = Uuid.random().toString()
        device.putItem(id, item(listId, price = 1899.0))
        serverFindsPrice(device, id, 1499.0, at = T0 + 10_000)

        // Renamed offline at T0 + 5s, before the check; uploaded after it with the old price.
        val result = device.putItem(id, item(listId, name = "Renamed", price = 1899.0, updatedAt = T0 + 5_000).copy(priceUpdatedAt = T0))

        assertTrue(result.applied)
        assertEquals("Renamed", result.entity.name)
        assertEquals(1499.0, result.entity.currentPrice)
        assertEquals(1899.0, result.entity.previousPrice)
        assertEquals(listOf(1899.0, 1499.0), device.history(id).map { it.price })
    }

    @Test
    fun `a late offline edit does not roll back a newer server price`() = testApplication {
        setUp()
        val device = Device(client)
        val listId = device.newList()
        val id = Uuid.random().toString()
        device.putItem(id, item(listId, price = 1899.0))
        serverFindsPrice(device, id, 1499.0, at = T0 + 10_000)

        // Edited after the check, by a device that hadn't synced it yet.
        val result = device.putItem(id, item(listId, name = "Renamed", price = 1899.0, updatedAt = T0 + 20_000).copy(priceUpdatedAt = T0))

        assertEquals("Renamed", result.entity.name)
        assertEquals(T0 + 20_000, result.entity.updatedAt)
        assertEquals(1499.0, result.entity.currentPrice)
        assertEquals(T0 + 10_000, result.entity.priceUpdatedAt)
    }

    @Test
    fun `a price the user typed after the server's wins`() = testApplication {
        setUp()
        val device = Device(client)
        val listId = device.newList()
        val id = Uuid.random().toString()
        device.putItem(id, item(listId, price = 1899.0))
        serverFindsPrice(device, id, 1499.0, at = T0 + 10_000)

        val result = device.putItem(id, item(listId, price = 1299.0, updatedAt = T0 + 20_000).copy(priceUpdatedAt = T0 + 20_000))

        assertTrue(result.applied)
        assertEquals(1299.0, result.entity.currentPrice)
        assertEquals(listOf(1899.0, 1499.0, 1299.0), device.history(id).map { it.price })
    }

    @Test
    fun `an upload that loses both groups changes nothing`() = testApplication {
        setUp()
        val device = Device(client)
        val listId = device.newList()
        val id = Uuid.random().toString()
        device.putItem(id, item(listId, name = "New", price = 1899.0, updatedAt = T0 + 5_000))

        val stale = device.putItem(id, item(listId, name = "Old", price = 999.0, updatedAt = T0 + 1_000))

        assertFalse(stale.applied)
        assertEquals("New", stale.entity.name)
        assertEquals(1899.0, stale.entity.currentPrice)
    }

    @Test
    fun `history of an unknown item is 404`() = testApplication {
        setUp()
        val response = Device(client).get("/items/${Uuid.random()}/history")
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertNotNull(response.headers[HttpHeaders.ContentType])
    }

    private companion object {
        /** 2026-11-01T00:00:00Z */
        const val T0 = 1_793_491_200_000L
    }
}
