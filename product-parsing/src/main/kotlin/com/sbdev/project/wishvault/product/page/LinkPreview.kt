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
)
