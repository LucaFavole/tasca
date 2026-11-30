package app.tasca.domain

/** ISO 6166 security numbers, such as IE00BK5BQT80. */
object Isin {
    private val FORMAT = Regex("^[A-Z]{2}[A-Z0-9]{9}[0-9]$")

    /** [text] as an ISIN in capitals, or null when it isn't one: wrong format or wrong check digit. */
    fun parse(text: String): String? = text.trim().uppercase().takeIf { FORMAT.matches(it) && checkDigitHolds(it) }

    fun isValid(text: String): Boolean = parse(text) == text

    /** Letters become 10 to 35, and the digits that come out pass the Luhn check. */
    private fun checkDigitHolds(isin: String): Boolean {
        val digits = isin.flatMap { c -> if (c.isDigit()) listOf(c.digitToInt()) else (c - 'A' + 10).toString().map { it.digitToInt() } }
        val sum = digits.reversed().mapIndexed { i, d -> if (i % 2 == 1) (d * 2).let { it / 10 + it % 10 } else d }.sum()
        return sum % 10 == 0
    }
}
