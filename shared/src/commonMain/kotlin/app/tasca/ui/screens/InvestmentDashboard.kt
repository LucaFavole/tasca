package app.tasca.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import app.tasca.ui.AppViewModel
import app.tasca.ui.components.Donut
import app.tasca.ui.components.SectionCard
import app.tasca.ui.components.ShareBar
import app.tasca.ui.components.chartColors
import app.tasca.ui.formatDate
import app.tasca.ui.percent
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atTime
import app.tasca.ui.components.Slice as Arc

/** The dashboard over the view model's holdings, prices and fund data, as Stats and Investments both show it. */
@Composable
fun InvestmentDashboard(vm: AppViewModel, onEdit: (Long) -> Unit) {
    val holdings by vm.holdings.collectAsStateWithLifecycle()
    val quotes by vm.quotes.collectAsStateWithLifecycle()
    val funds by vm.funds.collectAsStateWithLifecycle()
    val updating by vm.updatingFunds.collectAsStateWithLifecycle()
    val lastUpdate by vm.fundUpdate.collectAsStateWithLifecycle()
    val bySymbol = remember(quotes) { quotes.associateBy { it.symbol } }
    InvestmentDashboard(holdings, bySymbol, funds, updating, lastUpdate, vm::refreshFunds, onEdit)
}

/**
 * What the investments are made of. Regions, sectors, company sizes, countries, currencies and companies cover only the
 * stock part; the asset mix and the costs cover everything. Fund data comes only from the Update fund data button;
 * [lastUpdate] is what the last one did.
 */
@Composable
fun InvestmentDashboard(
    holdings: List<Holding>,
    quotes: Map<String, Quote>,
    funds: List<Fund>,
    updating: Boolean,
    lastUpdate: String? = null,
    onUpdate: () -> Unit,
    onEdit: (Long) -> Unit,
) {
    val b = remember(holdings, quotes, funds) { Allocation.of(holdings, quotes, funds) }
    val c = remember(holdings, quotes, funds) { Coverage.of(holdings, quotes, funds) }
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Header(b, c, updating, lastUpdate, onUpdate)
        if (c.anyFetched) {
            if (b.stockCents > 0) {
                ChartCard("Regions", b.regions, none = OTHER) { it.label }
                ChartCard("Sectors", b.sectors, none = "No data", arcs = 5, rest = "Other sectors") { it.label }
                ChartCard("Company size", b.sizes, none = "No data") { it.label }
                TopCountries(b)
                SectionCard(title = "Currencies") { TopBars(b.currencies, 5, "currencies", none = "No data") { it } }
                if (b.topCompanies.isNotEmpty()) Companies(b)
            }
            SectionCard(title = "Asset mix") {
                Caption("All your investments, bonds and cash included.")
                TopBars(b.assets, b.assets.size, "", none = "Unknown") { it.label }
            }
            Costs(b, c)
            NeedsAttention(b, c, holdings, onEdit)
        }
    }
}

private const val OTHER = "Other or no data"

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

@Composable
private fun Header(b: Breakdown, c: Coverage, updating: Boolean, lastUpdate: String?, onUpdate: () -> Unit) {
    SectionCard {
        val total = b.stockCents + b.leftOutCents
        // A fund's few per mille of cash isn't worth a sentence.
        val leftOut = b.leftOutCents * 100 >= total
        val text = when {
            !c.anyFetched -> "Tap Update fund data to fetch regions, sectors and company sizes."
            b.stockCents <= 0 -> "None of your investments hold stocks, so there are no regions, sectors or sizes to show."
            else -> "Based on your stocks: ${Money.format(b.stockCents)}" +
                (if (leftOut) " of ${Money.format(total)}" else "") +
                (if (c.noData > 0) ", including ${investments(c.noData)} with no data, counted as stocks" else "") + "." +
                (if (leftOut) " Bonds, money market and commodities are left out." else "")
        }
        Text(text, style = MaterialTheme.typography.bodyMedium)
        if (c.anyFetched && c.waiting.isNotEmpty()) {
            val n = c.waiting.size
            Text(
                "${investments(n)} ${if (n == 1) "has" else "have"} no fund data yet. Tap Update fund data.",
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp),
            )
        }
        b.asOf?.let { Caption("Fund data as of " + if (it.start == it.endInclusive) day(it.start) else "${day(it.start)} to ${day(it.endInclusive)}") }
        lastUpdate?.let { Caption("Last update: $it") }
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = onUpdate, enabled = !updating) {
            if (updating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (updating) "Updating fund data" else "Update fund data")
        }
    }
}

private fun investments(n: Int) = if (n == 1) "1 investment" else "$n investments"

private fun day(d: LocalDate) = formatDate(d.atTime(0, 0), "d MMM yyyy")

/** A percent, or "<0,1%" for a part too small to show as 0,1%. */
private fun share(pct: Double) = if (pct > 0 && pct < 0.05) "<" + percent(0.1) else percent(pct)

/** The grey of Other and No data, readable on the cards of light and dark themes alike. */
@Composable
private fun neutral(): Color = lerp(MaterialTheme.colorScheme.outline, MaterialTheme.colorScheme.onSurfaceVariant, 0.5f)

