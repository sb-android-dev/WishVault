package com.sbdev.project.wishvault.data.backup

import com.sbdev.project.wishvault.data.local.WishItemWithCategory
import com.sbdev.project.wishvault.data.mapper.toEntity
import com.sbdev.project.wishvault.item
import org.junit.Assert.assertEquals
import org.junit.Test

class ItemsCsvTest {

    @Test
    fun `each row names its currency, the app's when the item has none`() {
        val rows = listOf(
            item(1, name = "Phone", price = 100.0),
            item(2, name = "Book, signed", price = 12.5, currency = "USD"),
        ).map { WishItemWithCategory(it.copy(listId = 1).toEntity(uuid = "u${it.id}"), category = null) }

        val lines = FileBackupRepository.itemsCsv(mapOf(1L to "Gifts"), rows, appCurrency = "INR").lines()

        assertEquals("List,Name,Price,Currency", lines[0].split(",").take(4).joinToString(","))
        assertEquals(listOf("Gifts", "Phone", "100.0", "INR"), lines[1].split(",").take(4))
        assertEquals("Gifts,\"Book, signed\",12.5,USD", lines[2].split(",").take(5).joinToString(","))
    }
}
