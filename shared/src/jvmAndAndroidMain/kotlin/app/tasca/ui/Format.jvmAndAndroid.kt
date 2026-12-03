package app.tasca.ui

import app.tasca.domain.PerThread
import app.tasca.domain.dateFormat
import app.tasca.domain.formatLocale
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toJavaLocalDateTime
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

private val quantityFormats = PerThread { locale: Locale -> DecimalFormat("#,##0.####", DecimalFormatSymbols.getInstance(locale)) }

internal actual fun formatDate(time: LocalDateTime, pattern: String): String = dateFormat(pattern).format(time.toJavaLocalDateTime())

internal actual fun formatQuantity(value: Double): String = quantityFormats[formatLocale()].format(value)

internal actual fun formatTwoDecimals(value: Double): String = "%.2f".format(value)

internal actual fun plainDecimal(value: Double, maxDecimals: Int): String =
    BigDecimal(value).setScale(maxDecimals, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')
