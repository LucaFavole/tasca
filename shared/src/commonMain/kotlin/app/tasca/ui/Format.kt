package app.tasca.ui

import app.tasca.domain.fixed
import kotlinx.datetime.LocalDateTime

/** [time] written with a date pattern such as "EEE d MMM", in the phone's language. */
internal expect fun formatDate(time: LocalDateTime, pattern: String): String

/** A number of shares with grouping and up to four decimals, in the phone's language: "1.234,5679". */
internal expect fun formatQuantity(value: Double): String

/** Two decimals, rounded half up, in the phone's language: "12,35". */
internal expect fun formatTwoDecimals(value: Double): String

/** [value] rounded half up to at most [maxDecimals] decimals, without trailing zeros, with a decimal comma: "12,345678". */
internal expect fun plainDecimal(value: Double, maxDecimals: Int = 6): String

/** A percent with a decimal comma, as amounts are written: "23,4%". */
internal fun percent(value: Double, decimals: Int = 1): String = fixed(value, decimals, ',') + "%"

/** A share of a whole as a [percent], or "<0,1%" for a part too small to show as 0,1%. */
internal fun share(pct: Double): String = if (pct > 0 && pct < 0.05) "<" + percent(0.1) else percent(pct)

/** "a", "a and b", "a, b and c". */
internal fun andList(items: List<String>): String =
    if (items.size <= 1) items.joinToString() else items.dropLast(1).joinToString(", ") + " and " + items.last()
