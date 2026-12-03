package app.tasca.domain

import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toJavaMonth
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Currency
import java.util.Locale

private val amountFormats = PerThread { (currency, fractionDigits): Pair<String, Int> ->
    NumberFormat.getCurrencyInstance(Locale.ITALY).apply {
        this.currency = Currency.getInstance(currency)
        minimumFractionDigits = fractionDigits
        maximumFractionDigits = fractionDigits
    }
}

internal actual fun formatAmount(cents: Long, currency: String, fractionDigits: Int): String =
    amountFormats[currency to fractionDigits].format(BigDecimal.valueOf(cents, 2))

internal actual fun isoCurrency(code: String): String? = runCatching { Currency.getInstance(code.uppercase()).currencyCode }.getOrNull()

internal actual fun monthName(month: Month): String = month.toJavaMonth().getDisplayName(TextStyle.FULL, Locale.getDefault())

/** The phone's language for numbers and dates, which a formatter reads only once, when it is built. */
internal fun formatLocale(): Locale = Locale.getDefault(Locale.Category.FORMAT)

private val dateFormats = PerThread { (pattern, locale): Pair<String, Locale> -> DateTimeFormatter.ofPattern(pattern, locale) }

/** The formatter of [pattern] in the phone's current language. */
internal fun dateFormat(pattern: String): DateTimeFormatter = dateFormats[pattern to formatLocale()]

internal actual fun dayAndMonth(date: LocalDate): String = date.toJavaLocalDate().format(dateFormat("d MMM"))
