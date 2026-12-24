package app.tasca.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import app.tasca.data.Ledger
import app.tasca.data.TxnKind
import app.tasca.data.WidgetFigure
import app.tasca.data.figureOf
import app.tasca.domain.NetWorthRange
import app.tasca.ui.components.chartColors
import app.tasca.ui.components.donutArcs
import app.tasca.ui.components.noDataGrey
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.look
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.roundToInt
import kotlin.time.Instant

/**
 * The widget.json the iOS widgets read, since a widget extension has no database. For the balance widget: every
 * account it can show, the Total, the Net worth and the default expense account, which a widget with no pick shows.
 * For the recent activity widget: the latest [RECENT] transactions, with the texts of the Android widgets. A row's
 * "detail", "Main · Today", is as read on [today], and its "details" as read on each of "days": [today] and the
 * [DAYS_AHEAD] after, as yyyy-MM-dd. The widget draws its coming days ahead, when no Kotlin runs, and picks the text
 * of the day it shows, so "Today" turns into "Yesterday" at midnight without the app.
 * With [hidden], the "amount" of the Total, of the Net worth and of every account but the default one is "**** €" and
 * "hidden" is true, so the balance widget drops the colour that tells a debt from savings; "amountCents" stays real,
 * since the file never leaves the App Group. The default account and the recent transactions always show their amounts.
 * For the breakdown widget: each donut of Investments › Breakdown as Android's breakdown widgets draw it, in percents
 * and angles with no amounts, so [hidden] does not change it. Its colours are those of [colors] in dark mode, since
 * the iOS widgets are always dark. For the net worth widget, whose figure is "netWorth": its line over the Stats card's
 * [range] up to [today], as [WidgetNetWorth] has it for both phones.
 */
suspend fun widgetSnapshot(
    ledger: Ledger,
    defaults: DefaultAccounts,
    hidden: Boolean,
    colors: ColorTheme,
    range: NetWorthRange,
    today: LocalDate,
    updated: Instant,
): String {
    val accounts = ledger.dao.balances().first()
    val recent = ledger.recentRows(RECENT)
    val days = List(DAYS_AHEAD + 1) { today.plus(it, DateTimeUnit.DAY) }
    val main = defaultAccount(defaults, accounts, TxnKind.EXPENSE)
    val donuts = BreakdownChart.entries.map { it to it.widget(ledger.dao) }
    val worth = ledger.widgetNetWorth(range, today, hidden)
    fun JsonObjectBuilder.amount(cents: Long, hidden: Boolean) {
        put("amount", amountText(cents, hidden))
        put("amountCents", cents)
    }
    return buildJsonObject {
        put("defaultId", main)
        putJsonArray("accounts") {
            for (a in accounts.filter { !it.deleted }) addJsonObject {
                put("id", a.id)
                put("name", a.name)
                amount(a.balanceCents, hidden && a.id != main)
            }
        }
        ledger.figureOf(WidgetFigure.Total, accounts)?.let { (_, cents) -> putJsonObject("total") { amount(cents, hidden) } }
        ledger.figureOf(WidgetFigure.NetWorth, accounts)?.let { (_, cents) -> putJsonObject("netWorth") { amount(cents, hidden) } }
        putJsonArray("recent") {
            for (r in recent) addJsonObject {
                put("id", r.id)
                put("name", r.name)
                put("detail", r.detail(today))
                putJsonArray("details") { for (day in days) add(r.detail(day)) }
                put("amount", r.amount)
                put("kind", r.kind.name)
            }
        }
        putJsonArray("days") { for (day in days) add(day.toString()) }
        putJsonObject("breakdown") {
            for ((chart, donut) in donuts) putJsonObject(chart.name.lowercase()) { donut(chart, donut, colors) }
        }
        putJsonObject("netWorthChart") { netWorthChart(worth, colors) }
        put("hidden", hidden)
        put("updated", updated.toString())
    }.toString()
}

/**
 * One donut: its title, the message it shows instead of parts, and each part that has an arc, with the angles of
 * [donutArcs], which are those Android draws: degrees clockwise, 0 at 3 o'clock.
 */
private fun JsonObjectBuilder.donut(chart: BreakdownChart, donut: WidgetDonut, colors: ColorTheme) {
    val look = colors.look(dark = true, wallpaper = null)
    val palette = chartColors(look.ground)
    val arcs = donutArcs(donut.parts.map { it.cents })
    put("title", chart.title)
    put("message", donut.message)
    putJsonArray("parts") {
        donut.parts.forEachIndexed { i, part ->
            if (arcs[i].sweep > 0f) addJsonObject {
                put("label", part.label)
                put("shortLabel", part.shortLabel)
                put("percent", part.percent)
                put("start", tenths(arcs[i].start))
                put("sweep", tenths(arcs[i].sweep))
                put(
                    "color",
                    when (val color = part.color) {
                        is PartColor.Palette -> palette[color.index]
                        PartColor.Rest -> look.subtext
                        PartColor.NoData -> noDataGrey(look.line, look.subtext)
                    }.hex(),
                )
            }
        }
    }
}

/**
 * The net worth widget's line: the range's label, the message it shows instead of a line, and each value with its
 * position across the range, from 0 on its first day to 1 today, on a scale from "low" to "high", which are round
 * and labelled while amounts show. Its colour is that of the Stats card's net worth line, in dark mode.
 */
private fun JsonObjectBuilder.netWorthChart(worth: WidgetNetWorth, colors: ColorTheme) {
    val series = worth.series
    put("range", worth.range.label)
    put("message", worth.message)
    putJsonArray("x") { series?.positions?.forEach { add((it * 10_000).roundToInt() / 10_000.0) } }
    putJsonArray("values") { series?.values?.forEach { add(it) } }
    put("low", series?.scale?.low)
    put("high", series?.scale?.high)
    put("lowLabel", worth.lowLabel)
    put("highLabel", worth.highLabel)
    put("description", worth.description)
    put("color", colors.look(dark = true, wallpaper = null).accent.hex())
}

/** [degrees] to one decimal, so the file reads the same from every platform. */
private fun tenths(degrees: Float): Double = (degrees * 10).roundToInt() / 10.0

/** "#RRGGBB", without the alpha. */
private fun Color.hex(): String = "#" + (toArgb() and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

/** WidgetKit lists cannot scroll, so the iOS recent activity widget shows this many rows; Android's scrolls through 30. */
private const val RECENT = 6

/**
 * The days after the one written that the recent rows' texts are written for. A row dated up to tomorrow reads its
 * date for good by the third; the widget keeps the last day's texts after it, until the app writes again.
 */
private const val DAYS_AHEAD = 3
