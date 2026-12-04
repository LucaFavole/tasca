package app.tasca.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasca.data.Fund
import app.tasca.data.Holding
import app.tasca.data.Quote
import app.tasca.domain.Allocation
import app.tasca.domain.Breakdown
import app.tasca.domain.Countries
import app.tasca.domain.Money
import app.tasca.domain.Slice
import app.tasca.domain.exposure
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.LocalAmountsHidden
import app.tasca.ui.amountsSpoken
import app.tasca.ui.money
import app.tasca.ui.BreakdownChart
import app.tasca.ui.DonutPart
import app.tasca.ui.OTHER_OR_NO_DATA
import app.tasca.ui.components.SectionCard
import app.tasca.ui.components.ShareBar
import app.tasca.ui.formatDate
import app.tasca.ui.percent
import app.tasca.ui.share
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atTime

/** The dashboard over the view model's holdings, prices and fund data, as Stats and Investments both show it. */
@Composable
fun InvestmentDashboard(vm: AppViewModel, onEdit: (Long) -> Unit) {
    val holdings by vm.holdings.collectAsStateWithLifecycle()
    val quotes by vm.quotes.collectAsStateWithLifecycle()
    val funds by vm.funds.collectAsStateWithLifecycle()
    val updating by vm.updatingFunds.collectAsStateWithLifecycle()
    val lastUpdate by vm.fundUpdate.collectAsStateWithLifecycle()
    val large by vm.chartAskedLarge.collectAsStateWithLifecycle()
    val bySymbol = remember(quotes) { quotes.associateBy { it.symbol } }
    InvestmentDashboard(holdings, bySymbol, funds, updating, lastUpdate, large, { vm.chartAskedLarge.value = null }, vm::refreshFunds, onEdit)
}

/** Whether the dashboard's rows show each part's share or its amount; never both. */
internal enum class Values { PERCENT, AMOUNT }

internal fun Values.of(pct: Double, cents: Long) = if (this == Values.PERCENT) share(pct) else Money.format(cents, compact = true)

internal fun Values.of(part: DonutPart) = if (this == Values.PERCENT) part.percent else Money.format(part.cents, compact = true)

/** A row too small to show as 0,1% is left out, unless it is the only one. */
internal fun shown(pct: Double, rows: Int) = rows == 1 || pct >= 0.05

/**
 * What the investments are made of: the three donuts first, the rest under More details. Regions, sectors, company
 * sizes, countries, currencies and companies cover only the stock part; the asset mix and the costs cover everything.
 * Fund data comes only from the Update fund data button; [lastUpdate] is what the last one did. [askedLarge] is the
 * donut to open large at once, as a tapped widget asks.
 */
@Composable
fun InvestmentDashboard(
    holdings: List<Holding>,
    quotes: Map<String, Quote>,
    funds: List<Fund>,
    updating: Boolean,
    lastUpdate: String? = null,
    askedLarge: BreakdownChart? = null,
    onLargeShown: () -> Unit = {},
    onUpdate: () -> Unit,
    onEdit: (Long) -> Unit,
) {
    val b = remember(holdings, quotes, funds) { Allocation.of(holdings, quotes, funds) }
    val c = remember(holdings, quotes, funds) { Coverage.of(holdings, quotes, funds) }
    var chosen by rememberSaveable { mutableStateOf(Values.PERCENT) }
    // A part's amount is as private as a balance, so with amounts hidden the breakdown shows shares only.
    val hidden = LocalAmountsHidden.current
    val values = if (hidden) Values.PERCENT else chosen
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!c.anyFetched) {
            FirstRun(updating, onUpdate)
        } else {
            Header(b, c, updating, lastUpdate, onUpdate, values, canShowAmounts = !hidden) { chosen = it }
            NeedsAttention(b, c, holdings, onEdit)
            if (b.stockCents > 0) BreakdownChart.entries.forEach { ChartCard(it, b, values, holdings, quotes, funds, onEdit, it == askedLarge, onLargeShown) }
            MoreDetails(b, c, values)
        }
    }
}

/**
 * Which held symbols nothing was fetched for yet ([waiting]), whether anything was fetched at all, and how many held
 * symbols count in full as stocks because their asset mix is unknown.
 */
private class Coverage(val waiting: Set<String>, val anyFetched: Boolean, val noData: Int) {
    companion object {
        fun of(holdings: List<Holding>, quotes: Map<String, Quote>, funds: List<Fund>): Coverage {
            val bySymbol = funds.associateBy { it.symbol }
            val held = holdings.groupBy { it.symbol }
            val waiting = held.keys.filterTo(HashSet()) { !hasFetched(bySymbol[it]) }
            val noData = held.count { (symbol, hs) ->
                val mix = bySymbol[symbol]?.exposure(hs.first().name, quotes[symbol]?.currency)?.assets.orEmpty()
                hs.sumOf { it.valueCents(quotes[symbol]) } > 0 && mix.isEmpty()
            }
            return Coverage(waiting, waiting.size < held.size, noData)
        }
    }
}

