package com.sbdev.project.wishvault.core

import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import java.util.Locale

object Money {
    /** Currencies offered in settings. */
    val supportedCurrencies = listOf("INR", "USD", "EUR", "GBP", "JPY", "AUD", "CAD", "AED", "SGD", "CNY")

    fun format(amount: Double, currencyCode: String, locale: Locale = Locale.getDefault()): String {
        val format = NumberFormat.getCurrencyInstance(if (currencyCode == "INR") Locale.forLanguageTag("en-IN") else locale)
        runCatching { format.currency = Currency.getInstance(currencyCode) }
        format.maximumFractionDigits = if (amount % 1.0 == 0.0) 0 else 2
        return format.format(amount)
    }

    /** Amounts in several currencies, e.g. "₹12,500 + $40" (never converted or added together). */
    fun formatAll(amounts: List<Pair<String, Double>>): String =
        amounts.joinToString(" + ") { (code, amount) -> format(amount, code) }

    fun symbol(currencyCode: String): String =
        runCatching { Currency.getInstance(currencyCode).getSymbol(Locale.getDefault()) }.getOrDefault(currencyCode)

    /** Lenient parse of user input like "1,299.50". Returns null if not a valid non-negative number. */
    fun parse(input: String): Double? =
        input.replace(",", "").trim().toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() }

    /** Text for an editable field: no trailing ".0". */
    fun toInput(amount: Double?): String = when {
        amount == null -> ""
        amount % 1.0 == 0.0 -> amount.toLong().toString()
        else -> amount.toString()
    }
}

object Dates {
    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun toLocalDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    fun startOfDay(date: LocalDate): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()

    /** Material date pickers return UTC midnight; convert to local midnight of the same calendar day. */
    fun fromPickerUtc(utcMillis: Long): Long =
        startOfDay(Instant.ofEpochMilli(utcMillis).atZone(ZoneId.of("UTC")).toLocalDate())

    fun toPickerUtc(localMillis: Long): Long =
        toLocalDate(localMillis).atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()

    fun formatDate(millis: Long): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(toLocalDate(millis))

    /** e.g. "21 Nov 2026, 5:23 pm" (locale-dependent). */
    fun formatDateTime(millis: Long): String =
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .format(Instant.ofEpochMilli(millis).atZone(zone))

    fun daysUntil(millis: Long, today: LocalDate = LocalDate.now(zone)): Long =
        java.time.temporal.ChronoUnit.DAYS.between(today, toLocalDate(millis))
}

object Links {
    private val urlRegex = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)

    /** Pulls the first URL out of shared text such as "Check this out! https://…". */
    fun extractUrl(text: String?): String? =
        text?.let { urlRegex.find(it)?.value?.trimEnd('.', ',', ')', ']', '!', '?') }

    /** Shared text minus the URL, often the product title. */
    fun extractTitle(text: String?, subject: String?): String? {
        subject?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val withoutUrl = text?.let { urlRegex.replace(it, "") }?.trim()?.trim('-', ':', '|')?.trim()
        return withoutUrl?.takeIf { it.isNotEmpty() && it.length <= 200 }
    }

    private val titleSeparators = listOf(" | ", " - ", " – ", " — ", " : ")

    /**
     * Drops trailing site names from page titles, e.g. "Sony WH-1000XM5 | Flipkart.com" or
     * "Nintendo Switch 2 - Wikipedia". Conservative: only strips a trailing segment that matches
     * the page's site name or looks like a domain, so real titles stay intact.
     */
    fun cleanTitle(title: String, siteName: String = ""): String {
        var result = title.trim()
        while (true) {
            val match = titleSeparators
                .map { it to result.lastIndexOf(it) }
                .filter { it.second > 0 }
                .maxByOrNull { it.second } ?: return result
            val (separator, index) = match
            val tail = result.substring(index + separator.length).trim()
            val isSite = (siteName.isNotBlank() && tail.equals(siteName.trim(), ignoreCase = true)) ||
                Regex("""^[\w-]+(\.[\w-]+)+$""").matches(tail)
            if (!isSite) return result
            result = result.substring(0, index).trim()
        }
    }

    fun normalize(input: String): String {
        val trimmed = input.trim()
        return if (trimmed.isEmpty() || trimmed.contains("://")) trimmed else "https://$trimmed"
    }

    fun host(url: String): String = runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull() ?: url
}
