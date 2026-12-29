package com.iamginsley.barte.core.model

import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/**
 * Amounts are integer minor units (cents) everywhere; only the UI converts to text.
 * All supported currencies have two decimal places, so 1 unit = 100 cents.
 */
object Money {
    /** Currencies a group can use. Kept short on purpose; all have two decimals. */
    val currencies = listOf("EUR", "CHF", "USD", "GBP", "DKK", "SEK", "NOK", "PLN", "CZK")

    private const val MAX_CENTS = 100_000_000_00L

    /** "12,50 €" on a German phone, "€12.50" on an American one. */
    fun format(cents: Long, currency: String, showsSign: Boolean = false): String {
        val format = NumberFormat.getCurrencyInstance(Locale.getDefault())
        format.currency = Currency.getInstance(currency)
        format.minimumFractionDigits = 2
        format.maximumFractionDigits = 2
        val text = format.format(BigDecimal.valueOf(cents, 2))
        return if (showsSign && cents > 0) "+$text" else text
    }

    /** Currency symbol for input fields, e.g. "€" or "CHF". */
    fun symbol(currency: String): String = Currency.getInstance(currency).getSymbol(Locale.getDefault())

    /** "Euro (€)". */
    fun nameAndSymbol(currency: String): String =
        "${Currency.getInstance(currency).getDisplayName(Locale.getDefault())} (${symbol(currency)})"

    /** Plain editable text for a text field, e.g. "25,00". */
    fun editString(cents: Long): String {
        val format = NumberFormat.getNumberInstance(Locale.getDefault())
        format.minimumFractionDigits = 2
        format.maximumFractionDigits = 2
        format.isGroupingUsed = false
        return format.format(BigDecimal.valueOf(cents, 2))
    }

    /** Parses user input like "12", "12,5", "12,50", "1.234,56", "12.50" or "12,50 €" into cents. */
    fun parse(text: String): Long? {
        var cleaned = text.filter { it.isDigit() || it == ',' || it == '.' || it == '-' }
        if (cleaned.isEmpty() || '-' in cleaned) return null
        val comma = cleaned.lastIndexOf(',')
        val dot = cleaned.lastIndexOf('.')
        // The right-most separator is the decimal separator and the other is grouping, except for a
        // lone dot with three digits behind it: "1.000" is a thousand.
        val decimal = when {
            comma >= 0 && dot >= 0 -> if (comma > dot) ',' else '.'
            comma >= 0 -> ','
            dot >= 0 && cleaned.length - dot - 1 <= 2 -> '.'
            else -> null
        }
        cleaned = when (decimal) {
            ',' -> cleaned.replace(".", "").replace(',', '.')
            '.' -> cleaned.replace(",", "")
            else -> cleaned.replace(".", "").replace(",", "")
        }
        val parts = cleaned.split('.')
        if (parts.size > 2) return null
        val whole = parts[0].ifEmpty { "0" }.toLongOrNull() ?: return null
        val fraction = parts.getOrElse(1) { "" }
        if (fraction.length > 2 || whole > MAX_CENTS / 100) return null
        return whole * 100 + fraction.padEnd(2, '0').toLong()
    }
}