/** Whether Update fund data ever got anything for this instrument; false without a fund row. */
internal fun hasFetched(fund: Fund?): Boolean = fund != null && (fund.yahoo.fetchedAt > 0 || fund.extraEtf.fetchedAt > 0)

/** Before anything is fetched, a labelled button, since an icon alone would not say what it does. */
@Composable
private fun FirstRun(updating: Boolean, onUpdate: () -> Unit) {
    SectionCard {
        Text("Tap Update fund data to fetch regions, sectors and company sizes.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = onUpdate, enabled = !updating) {
            if (updating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Icon(Icons.Outlined.CloudDownload, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (updating) "Updating fund data" else "Update fund data")
        }
    }
}

@Composable
private fun Header(b: Breakdown, c: Coverage, updating: Boolean, lastUpdate: String?, onUpdate: () -> Unit, values: Values, canShowAmounts: Boolean, onValues: (Values) -> Unit) {
    Column(Modifier.padding(start = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(headline(b), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(8.dp))
            ValuesSwitch(values, canShowAmounts, onValues)
            Spacer(Modifier.width(4.dp))
            val label = if (updating) "Updating fund data" else "Update fund data"
            FilledTonalIconButton(onClick = onUpdate, enabled = !updating, modifier = Modifier.semantics { contentDescription = label }) {
                if (updating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Outlined.CloudDownload, null, Modifier.size(20.dp))
            }
        }
        if (b.stockCents <= 0) Caption("None of your investments hold stocks, so there are no regions, sectors or sizes to show.")
        b.asOf?.takeIf { it.start != it.endInclusive }?.let { Caption("Fund data from ${day(it.start)} to ${day(it.endInclusive)}.") }
        if (c.noData > 0) Caption("${investments(c.noData)} with no data ${if (c.noData == 1) "counts" else "count"} as stocks.")
        if (c.waiting.isNotEmpty()) {
            val n = c.waiting.size
            Caption("${investments(n)} ${if (n == 1) "has" else "have"} no fund data yet: tap the cloud icon.")
        }
        lastUpdate?.let { Caption("Last update: $it") }
    }
}

/**
 * What the charts are based on, short enough for one line beside the switch: the stock part of the whole and the
 * newest fund data, such as "Stocks 75% · data 26 Nov". The captions under it say the rest.
 */
private fun headline(b: Breakdown): String {
    if (b.stockCents <= 0) return "No stocks"
    val total = b.stockCents + b.leftOutCents
    // A fund's few per mille of cash isn't worth mentioning.
    val stocks = if (b.leftOutCents * 100 >= total) "Stocks ${percent(b.stockCents * 100.0 / total, 0)}" else "All stocks"
    return stocks + (b.asOf?.let { " · data ${day(it.endInclusive)}" } ?: "")
}

private fun investments(n: Int) = if (n == 1) "1 investment" else "$n investments"

/** "26 Nov", with the year only when it isn't this year's. */
private fun day(d: LocalDate): String {
    return formatDate(d.atTime(0, 0), if (d.year == today().year) "d MMM" else "d MMM yyyy")
}

@Composable
private fun ValuesSwitch(values: Values, canShowAmounts: Boolean, onValues: (Values) -> Unit) {
    // 48 dp a segment, narrower than their default, so the headline beside them keeps to one line at large font sizes.
    SingleChoiceSegmentedButtonRow(Modifier.width(96.dp)) {
        listOf(Values.PERCENT to "%", Values.AMOUNT to Money.symbol()).forEachIndexed { i, (v, label) ->
            SegmentedButton(
                values == v, { onValues(v) }, SegmentedButtonDefaults.itemShape(i, 2),
                modifier = Modifier.semantics { contentDescription = if (v == Values.PERCENT) "Show percents" else "Show amounts" },
                enabled = canShowAmounts || v == Values.PERCENT,
                icon = {},
            ) { Text(label) }
        }
    }
}

/** Countries, companies, currencies, the asset mix and the costs, folded away until asked for, or open when there are no charts. */
@Composable
private fun MoreDetails(b: Breakdown, c: Coverage, values: Values) {
    var open by rememberSaveable { mutableStateOf(b.stockCents <= 0) }
    SectionCard {
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = if (open) "Hide details" else "Show details") { open = !open },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text("More details", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (!open) Caption("Countries, companies, currencies, asset mix and costs")
            }
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
        }
        if (!open) return@SectionCard
        if (b.stockCents > 0) {
            if (b.countries.isNotEmpty()) Detail("Top countries") {
                Caption(b.markets.filter { it.pct >= 0.05 }.joinToString(" · ") { "${it.key?.label ?: OTHER_OR_NO_DATA} ${percent(it.pct)}" })
                Spacer(Modifier.height(4.dp))
                TopBars(b.countries, 5, "countries", OTHER_OR_NO_DATA, values) { Countries.name(it) }
            }
            if (b.topCompanies.isNotEmpty()) Detail("Largest companies") {
                Caption("Counted only from each fund's ten largest positions, so a company's real share can be higher.")
                Spacer(Modifier.height(4.dp))
                b.topCompanies.filter { shown(it.pct, b.topCompanies.size) }.forEach { ValueLine(it.name, values.of(it.pct, it.cents)) }
            }
            Detail("Currencies") { TopBars(b.currencies, 5, "currencies", "No data", values) { it } }
        }
        Detail("Asset mix") {
            Caption("All your investments, bonds and cash included.")
            TopBars(b.assets, b.assets.size, "", "Unknown", values) { it.label }
        }
        Detail("Costs") { Costs(b, c) }
    }
}

