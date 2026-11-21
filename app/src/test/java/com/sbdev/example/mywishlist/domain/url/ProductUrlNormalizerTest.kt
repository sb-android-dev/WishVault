package com.sbdev.example.mywishlist.domain.url

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProductUrlNormalizerTest {

    private fun n(url: String) = ProductUrlNormalizer.normalize(url)!!

    @Test
    fun `amazon links reduce to dp ASIN on the same store`() {
        val links = listOf(
            "https://www.amazon.in/Apple-iPhone-15-128-GB/dp/B0CHX1W1XY/ref=sr_1_1?crid=2X&keywords=iphone&qid=1700&sr=8-1&th=1",
            "https://amazon.in/dp/b0chx1w1xy?tag=affiliate-21&linkCode=ll1",
            "https://m.amazon.in/gp/product/B0CHX1W1XY",
            "amazon.in/gp/aw/d/B0CHX1W1XY/?psc=1",
            "https://www.amazon.in/dp/B0CHX1W1XY#customerReviews",
        )
        links.forEach { link ->
            val result = n(link)
            assertEquals(link, Store.AMAZON, result.store)
            assertEquals(link, "https://www.amazon.in/dp/B0CHX1W1XY", result.url)
            assertEquals(link, "amazon:amazon.in:B0CHX1W1XY", result.productKey)
        }
        assertEquals(1, links.map { n(it).productHash }.toSet().size)
    }

    @Test
    fun `same ASIN on different amazon stores is a different product`() {
        assertNotEquals(n("https://www.amazon.in/dp/B0CHX1W1XY").productHash, n("https://www.amazon.com/dp/B0CHX1W1XY").productHash)
        assertEquals("https://www.amazon.co.uk/dp/B0CHX1W1XY", n("https://www.amazon.co.uk/dp/B0CHX1W1XY").url)
        assertEquals("amazon:amazon.com:B0CHX1W1XY", n("https://smile.amazon.com/dp/B0CHX1W1XY").productKey)
    }

    @Test
    fun `amazon page without an ASIN falls back to generic cleaning`() {
        val result = n("https://www.amazon.in/s?k=headphones&utm_source=x")
        assertEquals(Store.OTHER, result.store)
        assertEquals("https://amazon.in/s?k=headphones", result.url)
    }

    @Test
    fun `flipkart links keep slug and pid but share a key across slugs`() {
        val a = n("https://www.flipkart.com/apple-iphone-15-black-128-gb/p/itm6ac6485515ae4?pid=MOBGTAGPTB3VS24W&lid=LSTMOB123&marketplace=FLIPKART&otracker=search&fm=organic")
        assertEquals(Store.FLIPKART, a.store)
        assertEquals("https://www.flipkart.com/apple-iphone-15-black-128-gb/p/itm6ac6485515ae4?pid=MOBGTAGPTB3VS24W", a.url)
        assertEquals("flipkart:itm6ac6485515ae4:MOBGTAGPTB3VS24W", a.productKey)

        val otherSlug = n("https://dl.flipkart.com/dl/iphone-15/p/itm6ac6485515ae4?pid=MOBGTAGPTB3VS24W&_appId=WA")
        assertEquals("https://www.flipkart.com/iphone-15/p/itm6ac6485515ae4?pid=MOBGTAGPTB3VS24W", otherSlug.url)
        assertEquals(a.productHash, otherSlug.productHash)

        val otherVariant = n("https://www.flipkart.com/apple-iphone-15-blue-128-gb/p/itm6ac6485515ae4?pid=MOBGTAGPMTVQFHVC")
        assertNotEquals(a.productHash, otherVariant.productHash)
    }

    @Test
    fun `generic links lose tracking, fragment, www and default port, with params sorted`() {
        val result = n("http://www.Example.com:443/shop/item/42/?utm_source=ig&color=red&fbclid=abc&size=M&gclid=1#reviews")
        assertEquals(Store.OTHER, result.store)
        assertEquals("https://example.com/shop/item/42?color=red&size=M", result.url)
        assertEquals("example.com/shop/item/42?color=red&size=M", result.productKey)
        assertEquals(result.productHash, n("https://example.com/shop/item/42?size=M&color=red&utm_campaign=x").productHash)
    }

    @Test
    fun `generic links keep meaningful params and non-default ports`() {
        assertEquals("https://shop.example.com:8080/p?id=7&variant=2", n("https://shop.example.com:8080/p?variant=2&id=7").url)
        assertEquals("https://myntra.com/24020338/buy", n("https://www.myntra.com/24020338/buy?utm_medium=share").url)
    }

    @Test
    fun `real redirect targets of shared short links`() {
        // amzn.in/d/0iUWQg6V redirects here
        val amazon = n(
            "https://www.amazon.in/dp/B0DK1HNNKH?ref=cm_sw_r_ud_dp_EM82QBJBMPHPSJRVJD2Q&ref_=cm_sw_r_ud_dp_EM82QBJBMPHPSJRVJD2Q" +
                "&social_share=cm_sw_r_ud_dp_EM82QBJBMPHPSJRVJD2Q&language=en-IN"
        )
        assertEquals("https://www.amazon.in/dp/B0DK1HNNKH", amazon.url)
        assertEquals("amazon:amazon.in:B0DK1HNNKH", amazon.productKey)

        // dl.flipkart.com/s/IlOuTYNNNN redirects through these two hops
        val hop2 = n(
            "https://dl.flipkart.com/dl/hrx-hrithik-roshan-solid-men-blue-track-pants/p/itmcb3376dd91ea7" +
                "?pid=TKPH4ZMPYVEPJ87G&lid=LSTTKPH4ZMPYVEPJ87GIBDUXR&_refId=&_appId=CL"
        )
        val hop3 = n(
            "https://www.flipkart.com/hrx-hrithik-roshan-solid-men-blue-track-pants/p/itmcb3376dd91ea7" +
                "?pid=TKPH4ZMPYVEPJ87G&lid=LSTTKPH4ZMPYVEPJ87GIBDUXR&_refId=&_appId=CL"
        )
        assertEquals("https://www.flipkart.com/hrx-hrithik-roshan-solid-men-blue-track-pants/p/itmcb3376dd91ea7?pid=TKPH4ZMPYVEPJ87G", hop2.url)
        assertEquals("flipkart:itmcb3376dd91ea7:TKPH4ZMPYVEPJ87G", hop2.productKey)
        assertEquals(hop2.productHash, hop3.productHash)
    }

    @Test
    fun `short links are only cleaned, not identified`() {
        // Resolving them needs a network redirect; until then they hash as plain links.
        assertEquals(Store.OTHER, n("https://amzn.in/d/0iUWQg6V").store)
        assertEquals(Store.OTHER, n("https://dl.flipkart.com/s/IlOuTYNNNN").store)
    }

    @Test
    fun `detects short links`() {
        listOf(
            "https://amzn.in/d/0iUWQg6V", "https://amzn.to/3abc", "http://a.co/d/xyz", "amzn.eu/d/1",
            "https://dl.flipkart.com/s/IlOuTYNNNN", "https://fkrt.it/abc", "https://myntr.it/xyz",
            "https://bit.ly/3xyz", "https://www.tinyurl.com/abc",
        ).forEach { assertEquals(it, true, ProductUrlNormalizer.isShortLink(it)) }
        listOf(
            "https://www.amazon.in/dp/B0DK1HNNKH", "https://dl.flipkart.com/dl/x/p/itm1?pid=A",
            "https://www.flipkart.com/x/p/itm1", "https://example.com/s/abc", "", "not a url",
        ).forEach { assertEquals(it, false, ProductUrlNormalizer.isShortLink(it)) }
    }

    @Test
    fun `link identity is pending for short links until resolved`() {
        assertEquals(LinkIdentity.None, LinkIdentity.of("https://amzn.in/d/0iUWQg6V"))
        assertEquals(true, LinkIdentity.of("https://amzn.in/d/0iUWQg6V").isPending)
        assertEquals("https://amzn.in/d/0iUWQg6V", LinkIdentity.cleaned("https://amzn.in/d/0iUWQg6V?utm_source=x").normalizedUrl)
        assertEquals("https://www.amazon.in/dp/B0DK1HNNKH", LinkIdentity.of("https://amazon.in/dp/B0DK1HNNKH").normalizedUrl)
        assertEquals(LinkIdentity.None, LinkIdentity.of(""))
    }

    @Test
    fun `invalid input returns null`() {
        assertNull(ProductUrlNormalizer.normalize(""))
        assertNull(ProductUrlNormalizer.normalize("   "))
        assertNull(ProductUrlNormalizer.normalize("ftp://example.com/file"))
        assertNull(ProductUrlNormalizer.normalize("mailto:someone@example.com"))
        assertNull(ProductUrlNormalizer.productHash("not a url with spaces"))
    }

    @Test
    fun `sha256 is lowercase hex of the key`() {
        // echo -n "abc" | sha256sum
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ProductUrlNormalizer.sha256("abc"))
        assertEquals(64, n("https://example.com/a").productHash.length)
    }
}