/**
 * A donut of [slices] with a legend listing every one. The largest [arcs] get their own colour; when at least two
 * more are left, those share one grey arc named [rest]. The null row, called [none], takes the neutral grey.
 */
@Composable
private fun <K> ChartCard(
    title: String,
    slices: List<Slice<K>>,
    none: String,
    arcs: Int = 8,
    rest: String = "",
    label: (K) -> String,
) {
    if (slices.isEmpty()) return
    val palette = chartColors()
    val grouped = MaterialTheme.colorScheme.onSurfaceVariant
    val neutral = neutral()
    val named = slices.filter { it.key != null }
    val own = named.take(if (named.size - arcs >= 2) arcs else minOf(named.size, palette.size))
    val others = named.drop(own.size)
    val unknown = slices.filter { it.key == null }
    val name = { s: Slice<K> -> s.key?.let(label) ?: none }
    SectionCard(title = title) {
        Donut(
            own.mapIndexed { i, s -> Arc(s.cents, palette[i]) } +
                listOfNotNull(others.takeIf { it.isNotEmpty() }?.let { Arc(it.sumOf { s -> s.cents }, grouped) }) +
                unknown.map { Arc(it.cents, neutral) },
            Modifier.align(Alignment.CenterHorizontally).size(168.dp),
            thickness = 20.dp,
        ) {
            val top = slices.first()
            Column(Modifier.width(104.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(percent(top.pct), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    name(top), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        own.forEachIndexed { i, s -> LegendLine(palette[i], name(s), s.pct, s.cents) }
        if (others.isNotEmpty()) {
            LegendLine(grouped, rest, others.sumOf { it.pct }, others.sumOf { it.cents })
            others.forEach { LegendLine(null, name(it), it.pct, it.cents) }
        }
        unknown.forEach { LegendLine(neutral, none, it.pct, it.cents) }
    }
}

/** One legend row: the colour dot, or an indent when [color] is null, then the name, the percent and the amount. */
@Composable
private fun LegendLine(color: Color?, name: String, pct: Double, cents: Long) {
    val small = color == null
    Row(
        Modifier.fillMaxWidth().padding(start = if (small) 18.dp else 0.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (color != null) Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        val style = if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium
        val ink = if (small) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
        Text(name, Modifier.weight(1f), style = style, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(share(pct), Modifier.width(52.dp), style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
        Text(Money.format(cents), style = style, color = ink, fontWeight = if (small) null else FontWeight.SemiBold)
    }
}

@Composable
private fun TopCountries(b: Breakdown) {
    if (b.countries.isEmpty()) return
    SectionCard(title = "Top countries") {
        Caption(b.markets.filter { it.pct >= 0.05 }.joinToString(" · ") { "${it.key?.label ?: OTHER} ${percent(it.pct)}" })
        Spacer(Modifier.height(4.dp))
        TopBars(b.countries, 8, "countries", none = OTHER) { Countries.name(it) }
    }
}

/**
 * The [count] largest named rows with bars, then the named rest in one row, or that row itself when only one is
 * left, and the null row called [none].
 */
@Composable
private fun <K> TopBars(slices: List<Slice<K>>, count: Int, noun: String, none: String, label: (K) -> String) {
    val named = slices.filter { it.key != null }
    val shown = if (named.size == count + 1) named else named.take(count)
    shown.forEach { BarLine(label(it.key!!), it.pct, it.cents, MaterialTheme.colorScheme.primary) }
    val more = named.drop(shown.size)
    if (more.isNotEmpty()) BarLine("${more.size} more $noun", more.sumOf { it.pct }, more.sumOf { it.cents }, neutral())
    slices.filter { it.key == null }.forEach { BarLine(none, it.pct, it.cents, neutral()) }
}

@Composable
private fun BarLine(name: String, pct: Double, cents: Long, color: Color) {
    Column(Modifier.padding(vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(share(pct), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Text(Money.format(cents), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(4.dp))
        ShareBar((pct / 100).toFloat().coerceIn(0f, 1f), color)
    }
}

@Composable
private fun Companies(b: Breakdown) {
    SectionCard(title = "Largest companies") {
        Caption("Counted only from each fund's ten largest positions, so a company's real share can be higher.")
        Spacer(Modifier.height(4.dp))
        b.topCompanies.forEach { c ->
            Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(c.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(share(c.pct), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Text(Money.format(c.cents), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** The average TER is over the funds that have one, so the funds left out are named by count. */
@Composable
private fun Costs(b: Breakdown, c: Coverage) {
    val missing = b.missingTer - c.waiting
    SectionCard(title = "Costs") {
        Text(
            b.averageTerPct?.let { "Your funds cost ${percent(it, 2)} a year on average, about ${Money.format(b.yearlyCostCents)}." }
                ?: if (missing.isEmpty() && c.waiting.isEmpty()) "Single stocks have no TER." else "No TER known yet.",
            style = MaterialTheme.typography.bodyLarge,
        )
        if (b.averageTerPct != null && missing.isNotEmpty()) {
            Caption("Not counting ${missing.size} ${if (missing.size == 1) "fund" else "funds"} with no TER.")
        }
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
private fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
}
