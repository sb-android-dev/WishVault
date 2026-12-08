package com.sbdev.project.wishvault.domain.model

/**
 * Money in one or more currencies, never added across them (there are no exchange rates).
 * Keys are ISO 4217 codes; null means "the app's currency setting", as on [WishItem.currency].
 */
data class Totals(val amounts: Map<String?, Double> = emptyMap()) {

    operator fun plus(other: Totals): Totals =
        Totals((amounts.keys + other.amounts.keys).associateWith { (amounts[it] ?: 0.0) + (other.amounts[it] ?: 0.0) })

    /**
     * The amounts with null resolved to [appCurrency], the app currency first and the others by
     * code. Never empty: no money at all is a zero in the app currency.
     */
    fun inCurrencies(appCurrency: String): List<Pair<String, Double>> {
        val merged = amounts.entries.groupBy({ it.key ?: appCurrency }, { it.value }).mapValues { it.value.sum() }
        val shown = merged.filter { it.value != 0.0 }.ifEmpty { return listOf(appCurrency to 0.0) }
        return shown.entries.sortedWith(compareBy({ it.key != appCurrency }, { it.key })).map { it.key to it.value }
    }

    /** The amount in [appCurrency] (items without their own currency included). */
    fun amountIn(appCurrency: String): Double =
        amounts.entries.filter { (it.key ?: appCurrency) == appCurrency }.sumOf { it.value }

    companion object {
        val Zero = Totals()

        fun of(items: Iterable<WishItem>): Totals = Totals(items.groupingBy { it.currency }.fold(0.0) { sum, item -> sum + item.price })
    }
}