@Composable
private fun Detail(title: String, content: @Composable () -> Unit) {
    HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 12.dp))
    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    content()
}

/**
 * The [count] largest named rows with bars, then the named rest in one row, or that row itself when only one is
 * left, and the null row called [none]. Rows under 0,1% are left out.
 */
@Composable
private fun <K> TopBars(slices: List<Slice<K>>, count: Int, noun: String, none: String, values: Values, label: (K) -> String) {
    val named = slices.filter { it.key != null }
    val top = if (named.size == count + 1) named else named.take(count)
    val more = named.drop(top.size)
    val rows = slices.size
    top.filter { shown(it.pct, rows) }.forEach { BarLine(label(it.key!!), it.pct, values.of(it.pct, it.cents), MaterialTheme.colorScheme.primary) }
    if (more.isNotEmpty() && shown(more.sumOf { it.pct }, rows)) {
        BarLine("${more.size} more $noun", more.sumOf { it.pct }, values.of(more.sumOf { it.pct }, more.sumOf { it.cents }), neutral())
    }
    slices.filter { it.key == null && shown(it.pct, rows) }.forEach { BarLine(none, it.pct, values.of(it.pct, it.cents), neutral()) }
}

@Composable
private fun BarLine(name: String, pct: Double, value: String, color: Color) {
    Column(Modifier.padding(vertical = 4.dp)) {
        ValueLine(name, value, padding = 0.dp)
        Spacer(Modifier.height(4.dp))
        ShareBar((pct / 100).toFloat().coerceIn(0f, 1f), color)
    }
}

@Composable
private fun ValueLine(name: String, value: String, padding: Dp = 4.dp) {
    Row(Modifier.padding(vertical = padding), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

/** The average TER is over the funds that have one, so the funds left out are named by count. */
@Composable
private fun Costs(b: Breakdown, c: Coverage) {
    val missing = b.missingTer - c.waiting
    val cost = b.averageTerPct?.let { "Your funds cost ${percent(it, 2)} a year on average, about ${money(b.yearlyCostCents)}." }
        ?: if (missing.isEmpty() && c.waiting.isEmpty()) "Single stocks have no TER." else "No TER known yet."
    Text(cost, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp).amountsSpoken(cost))
    if (b.averageTerPct != null && missing.isNotEmpty()) {
        Caption("Not counting ${missing.size} ${if (missing.size == 1) "fund" else "funds"} with no TER.")
    }
}

/**
 * The funds still missing an ISIN or a TER, and the holdings whose countries are unknown; each opens its holding's
 * edit screen. What nothing was fetched for yet waits for an update instead, and a fund without an ISIN is listed
 * only once, since its ISIN brings its countries.
 */
@Composable
private fun NeedsAttention(b: Breakdown, c: Coverage, holdings: List<Holding>, onEdit: (Long) -> Unit) {
    val isin = b.missingIsin - c.waiting
    val ter = b.missingTer - c.waiting
    val countries = b.missingCountries - c.waiting - isin.toSet()
    if (isin.isEmpty() && ter.isEmpty() && countries.isEmpty()) return
    SectionCard(title = "Needs attention") {
        Missing("Add the ISIN of", isin, holdings, onEdit)
        Missing("Add the TER of", ter, holdings, onEdit)
        Missing("No country data, counted under Other", countries, holdings, onEdit)
    }
}

@Composable
private fun Missing(title: String, symbols: List<String>, holdings: List<Holding>, onEdit: (Long) -> Unit) {
    if (symbols.isEmpty()) return
    Caption("$title:")
    for (symbol in symbols) {
        val h = holdings.firstOrNull { it.symbol == symbol } ?: continue
        Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onEdit(h.id) }.padding(vertical = 8.dp)) {
            Text(h.name, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(h.symbol, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
}
