package app.tasca.ui

import app.tasca.Features
import app.tasca.data.Fund
import app.tasca.data.Holding
import app.tasca.data.LedgerDao
import app.tasca.data.Quote
import app.tasca.domain.Allocation
import app.tasca.domain.Breakdown
import app.tasca.domain.CapSize
import app.tasca.domain.Region
import app.tasca.domain.Sector
import app.tasca.domain.Slice
import app.tasca.domain.SliceDetail
import app.tasca.ui.components.chartColorCount
import app.tasca.ui.screens.hasFetched

/** What a donut part is drawn in: a colour of `chartColors()` by place, the grey of a merged rest, or the grey of Other and No data. */
sealed interface PartColor {
    data class Palette(val index: Int) : PartColor
    data object Rest : PartColor
    data object NoData : PartColor
}

/**
 * One part of a breakdown donut, in the order it is drawn and listed. [percent] is written as the dashboard writes
 * it; [members] are the parts a merged rest stands for.
 */
data class DonutPart(
    val label: String,
    val percent: String,
    val cents: Long,
    val color: PartColor,
    val members: List<DonutPart> = emptyList(),
) {
    /** The name for a legend row beside a donut, such as "N. America"; the donut's hole and titles use [label]. */
    val shortLabel: String get() = SHORT[label] ?: label
}

private val SHORT = mapOf(
    "North America" to "N. America", "Emerging markets" to "Emerging", "Asia-Pacific developed" to "Asia-Pac. dev.",
    "Other or no data" to "Other", "Financial services" to "Financials", "Communication services" to "Comm. services",
    "Consumer cyclical" to "Cons. cyclical", "Consumer defensive" to "Cons. defensive", "Basic materials" to "Materials",
    "Other sectors" to "Others",
)

/** The three donuts of Investments › Breakdown, which the home-screen widgets show too. */
enum class BreakdownChart(val title: String) {
    REGIONS("Regions"),
    SECTORS("Sectors"),
    SIZES("Company size");

    /** The parts of this chart. Sectors keep the [sectors] largest in colour: five on a widget, seven on the dashboard. */
    fun parts(b: Breakdown, sectors: Int = 5): List<DonutPart> = when (this) {
        REGIONS -> donutParts(b.regions, none = OTHER_OR_NO_DATA) { it.label }
        SECTORS -> donutParts(b.sectors, none = "No data", arcs = sectors, rest = "Other sectors") { it.label }
        SIZES -> donutParts(b.sizes, none = "No data") { it.label }
    }

    /**
     * The holdings behind the part named [label], and a region's countries. A name that is no region, sector or size
     * is the Other or No data part.
     */
    fun detail(label: String, holdings: List<Holding>, quotes: Map<String, Quote>, funds: List<Fund>): SliceDetail = when (this) {
        REGIONS -> Allocation.regionDetail(holdings, quotes, funds, Region.entries.firstOrNull { it.label == label })
        SECTORS -> Allocation.sectorDetail(holdings, quotes, funds, Sector.entries.firstOrNull { it.label == label })
        SIZES -> Allocation.sizeDetail(holdings, quotes, funds, CapSize.entries.firstOrNull { it.label == label })
    }

    /** What a home-screen widget shows for this chart, from the stored holdings, prices and fund data. */
    fun widget(holdings: List<Holding>, quotes: Map<String, Quote>, funds: List<Fund>): WidgetDonut {
        val fetched = funds.filter(::hasFetched).mapTo(HashSet()) { it.symbol }
        val b = Allocation.of(holdings, quotes, funds)
        val message = when {
            holdings.isEmpty() -> "No investments yet"
            holdings.none { it.symbol in fetched } -> "Open Tasca and tap Update fund data"
            b.stockCents <= 0 -> "None of your investments hold stocks"
            else -> null
        }
        return WidgetDonut(if (message == null) parts(b) else emptyList(), message)
    }
}

/** A widget's donut [parts], or the [message] it shows instead when there is nothing to draw. */
data class WidgetDonut(val parts: List<DonutPart>, val message: String?)

/**
 * What a home-screen widget shows for this chart, read from [dao] as it is stored. With [Features.investmentBreakdown]
 * off it says it is not available, on both phones.
 */
suspend fun BreakdownChart.widget(dao: LedgerDao): WidgetDonut =
    if (Features.investmentBreakdown) widget(dao.holdings(), dao.quotes().associateBy { it.symbol }, dao.funds())
    else WidgetDonut(emptyList(), "Not available")

internal const val OTHER_OR_NO_DATA = "Other or no data"

/**
 * [slices] as donut parts. The largest [arcs] named ones get their own colour; when at least two more are left, those
 * become one part called [rest]. The null row, called [none], comes last.
 */
private fun <K> donutParts(
    slices: List<Slice<K>>,
    none: String,
    arcs: Int = chartColorCount,
    rest: String = "",
    label: (K) -> String,
): List<DonutPart> {
    val named = slices.filter { it.key != null }
    val own = named.take(if (named.size - arcs >= 2) arcs else minOf(named.size, chartColorCount))
    val others = named.drop(own.size)
    val merged = others.takeIf { it.isNotEmpty() }?.let { o ->
        val members = o.map { DonutPart(label(it.key!!), share(it.pct), it.cents, PartColor.Rest) }
        DonutPart(rest, share(o.sumOf { it.pct }), o.sumOf { it.cents }, PartColor.Rest, members)
    }
    return own.mapIndexed { i, s -> DonutPart(label(s.key!!), share(s.pct), s.cents, PartColor.Palette(i)) } +
        listOfNotNull(merged) +
        slices.filter { it.key == null }.map { DonutPart(none, share(it.pct), it.cents, PartColor.NoData) }
}
