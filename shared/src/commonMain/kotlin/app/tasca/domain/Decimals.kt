package app.tasca.domain

/**
 * [value] with exactly [decimals] digits after [point], rounded half up: what Java's "%.Nf" prints.
 * NaN and infinities print as their names.
 */
internal fun fixed(value: Double, decimals: Int, point: Char): String {
    if (!value.isFinite()) return value.toString()
    val (negative, digits) = roundHalfUp(value, decimals)
    val padded = digits.padStart(decimals + 1, '0')
    val fraction = if (decimals > 0) point + padded.takeLast(decimals) else ""
    return (if (negative) "-" else "") + padded.dropLast(decimals) + fraction
}

/**
 * The sign of [value], and the digits of its magnitude times 10^[decimals] rounded half up.
 * Like Java's BigDecimal.valueOf and String.format, it rounds the shortest decimal form of the double
 * rather than its exact binary value, so 0.15 rounds to 0.2.
 */
internal fun roundHalfUp(value: Double, decimals: Int): Pair<Boolean, String> {
    if (!value.isFinite()) throw NumberFormatException("Not a finite number: $value")
    val text = value.toString().lowercase()
    val negative = text.startsWith('-')
    val mantissa = text.removePrefix("-").substringBefore('e')
    val exponent = text.substringAfter('e', "0").toInt()
    val whole = mantissa.substringBefore('.')
    val digits = whole + mantissa.substringAfter('.', "")
    val keep = whole.length + exponent + decimals
    val kept = when {
        keep <= 0 -> "0"
        keep >= digits.length -> digits.padEnd(keep, '0')
        else -> digits.substring(0, keep)
    }
    val up = keep in digits.indices && digits[keep] >= '5'
    val rounded = if (up) increment(kept) else kept
    return negative to rounded.trimStart('0').ifEmpty { "0" }
}

/**
 * A typed number that may have any number of decimals, such as shares, a price or a percent, read as [Money.parse]
 * reads amounts: "12,345678", "265.52", "1.234,5", "1,234.5" or "2.150", with spaces of any width around or inside.
 * Beside the other separator, the last one is the decimal point and the other groups thousands, the same one
 * throughout. A lone comma is the decimal point, as Tasca writes these fields. A lone point groups thousands when it
 * could, with three digits after it and one to three before it that don't start with 0, so "2.150" is 2150 as "1.200"
 * is 1.200 €; otherwise it is the decimal point, as in "0.345" or "1.2345". Null for anything else, a sign included.
 */
fun parseDecimal(text: String): Double? {
    // Digits 0 to 9 only: other scripts' digits pass isDigit but not toDouble.
    fun Char.digit() = this in '0'..'9'
    val s = text.filterNot { it.isWhitespace() || it == '\u00A0' || it == '\u202F' }
    if (s.isEmpty() || s.any { !it.digit() && it != '.' && it != ',' }) return null
    val point = if (POINT_GROUPED.matches(s)) -1 else s.lastIndexOfAny(charArrayOf('.', ','))
    val whole = if (point < 0) s else s.substring(0, point)
    val fraction = if (point < 0) "" else s.substring(point + 1)
    val units = when {
        whole.all { it.digit() } -> whole
        GROUPED.matches(whole) && (point < 0 || !whole.contains(s[point])) -> whole.filter { it.digit() }
        else -> return null
    }
    if (units.isEmpty() && fraction.isEmpty()) return null
    return "${units.ifEmpty { "0" }}.${fraction.ifEmpty { "0" }}".toDouble().takeIf { it.isFinite() }
}

/** Whole units grouped by thousands with the same separator throughout, not starting with 0: "1.234" or "1,234,567". */
private val GROUPED = Regex("""[1-9]\d{0,2}([.,])\d{3}(?:\1\d{3})*""")

/** [GROUPED] with points alone, as "2.150" and "1.234.567" are written. */
private val POINT_GROUPED = Regex("""[1-9]\d{0,2}(?:\.\d{3})+""")

private fun increment(digits: String): String {
    val chars = digits.toCharArray()
    for (i in chars.indices.reversed()) {
        if (chars[i] != '9') {
            chars[i] = chars[i] + 1
            return chars.concatToString()
        }
        chars[i] = '0'
    }
    return "1" + chars.concatToString()
}

/**
 * [text] with [separator] every [size] digits of its first run of digits, the integer part, from 1.000 up, as Android
 * writes numbers. The iOS formatters need it: Apple follows CLDR's minimum grouping digits, 2 for Italian since iOS 18.4,
 * and writes "1234,56 €".
 */
internal fun groupThousands(text: String, separator: String, size: Int): String {
    val start = text.indexOfFirst { it.isDigit() }
    if (start < 0 || size <= 0) return text
    var end = start
    while (end < text.length && text[end].isDigit()) end++
    val digits = text.substring(start, end)
    val head = digits.length % size
    val groups = listOfNotNull(digits.take(head).ifEmpty { null }) + digits.drop(head).chunked(size)
    return text.substring(0, start) + groups.joinToString(separator) + text.substring(end)
}
