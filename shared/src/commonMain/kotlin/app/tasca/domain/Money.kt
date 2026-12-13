package app.tasca.domain

import kotlin.math.abs

object Money {
    /** ISO 4217 code of the app currency, e.g. "EUR". */
    var currency: String = "EUR"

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
     * A written amount in cents: "12", "12,5", "12.50", ",50", "1.200", "1.234,56" or "1,234.56". A . or , with one
     * or two digits after it, at the end, is the decimal point; any other one groups thousands. Null unless it is a
     * positive amount under a billion.
     */
    fun parse(text: String): Long? = cents(text)?.takeIf { it > 0 }

    /**
     * [parse] for an amount that may be zero or below it, such as an account's balance: a leading "-" or "−" makes it
     * negative. Null for anything else, and for a billion or more either way.
     */
    fun parseSigned(text: String): Long? {
        val trimmed = text.trim()
        val negative = trimmed.startsWith('-') || trimmed.startsWith('−')
        val body = if (negative) trimmed.drop(1).trimStart() else trimmed
        if (body.none { it.isDigit() }) return null
        val cents = cents(body) ?: return null
        return if (negative) -cents else cents
    }

    /** [text] as a whole number of cents, zero included, grouped as [parse] says; null past nine digits of units. */
    private fun cents(text: String): Long? {
        val m = AMOUNT.matchEntire(text.trimEnd('.', ',')) ?: return null
        val units = m.groupValues[1].filter { it.isDigit() }.trimStart('0').ifEmpty { "0" }
        if (units.length > 9) return null
        return units.toLong() * 100 + m.groupValues[2].padEnd(2, '0').toLong()
    }

    /** Whether [text] writes cents, as "12,00" or "3.5" do. */
    fun writesCents(text: String): Boolean = AMOUNT.matchEntire(text.trimEnd('.', ','))?.groupValues?.get(2)?.isNotEmpty() == true

    /** Whole units, plain or grouped by thousands, then the cents. */
    private val AMOUNT = Regex("""(\d+|\d{1,3}(?:[.,]\d{3})+|)(?:[.,](\d{1,2}))?""")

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
