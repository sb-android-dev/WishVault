package com.sbdev.example.mywishlist.data.linkpreview

/** Parses prices found on product pages. Pure, so it is unit-testable. */
object PriceParser {

    private const val MAX_PRICE = 1_000_000_000.0

    /**
     * Machine-readable values (JSON-LD, meta tags, microdata): `453`, `"453.00"`, and the common
     * deviation `"1,299.00"`. Commas are treated as thousands separators.
     */
    fun parseMachine(value: String?): Double? =
        value?.trim()?.replace(",", "")?.toDoubleOrNull()?.takeIf(::isPlausible)

    /**
     * Human-readable text such as `₹1,299.00`, `$12.99`, `1.299,00 €`, `M.R.P: ₹1,499`. Uses the
     * last separator as the decimal point when both appear; a lone separator counts as decimal
     * only when followed by one or two digits.
     */
    fun parseDisplay(text: String?): Double? {
        val token = text?.let { numberToken.find(it)?.value } ?: return null
        val digits = token.replace(Regex("[\\s\\u00A0\\u202F']"), "").trimEnd('.', ',')
        if (digits.isEmpty()) return null
        val lastDot = digits.lastIndexOf('.')
        val lastComma = digits.lastIndexOf(',')
        val normalized = when {
            lastDot >= 0 && lastComma >= 0 ->
                if (lastDot > lastComma) digits.replace(",", "")
                else digits.replace(".", "").replace(',', '.')
            lastComma >= 0 -> singleSeparator(digits, ',')
            lastDot >= 0 -> singleSeparator(digits, '.')
            else -> digits
        }
        return normalized.toDoubleOrNull()?.takeIf(::isPlausible)
    }

    /** ISO code for a currency symbol, when the symbol is unambiguous. */
    fun currencyForSymbol(text: String?): String? {
        val t = text ?: return null
        return when {
            '₹' in t || t.contains("Rs.", ignoreCase = true) || t.contains("INR") -> "INR"
            '€' in t -> "EUR"
            '£' in t -> "GBP"
            '¥' in t || '￥' in t -> "JPY"
            else -> null // "$" is shared by many currencies
        }
    }

    private val numberToken = Regex("""\d[\d.,\s  ']*""")

    private fun singleSeparator(digits: String, separator: Char): String {
        val count = digits.count { it == separator }
        val decimals = digits.length - digits.lastIndexOf(separator) - 1
        return if (count == 1 && decimals in 1..2) digits.replace(separator, '.') else digits.replace(separator.toString(), "")
    }

    private fun isPlausible(price: Double) = price > 0 && price < MAX_PRICE && price.isFinite()
}
