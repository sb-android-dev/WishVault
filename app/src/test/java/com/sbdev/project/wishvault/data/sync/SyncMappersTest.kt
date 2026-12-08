package com.sbdev.project.wishvault.data.sync

import com.sbdev.project.wishvault.data.local.WishItemEntity
import com.sbdev.project.wishvault.data.local.WishlistEntity
import com.sbdev.project.wishvault.data.remote.ItemDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMappersTest {

    private val t = 1_700_000_000_000L

    private fun item(
        price: Double = 100.0,
        targetPrice: Double? = null,
        link: String = "",
        imageUrl: String? = null,
        createdAt: Long = t,
        targetDate: Long? = null,
    ) = WishItemEntity(
        id = 3, uuid = "item-uuid", name = "  Lamp  ", price = price, categoryId = 1, note = "", link = link,
        listId = 1, priority = 2, isPurchased = false, purchasedAt = null, createdAt = createdAt, updatedAt = t + 5,
        targetDate = targetDate, targetPrice = targetPrice, imageUrl = imageUrl, initialPrice = 120.0,
        previousPrice = 110.0, currency = "INR", normalizedUrl = null, productHash = null, hasUnreadDrop = true,
        isAlertDismissed = true, lastCheckedAt = t + 10, syncStatus = "PENDING", priceUpdatedAt = t + 4,
    )

    @Test
    fun `item body carries server ids and trimmed values`() {
        val body = item(link = "https://shop.example.com/p").toBody(listUuid = "list-uuid", categoryUuid = "cat-uuid")

        assertEquals("list-uuid", body.listId)
        assertEquals("cat-uuid", body.categoryId)
        assertEquals("Lamp", body.name)
        assertEquals("https://shop.example.com/p", body.url)
        assertEquals(100.0, body.currentPrice!!, 0.0)
        assertEquals(120.0, body.initialPrice!!, 0.0)
        assertEquals(110.0, body.previousPrice!!, 0.0)
        assertEquals("ACTIVE", body.status)
        assertEquals(t, body.createdAt)
        assertEquals(t + 5, body.updatedAt)
        assertEquals(t + 4, body.priceUpdatedAt)
    }

    @Test
    fun `empty link is sent as no url`() {
        assertNull(item(link = "").toBody("l", null).url)
    }

    @Test
    fun `photos stored on the phone are not uploaded`() {
        assertNull(item(imageUrl = "file:///data/user/0/x/files/images/a.jpg").toBody("l", null).imageUrl)
        assertNull(item(imageUrl = "content://media/1").toBody("l", null).imageUrl)
        assertEquals("https://cdn.example.com/a.jpg", item(imageUrl = "https://cdn.example.com/a.jpg").toBody("l", null).imageUrl)
    }

    @Test
    fun `reaching the target price is reported as status`() {
        assertEquals("TARGET_REACHED", item(price = 90.0, targetPrice = 95.0).toBody("l", null).status)
        assertEquals("ACTIVE", item(price = 100.0, targetPrice = 95.0).toBody("l", null).status)
    }

    @Test
    fun `values the server would reject are brought into range`() {
        val body = item(createdAt = 0, targetDate = 5).toBody("l", null)
        assertEquals(SyncLimits.MIN_TIME, body.createdAt)
        assertNull(body.targetDate)

        val list = WishlistEntity(
            id = 1, uuid = "u", name = "x".repeat(150), emoji = "🎁", createdAt = 0, updatedAt = 0, sortIndex = 0, syncStatus = "PENDING",
        )
        assertEquals(100, list.toBody().name.length)
        assertEquals(SyncLimits.MIN_TIME, list.toBody().updatedAt)
    }

    private fun dto(imageUrl: String? = null, url: String? = null, currentPrice: Double? = 80.0) = ItemDto(
        id = "item-uuid", listId = "list-uuid", categoryId = null, name = "Lamp", note = "n", url = url,
        imageUrl = imageUrl, priority = 7, currentPrice = currentPrice, status = "ACTIVE", isPurchased = true,
        purchasedAt = t, lastCheckedAt = t + 20, createdAt = t, updatedAt = t + 30, changeSeq = 9,
    )

    @Test
    fun `server item keeps the phone's own fields`() {
        val local = item(imageUrl = "file:///photo.jpg")
        val entity = dto(imageUrl = null).toEntity(local, listId = 4, categoryId = 6)

        assertEquals(3L, entity.id)
        assertEquals(4L, entity.listId)
        assertEquals(6L, entity.categoryId)
        assertEquals("file:///photo.jpg", entity.imageUrl) // local photo kept
        assertTrue(entity.hasUnreadDrop)
        assertTrue(entity.isAlertDismissed)
        assertEquals(t + 20, entity.lastCheckedAt) // the later of the two checks
        assertEquals(2, entity.priority) // clamped to the app's range
        assertEquals(80.0, entity.price, 0.0)
        assertEquals(80.0, entity.initialPrice, 0.0) // server had none
        assertEquals("SYNCED", entity.syncStatus)
        assertEquals(false, entity.serverCheckBlocked)
        assertTrue(dto().copy(checkBlocked = true).toEntity(local, 4, 6).serverCheckBlocked) // server decides
        assertEquals("", dto().toEntity(null, 1, 1).link)
    }

    @Test
    fun `server image replaces a web image and a removed one is removed`() {
        val local = item(imageUrl = "https://old.example.com/a.jpg")
        assertEquals("https://new.example.com/b.jpg", dto(imageUrl = "https://new.example.com/b.jpg").toEntity(local, 1, 1).imageUrl)
        assertNull(dto(imageUrl = null).toEntity(local, 1, 1).imageUrl)
    }

    @Test
    fun `new server item gets defaults and a computed link identity`() {
        val entity = dto(url = "https://www.amazon.in/Phone/dp/B0CHX1W1XY/ref=x", currentPrice = null).toEntity(null, 1, 1)

        assertNull(entity.id)
        assertEquals(0.0, entity.price, 0.0)
        assertFalse(entity.hasUnreadDrop)
        assertEquals("https://www.amazon.in/dp/B0CHX1W1XY", entity.normalizedUrl)
        assertEquals(64, entity.productHash?.length)
    }
}
