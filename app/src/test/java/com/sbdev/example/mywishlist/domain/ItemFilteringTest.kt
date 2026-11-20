package com.sbdev.example.mywishlist.domain

import com.sbdev.example.mywishlist.books
import com.sbdev.example.mywishlist.domain.model.ItemQuery
import com.sbdev.example.mywishlist.domain.model.Priority
import com.sbdev.example.mywishlist.domain.model.SortOrder
import com.sbdev.example.mywishlist.domain.model.StatusFilter
import com.sbdev.example.mywishlist.item
import org.junit.Assert.assertEquals
import org.junit.Test

class ItemFilteringTest {

    private val items = listOf(
        item(1, name = "Headphones", price = 300.0, priority = Priority.HIGH),
        item(2, name = "Kotlin in Action", price = 50.0, category = books, note = "2nd edition"),
        item(3, name = "Keyboard", price = 120.0, purchased = true),
        item(4, name = "Monitor", price = 900.0, priority = Priority.LOW, targetDate = 5_000),
        item(5, name = "Mouse", price = 40.0, targetDate = 2_000),
    )

    private fun ids(query: ItemQuery) = items.applyQuery(query).map { it.id }

    @Test
    fun `active filter hides purchased items, newest first by default`() {
        assertEquals(listOf(5L, 4L, 2L, 1L), ids(ItemQuery()))
    }

    @Test
    fun `purchased and all status filters`() {
        assertEquals(listOf(3L), ids(ItemQuery(status = StatusFilter.PURCHASED)))
        assertEquals(5, ids(ItemQuery(status = StatusFilter.ALL)).size)
    }

    @Test
    fun `search matches name and note case-insensitively`() {
        assertEquals(listOf(5L, 4L), ids(ItemQuery(search = "mo")))
        assertEquals(listOf(2L), ids(ItemQuery(search = "EDITION")))
    }

    @Test
    fun `search and category filters combine`() {
        assertEquals(emptyList<Long>(), ids(ItemQuery(search = "mouse", categoryIds = setOf(books.id))))
        assertEquals(listOf(2L), ids(ItemQuery(search = "kotlin", categoryIds = setOf(books.id))))
    }

    @Test
    fun `sort orders`() {
        assertEquals(listOf(5L, 2L, 1L, 4L), ids(ItemQuery(sort = SortOrder.PRICE_LOW_HIGH)))
        assertEquals(listOf(4L, 1L, 2L, 5L), ids(ItemQuery(sort = SortOrder.PRICE_HIGH_LOW)))
        assertEquals(listOf(1L, 2L, 4L, 5L), ids(ItemQuery(sort = SortOrder.OLDEST)))
        assertEquals(listOf(1L, 2L, 4L, 5L), ids(ItemQuery(sort = SortOrder.NAME)))
        // High first, then medium (newest first), then low.
        assertEquals(listOf(1L, 5L, 2L, 4L), ids(ItemQuery(sort = SortOrder.PRIORITY)))
    }

    @Test
    fun `target date sort puts undated items last`() {
        assertEquals(listOf(5L, 4L, 1L, 2L), ids(ItemQuery(sort = SortOrder.TARGET_DATE)))
    }
}
