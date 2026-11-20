package com.sbdev.example.mywishlist.core

object ColorUtils {

    /** Parses `#RRGGBB` / `#AARRGGBB` without depending on android.graphics (keeps it unit-testable). */
    fun parse(hex: String): Int {
        val clean = hex.removePrefix("#")
        val value = clean.toLong(16)
        return when (clean.length) {
            6 -> (0xFF000000 or value).toInt()
            8 -> value.toInt()
            else -> throw IllegalArgumentException("Unknown color: $hex")
        }
    }

    /** Light tinted surface for a category color (the legacy `item_background` column). */
    fun surfaceFor(color: Int, amount: Float = 0.8f): Int {
        fun mix(channel: Int) = (channel + (255 - channel) * amount).toInt().coerceIn(0, 255)
        val r = mix((color shr 16) and 0xFF)
        val g = mix((color shr 8) and 0xFF)
        val b = mix(color and 0xFF)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** Palette offered when creating a category. */
    val categoryPalette: List<Int> = listOf(
        "#f288ab", "#ad88f2", "#88c2f2", "#88e5f2", "#88f28b", "#e7f288",
        "#f2d788", "#f2a088", "#f28888", "#b39ddb", "#80cbc4", "#b0bec5",
    ).map(::parse)
}
