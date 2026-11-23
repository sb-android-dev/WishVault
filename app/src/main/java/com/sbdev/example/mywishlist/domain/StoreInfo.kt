package com.sbdev.example.mywishlist.domain

import com.sbdev.example.mywishlist.domain.model.WishItem
import java.net.URI

/** The shop an item links to. [key] is stable for filtering; [name] is shown to the user. */
data class StoreInfo(val key: String, val name: String) {
    companion object {
        /** Known shops by registrable domain (www./m. and country subdomains are stripped). */
        private val known = linkedMapOf(
            "amazon" to "Amazon", "amzn" to "Amazon", "a.co" to "Amazon",
            "flipkart.com" to "Flipkart", "fkrt" to "Flipkart",
            "myntra.com" to "Myntra", "myntr.it" to "Myntra",
            "ajio.com" to "Ajio", "nykaa.com" to "Nykaa", "nykaafashion.com" to "Nykaa Fashion",
            "meesho.com" to "Meesho", "croma.com" to "Croma", "tatacliq.com" to "Tata CLiQ",
            "reliancedigital.in" to "Reliance Digital", "jiomart.com" to "JioMart",
            "snapdeal.com" to "Snapdeal", "firstcry.com" to "FirstCry", "pepperfry.com" to "Pepperfry",
            "ikea.com" to "IKEA", "decathlon.in" to "Decathlon", "apple.com" to "Apple",
            "bigbasket.com" to "BigBasket", "lenskart.com" to "Lenskart", "boat-lifestyle.com" to "boAt",
            "ebay" to "eBay", "walmart.com" to "Walmart", "bestbuy.com" to "Best Buy", "target.com" to "Target",
            "etsy.com" to "Etsy", "aliexpress" to "AliExpress",
        )

        /** Store of [item], preferring its resolved link; null if it has no usable link. */
        fun of(item: WishItem): StoreInfo? = from(item.normalizedUrl ?: item.link)

        fun from(url: String?): StoreInfo? {
            val raw = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val host = runCatching { URI(if (raw.contains("://")) raw else "https://$raw").host }
                .getOrNull()?.lowercase()?.removePrefix("www.")?.removePrefix("m.")
                ?.takeIf { it.contains('.') } ?: return null

            known.entries.firstOrNull { (pattern, _) -> matches(host, pattern) }?.let { (_, name) ->
                return StoreInfo(key = name.lowercase(), name = name)
            }
            return StoreInfo(key = host, name = host)
        }

        /**
         * Patterns with a dot match that domain or its subdomains ("flipkart.com" matches
         * "dl.flipkart.com"); bare names match any TLD ("amazon" matches "amazon.co.uk").
         */
        private fun matches(host: String, pattern: String): Boolean =
            if (pattern.contains('.')) host == pattern || host.endsWith(".$pattern")
            else host.startsWith("$pattern.") || host.contains(".$pattern.")
    }
}
