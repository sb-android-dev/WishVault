package com.sbdev.project.wishvault.domain.url

import com.sbdev.project.wishvault.product.url.ProductUrlNormalizer

/**
 * The product identity stored on an item: cleaned link + dedupe hash.
 * Both null means "no identity": no link, an unusable link, or a short link still waiting to be
 * resolved (see [LinkResolver]).
 */
data class LinkIdentity(val normalizedUrl: String?, val productHash: String?) {
    val isPending: Boolean get() = normalizedUrl == null

    companion object {
        val None = LinkIdentity(null, null)

        /** Identity of [link], or [None] when it's blank/unusable or a short link that needs resolving. */
        fun of(link: String): LinkIdentity =
            if (ProductUrlNormalizer.isShortLink(link)) None else cleaned(link)

        /** Best-effort identity of [link] as-is, without resolving (fallback when resolution fails). */
        fun cleaned(link: String): LinkIdentity {
            if (link.isBlank()) return None
            val normalized = ProductUrlNormalizer.normalize(link) ?: return None
            return LinkIdentity(normalized.url, normalized.productHash)
        }
    }
}
