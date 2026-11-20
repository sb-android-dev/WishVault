package com.sbdev.example.mywishlist.data.local

import com.sbdev.example.mywishlist.core.ColorUtils

object DefaultData {

    const val DEFAULT_LIST_NAME = "My Wishlist"
    const val DEFAULT_LIST_EMOJI = "🎁"

    data class SeedCategory(val name: String, val icon: String, val color: Int, val background: Int)

    private fun seed(name: String, icon: String, hex: String) =
        ColorUtils.parse(hex).let { SeedCategory(name, icon, it, ColorUtils.surfaceFor(it)) }

    /**
     * The nine categories shipped since v1, in their original id order (ids 1..9). Old installs
     * stored the icon key as the name, e.g. "grocery"; migration 5→6 uses that to set the icon.
     */
    val legacyCategories: List<SeedCategory> = listOf(
        SeedCategory("Grocery", "grocery", ColorUtils.parse("#f288ab"), ColorUtils.parse("#e9dde1")),
        SeedCategory("Mobile", "mobile", ColorUtils.parse("#ad88f2"), ColorUtils.parse("#e1dde9")),
        SeedCategory("Fashion", "fashion", ColorUtils.parse("#88c2f2"), ColorUtils.parse("#dde4e9")),
        SeedCategory("Beauty", "beauty", ColorUtils.parse("#88e5f2"), ColorUtils.parse("#dde7e9")),
        SeedCategory("Electronics", "electronics", ColorUtils.parse("#88f28b"), ColorUtils.parse("#dde9dd")),
        SeedCategory("Appliances", "appliances", ColorUtils.parse("#e7f288"), ColorUtils.parse("#e8e9dd")),
        SeedCategory("Home", "home", ColorUtils.parse("#f2d788"), ColorUtils.parse("#e9e6dd")),
        SeedCategory("Sports", "sports", ColorUtils.parse("#f2a088"), ColorUtils.parse("#e9e0dd")),
        SeedCategory("Toys", "toys", ColorUtils.parse("#f28888"), ColorUtils.parse("#e9dddd")),
    )

    val categories: List<SeedCategory> = legacyCategories + listOf(
        seed("Books", "books", "#b39ddb"),
        seed("Travel", "travel", "#80cbc4"),
        seed("Other", "other", "#b0bec5"),
    )
}
