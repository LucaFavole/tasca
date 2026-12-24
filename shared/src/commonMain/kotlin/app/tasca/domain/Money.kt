package app.tasca.domain

import kotlin.math.abs

object Money {
    /** ISO 4217 code of the app currency, e.g. "EUR". */
    var currency: String = "EUR"

    /** The largest amount Tasca reads, 999.999.999,99: [parse] takes at most nine digits before the cents. */
    const val MAX_CENTS = 999_999_999_99L

    fun format(cents: Long, compact: Boolean = false): String {
        val whole = cents % 100 == 0L
        val decimals = !(compact && whole) && !(compact && abs(cents) >= 100_000)
        return formatAmount(cents, currency, if (decimals) 2 else 0)
    }

    /** "+7,00 €" or "−7,00 €" with a true minus sign, as the transaction rows show amounts. */
    fun signed(cents: Long): String = when {
        cents > 0 -> "+" + format(cents)
        cents < 0 -> "−" + format(-cents)
        else -> format(0)
    }

    /** The currency as amounts show it, "€" for EUR. */
    fun symbol(): String = format(0, compact = true).filterNot { it.isDigit() }.trim()

    fun fromDouble(value: Double): Long {
        val (negative, digits) = roundHalfUp(value, 2)
        return if (negative) -digits.toLong() else digits.toLong()
    }

    fun toDouble(cents: Long): Double = cents / 100.0

    /**
     * A written amount in cents: "12", "12,5", "12.50", ",50", "1.200", "1.234,56" or "1,234.56", as typed or pasted,
     * with spaces, the currency's symbol or a leading "+" around it. A . or , with one or two digits after it, at the
     * end, is the decimal point; the other one groups thousands, the same one throughout. A comma groups thousands
     * only beside a point for the cents, as in "1,234.56": alone, "12,345" is more likely a mistyped 12,34 than
     * twelve thousand. Null unless it is a positive amount under a billion.
     */
    fun parse(text: String): Long? = cents(clean(text).removePrefix("+"))?.takeIf { it > 0 }

    /**
     * [parse] for an amount that may be zero or below it, such as an account's balance: a leading "-" or "−" makes it
     * negative. Null for anything else, and for a billion or more either way.
     */
    fun parseSigned(text: String): Long? {
        val cleaned = clean(text)
        val negative = cleaned.startsWith('-') || cleaned.startsWith('−')
        val body = if (negative) cleaned.drop(1) else cleaned.removePrefix("+")
        val cents = cents(body) ?: return null
        return if (negative) -cents else cents
    }

    /**
     * Whether [text] could still become an amount as more is typed, a [signed] one if it may be below zero: digits
     * and separators after a sign, so that a field says it can't read an entry only once something else is in it.
     */
    fun mayBecome(text: String, signed: Boolean): Boolean {
        val cleaned = clean(text)
        val body = if (signed && (cleaned.startsWith('-') || cleaned.startsWith('−'))) cleaned.drop(1) else cleaned.removePrefix("+")
        return body.all { it.isDigit() || it == '.' || it == ',' }
    }

    /** [text] without spaces of any width and without the currency's symbol, as a pasted amount may have them. */
    private fun clean(text: String): String = text.filterNot { it.isWhitespace() || it == '\u00A0' || it == '\u202F' }.replace(symbol(), "")

    /** [text] as a whole number of cents, zero included, written as [parse] says; null past nine digits of units. */
    private fun cents(text: String): Long? {
        val m = AMOUNT.matchEntire(text.trimEnd('.', ',')) ?: return null
        val (grouped, point, decimals) = m.destructured
        if (grouped.none { it.isDigit() } && decimals.isEmpty()) return null
        val separators = grouped.filter { it == '.' || it == ',' }.toSet()
        val group = separators.singleOrNull()
        when {
            separators.size > 1 -> return null
            group != null && point == group.toString() -> return null
            group == ',' && point != "." -> return null
            // "0.345" has three decimals, not 345 units: no number of thousands starts with 0.
            group != null && grouped.startsWith('0') -> return null
        }
        val units = grouped.filter { it.isDigit() }.trimStart('0').ifEmpty { "0" }
        if (units.length > 9) return null
        return units.toLong() * 100 + decimals.padEnd(2, '0').toLong()
    }

    /** Whether [text] writes cents, as "12,00" or "3.5" do. */
    fun writesCents(text: String): Boolean = AMOUNT.matchEntire(text.trimEnd('.', ','))?.groupValues?.get(3)?.isNotEmpty() == true

    /** Whole units, plain or grouped by thousands, then the point and the cents. */
    private val AMOUNT = Regex("""(\d+|\d{1,3}(?:[.,]\d{3})+|)(?:([.,])(\d{1,2}))?""")

    fun plain(cents: Long): String {
        val digits = cents.toString().removePrefix("-").padStart(3, '0')
        val fraction = digits.takeLast(2).trimEnd('0')
        return (if (cents < 0) "-" else "") + digits.dropLast(2) + (if (fraction.isEmpty()) "" else ".$fraction")
    }
}

/** [cents] of [currency] in the Italian format with [fractionDigits] decimals, rounding half even: "1.234,56 €". */
internal expect fun formatAmount(cents: Long, currency: String, fractionDigits: Int): String

/** [code] as an ISO 4217 currency code in capitals, or null when there is no such currency. */
internal expect fun isoCurrency(code: String): String?
