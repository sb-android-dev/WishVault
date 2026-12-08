package com.sbdev.project.wishvault.product.page

/** What a product page says about the product. */
data class LinkPreview(
    val title: String,
    val imageUrl: String,
    val siteName: String,
    val description: String,
    /** Price shown on the page, if found. */
    val price: Double? = null,
    /** ISO 4217 code of [price], if known. */
    val currency: String? = null,
    /** Whether the product can be bought now, if the page says. */
    val availability: Availability? = null,
)

/** What a product page says about buying the product now. */
enum class Availability {
    IN_STOCK,

    /** Sold out, unavailable, discontinued or not yet on sale: any price shown is stale. */
    OUT_OF_STOCK,
}
