package app.tasca.ui

import app.tasca.Features
import app.tasca.data.Ledger
import app.tasca.data.WidgetFigure
import app.tasca.data.figureOf
import app.tasca.domain.Money
import app.tasca.domain.NetWorthLine
import app.tasca.domain.NetWorthRange
import app.tasca.domain.WidgetSeries
import app.tasca.domain.netWorthSeries
import app.tasca.domain.widgetSeries
import app.tasca.ui.screens.netWorthDescription
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate

/**
 * What the net worth widget shows on both phones: today's net worth, the figure Accounts shows, and its line over the
 * Stats card's [range], or the [message] it shows instead of the line. With [hidden] amounts the figure is "**** €",
 * the scale has no labels and [description] reads no amount, while the line stays, as on the Stats card.
 */
class WidgetNetWorth(
    val cents: Long,
    val range: NetWorthRange,
    val series: WidgetSeries?,
    val message: String?,
    val hidden: Boolean,
    val description: String,
) {
    val amount: String get() = amountText(cents, hidden)

    /** The round amount at the bottom of the line, or null with no line or amounts hidden. */
    val lowLabel: String? get() = series?.takeIf { !hidden }?.let { Money.format(it.scale.low, compact = true) }

    /** The round amount at the top of the line, or null with no line or amounts hidden. */
    val highLabel: String? get() = series?.takeIf { !hidden }?.let { Money.format(it.scale.high, compact = true) }
}

/**
 * The net worth widget's figure and line, read from what is stored: it never fetches. With [Features.netWorthChart]
 * off the line says it is not available, and the figure still shows, as the balance widget's Net worth does.
 */
suspend fun Ledger.widgetNetWorth(range: NetWorthRange, today: LocalDate, hidden: Boolean): WidgetNetWorth {
    val cents = figureOf(WidgetFigure.NetWorth, dao.balances().first())?.second ?: 0
    if (!Features.netWorthChart) return WidgetNetWorth(cents, range, null, "Not available", hidden, "")
    val days = netWorthSeries(dao.points(), range, today)
    val series = widgetSeries(days, range, today)
    val description = if (series == null) "" else netWorthDescription(days, setOf(NetWorthLine.NET_WORTH), hidden)
    return WidgetNetWorth(cents, range, series, if (series == null) NO_DAYS else null, hidden, description)
}

internal const val NO_DAYS = "No days recorded yet"
