package com.sbdev.project.wishvault.domain.url

import org.junit.Assert.assertEquals
import org.junit.Test

class LinkIdentityTest {

    @Test
    fun `link identity is pending for short links until resolved`() {
        assertEquals(LinkIdentity.None, LinkIdentity.of("https://amzn.in/d/0iUWQg6V"))
        assertEquals(true, LinkIdentity.of("https://amzn.in/d/0iUWQg6V").isPending)
        assertEquals("https://amzn.in/d/0iUWQg6V", LinkIdentity.cleaned("https://amzn.in/d/0iUWQg6V?utm_source=x").normalizedUrl)
        assertEquals("https://www.amazon.in/dp/B0DK1HNNKH", LinkIdentity.of("https://amazon.in/dp/B0DK1HNNKH").normalizedUrl)
        assertEquals(LinkIdentity.None, LinkIdentity.of(""))
    }
}
