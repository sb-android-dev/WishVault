package com.sbdev.example.mywishlist.data.linkresolve

import com.sbdev.example.mywishlist.domain.model.DeletedItem
import com.sbdev.example.mywishlist.domain.model.PricePoint
import com.sbdev.example.mywishlist.domain.model.WishItem
import com.sbdev.example.mywishlist.domain.repository.WishItemRepository
import com.sbdev.example.mywishlist.domain.url.LinkIdentity
import com.sbdev.example.mywishlist.domain.url.LinkResolver
import com.sbdev.example.mywishlist.domain.url.ResolveResult
import com.sbdev.example.mywishlist.electronics
import com.sbdev.example.mywishlist.item
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PendingLinkResolutionTest {

    private val shortLink = "https://amzn.in/d/0iUWQg6V"
    private val resolvedUrl = "https://www.amazon.in/dp/B0DK1HNNKH?ref=share"

    private class FakeItems(var item: WishItem?) : WishItemRepository {
        var updates = 0
        override suspend fun getItem(id: Long) = item?.takeIf { it.id == id }
        override suspend fun updateLinkIdentity(id: Long, expectedLink: String, identity: LinkIdentity): Boolean {
            val current = item ?: return false
            if (current.id != id || current.link != expectedLink) return false
            item = current.copy(normalizedUrl = identity.normalizedUrl, productHash = identity.productHash)
            updates++
            return true
        }
        override fun observeItems(listId: Long): Flow<List<WishItem>> = error("unused")
        override fun observeAllItems(): Flow<List<WishItem>> = error("unused")
        override fun observeItem(id: Long): Flow<WishItem?> = error("unused")
        override suspend fun upsert(item: WishItem): Long = error("unused")
        override suspend fun delete(id: Long): DeletedItem? = error("unused")
        override suspend fun restore(deleted: DeletedItem) = error("unused")
        override suspend fun setPurchased(id: Long, purchased: Boolean) = error("unused")
        override suspend fun moveToList(id: Long, listId: Long) = error("unused")
        override fun observePriceHistory(itemId: Long): Flow<List<PricePoint>> = error("unused")
        override suspend fun itemsNeedingLinkResolution(includeUnresolvedShortHashes: Boolean): List<Long> = error("unused")
    }

    private fun shortItem() = item(1).copy(link = shortLink, category = electronics)

    @Test
    fun `resolved link stores the target's identity`() = runTest {
        val items = FakeItems(shortItem())
        val outcome = PendingLinkResolution(items) { ResolveResult.Resolved(resolvedUrl) }.process(1, attempt = 0)
        assertEquals(PendingLinkResolution.Outcome.DONE, outcome)
        assertEquals(LinkIdentity.of("https://amazon.in/dp/B0DK1HNNKH"), LinkIdentity(items.item!!.normalizedUrl, items.item!!.productHash))
        assertEquals("https://www.amazon.in/dp/B0DK1HNNKH", items.item!!.normalizedUrl)
    }

    @Test
    fun `retryable failure retries until the last attempt, then falls back`() = runTest {
        val items = FakeItems(shortItem())
        val retrying = PendingLinkResolution(items) { ResolveResult.Retryable }
        assertEquals(PendingLinkResolution.Outcome.RETRY, retrying.process(1, attempt = 0))
        assertNull(items.item!!.normalizedUrl)

        assertEquals(PendingLinkResolution.Outcome.DONE, retrying.process(1, attempt = PendingLinkResolution.MAX_ATTEMPTS - 1))
        assertEquals(LinkIdentity.cleaned(shortLink).normalizedUrl, items.item!!.normalizedUrl)
    }

    @Test
    fun `permanent failure falls back to the cleaned short link`() = runTest {
        val items = FakeItems(shortItem())
        PendingLinkResolution(items) { ResolveResult.Permanent }.process(1, attempt = 0)
        assertEquals("https://amzn.in/d/0iUWQg6V", items.item!!.normalizedUrl)
    }

    @Test
    fun `already resolved items are skipped without network`() = runTest {
        val resolved = LinkIdentity.of("https://amazon.in/dp/B0DK1HNNKH")
        val items = FakeItems(shortItem().copy(normalizedUrl = resolved.normalizedUrl, productHash = resolved.productHash))
        var calls = 0
        PendingLinkResolution(items, LinkResolver { calls++; ResolveResult.Permanent }).process(1, attempt = 0)
        assertEquals(0, calls)
        assertEquals(0, items.updates)
    }

    @Test
    fun `items migrated with a hash of the short link itself are re-resolved`() = runTest {
        val legacy = LinkIdentity.cleaned(shortLink)
        val items = FakeItems(shortItem().copy(normalizedUrl = legacy.normalizedUrl, productHash = legacy.productHash))
        PendingLinkResolution(items) { ResolveResult.Resolved(resolvedUrl) }.process(1, attempt = 0)
        assertEquals("https://www.amazon.in/dp/B0DK1HNNKH", items.item!!.normalizedUrl)
    }

    @Test
    fun `result for an edited link is discarded`() = runTest {
        val items = FakeItems(shortItem())
        val resolver = LinkResolver {
            items.item = items.item!!.copy(link = "https://www.flipkart.com/x/p/itm1?pid=A") // user edits meanwhile
            ResolveResult.Resolved(resolvedUrl)
        }
        PendingLinkResolution(items, resolver).process(1, attempt = 0)
        assertEquals(0, items.updates)
        assertNull(items.item!!.normalizedUrl)
    }

    @Test
    fun `missing item and non-short links are handled without network`() = runTest {
        var calls = 0
        val counting = LinkResolver { calls++; ResolveResult.Permanent }
        assertEquals(PendingLinkResolution.Outcome.DONE, PendingLinkResolution(FakeItems(null), counting).process(1, 0))

        val plain = FakeItems(item(1).copy(link = "https://www.flipkart.com/x/p/itm9?pid=Z9&otracker=s"))
        PendingLinkResolution(plain, counting).process(1, 0)
        assertEquals("https://www.flipkart.com/x/p/itm9?pid=Z9", plain.item!!.normalizedUrl)
        assertEquals(0, calls)
    }
}
