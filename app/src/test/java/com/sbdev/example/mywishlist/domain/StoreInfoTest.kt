package com.sbdev.example.mywishlist.domain

import com.sbdev.example.mywishlist.books
import com.sbdev.example.mywishlist.domain.model.ItemQuery
import com.sbdev.example.mywishlist.domain.model.StatusFilter
import com.sbdev.example.mywishlist.item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StoreInfoTest {

    @Test
    fun `known stores across domains, subdomains and short links`() {
        assertEquals("Amazon", StoreInfo.from("https://www.amazon.in/dp/B0DK1HNNKH")?.name)
        assertEquals("Amazon", StoreInfo.from("https://amazon.co.uk/dp/X")?.name)
        assertEquals("Amazon", StoreInfo.from("https://amzn.in/d/0iUWQg6V")?.name)
        assertEquals("Flipkart", StoreInfo.from("https://dl.flipkart.com/s/IlOuTYNNNN")?.name)
        assertEquals("Flipkart", StoreInfo.from("https://www.flipkart.com/x/p/itm1")?.name)
        assertEquals("Myntra", StoreInfo.from("https://www.myntra.com/24020338/buy")?.name)
        assertEquals("Tata CLiQ", StoreInfo.from("https://www.tatacliq.com/p-123")?.name)
        assertEquals("amazon", StoreInfo.from("https://m.amazon.com/dp/X")?.key)
    }

    @Test
    fun `unknown sites fall back to their domain`() {
        assertEquals(StoreInfo("shop.example.com", "shop.example.com"), StoreInfo.from("https://shop.example.com/p/1"))
        assertEquals("Decathlon", StoreInfo.from("www.decathlon.in/p/x")?.name)
        // "amazon" must match a domain label, not any host containing the word.
        assertEquals("notamazon.com", StoreInfo.from("https://notamazon.com/p")?.name)
    }

    @Test
    fun `no store without a usable link`() {
        assertNull(StoreInfo.from(""))
        assertNull(StoreInfo.from(null))
        assertNull(StoreInfo.from("not a link"))
    }

    @Test
    fun `item store prefers the resolved link`() {
        val shortened = item(1).copy(link = "https://bit.ly/abc", normalizedUrl = "https://www.flipkart.com/x/p/itm1?pid=A")
        assertEquals("Flipkart", StoreInfo.of(shortened)?.name)
        assertEquals("bit.ly", StoreInfo.of(shortened.copy(normalizedUrl = null))?.name)
    }

    @Test
    fun `store filter combines with category filter and search`() {
        val items = listOf(
            item(1, name = "Phone").copy(link = "https://www.amazon.in/dp/A"),
            item(2, name = "Novel", category = books).copy(link = "https://www.amazon.in/dp/B"),
            item(3, name = "Pants").copy(link = "https://www.flipkart.com/x/p/itm1"),
            item(4, name = "Lamp"),
        )
        fun ids(query: ItemQuery) = items.applyQuery(query.copy(status = StatusFilter.ALL)).map { it.id }.sorted()

        assertEquals(listOf(1L, 2L), ids(ItemQuery(storeKeys = setOf("amazon"))))
        assertEquals(listOf(1L, 2L, 3L), ids(ItemQuery(storeKeys = setOf("amazon", "flipkart"))))
        assertEquals(listOf(2L), ids(ItemQuery(storeKeys = setOf("amazon"), categoryIds = setOf(books.id))))
        assertEquals(listOf(1L), ids(ItemQuery(storeKeys = setOf("amazon"), search = "pho")))
        assertEquals(true, ItemQuery(storeKeys = setOf("amazon")).hasFilters)
    }
}
