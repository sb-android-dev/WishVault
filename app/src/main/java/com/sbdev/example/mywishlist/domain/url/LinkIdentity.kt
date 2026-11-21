package com.sbdev.example.mywishlist.domain.url

/**
 * The product identity stored on an item: cleaned link + dedupe hash.
 * Both are null for items without a link (or with a link that isn't a usable web URL).
 */
data class LinkIdentity(val normalizedUrl: String?, val productHash: String?) {
    companion object {
        val None = LinkIdentity(null, null)

        fun of(link: String): LinkIdentity {
            if (link.isBlank()) return None
            val normalized = ProductUrlNormalizer.normalize(link) ?: return None
            return LinkIdentity(normalized.url, normalized.productHash)
        }
    }
}
