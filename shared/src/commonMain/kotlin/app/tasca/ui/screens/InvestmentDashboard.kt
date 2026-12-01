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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tasca.data.Fund
import app.tasca.data.Holding
import app.tasca.data.Quote
import app.tasca.domain.Allocation
import app.tasca.domain.Breakdown
import app.tasca.domain.Countries
import app.tasca.domain.Money
import app.tasca.domain.Slice
import app.tasca.ui.components.Donut
import app.tasca.ui.components.SectionCard
import app.tasca.ui.components.ShareBar
import app.tasca.ui.components.chartColors
import app.tasca.ui.formatDate
import app.tasca.ui.percent
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atTime
import app.tasca.ui.components.Slice as Arc

/**
 * What the investments are made of. Regions, sectors, company sizes, countries, currencies and companies cover only the
 * stock part; the asset mix and the costs cover everything. Fund data comes only from the Update fund data button.
 */
@Composable
fun InvestmentDashboard(
    holdings: List<Holding>,
    quotes: Map<String, Quote>,
    funds: List<Fund>,
    updating: Boolean,
    onUpdate: () -> Unit,
    onEdit: (Long) -> Unit,
) {
    val b = remember(holdings, quotes, funds) { Allocation.of(holdings, quotes, funds) }
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Header(b, updating, onUpdate)
        if (b.hasFundData) {
            if (b.stockCents > 0) {
                ChartCard("Regions", b.regions, none = "Other") { it.label }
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
            Costs(b)
            NeedsAttention(b, holdings, onEdit)
        }
    }
}

@Composable
private fun Header(b: Breakdown, updating: Boolean, onUpdate: () -> Unit) {
    SectionCard {
        val text = when {
            !b.hasFundData -> "Tap Update fund data to fetch regions, sectors and company sizes."
            b.stockCents <= 0 -> "None of your investments hold stocks, so there are no regions, sectors or sizes to show."
            b.leftOutCents > 0 ->
                "Based on your stocks: ${Money.format(b.stockCents)} of ${Money.format(b.stockCents + b.leftOutCents)}. " +
                    "Bonds, money market and commodities are left out."
            else -> "Based on your stocks: ${Money.format(b.stockCents)}."
        }
        Text(text, style = MaterialTheme.typography.bodyMedium)
        b.asOf?.let { Caption("Fund data as of " + if (it.start == it.endInclusive) day(it.start) else "${day(it.start)} to ${day(it.endInclusive)}") }
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = onUpdate, enabled = !updating) {
            if (updating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (updating) "Updating fund data" else "Update fund data")
        }
    }
}

/** Whether Update fund data ever got anything for this instrument; false without a fund row. */
internal fun hasFetched(fund: Fund?): Boolean = fund != null && (fund.yahoo.fetchedAt > 0 || fund.extraEtf.fetchedAt > 0)

private fun day(d: LocalDate) =formatDate(d.atTime(0, 0), "d MMM yyyy")

/**
 * A donut of [slices] with a legend listing every one. Only the largest [arcs] get their own colour; the rest share one
 * grey arc named [rest], and the null row, called [none], takes the outline grey.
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
    val neutral = MaterialTheme.colorScheme.outline
    val named = slices.filter { it.key != null }
    val own = named.take(arcs)
    val others = named.drop(arcs)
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
        Text(name, Modifier.weight(1f), style = style, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(percent(pct), Modifier.width(52.dp), style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
        Text(Money.format(cents), style = style, color = ink, fontWeight = if (small) null else FontWeight.SemiBold)
    }
}

@Composable
private fun TopCountries(b: Breakdown) {
    if (b.countries.isEmpty()) return
    SectionCard(title = "Top countries") {
        Caption(b.markets.joinToString(" · ") { "${it.key?.label ?: "Other"} ${percent(it.pct)}" })
        Spacer(Modifier.height(4.dp))
        TopBars(b.countries, 8, "countries", none = "Other") { Countries.name(it) }
    }
}

/** The [count] largest named rows with bars, one row for the named rest, and the null row called [none]. */
@Composable
private fun <K> TopBars(slices: List<Slice<K>>, count: Int, noun: String, none: String, label: (K) -> String) {
    val named = slices.filter { it.key != null }
    named.take(count).forEach { BarLine(label(it.key!!), it.pct, it.cents, MaterialTheme.colorScheme.primary) }
    val more = named.drop(count)
    if (more.isNotEmpty()) BarLine("${more.size} more $noun", more.sumOf { it.pct }, more.sumOf { it.cents }, MaterialTheme.colorScheme.outline)
    slices.filter { it.key == null }.forEach { BarLine(none, it.pct, it.cents, MaterialTheme.colorScheme.outline) }
}

@Composable
private fun BarLine(name: String, pct: Double, cents: Long, color: Color) {
    Column(Modifier.padding(vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(percent(pct), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Text(Money.format(cents), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(4.dp))
        ShareBar((pct / 100).toFloat().coerceIn(0f, 1f), color)
    }
}

@Composable
private fun Companies(b: Breakdown) {
    SectionCard(title = "Largest companies") {
        Caption("From each fund's ten largest positions, so real weights can be higher.")
        Spacer(Modifier.height(4.dp))
        b.topCompanies.forEach { c ->
            Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(c.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(percent(c.pct), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Text(Money.format(c.cents), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun Costs(b: Breakdown) {
    SectionCard(title = "Costs") {
        Text(
            b.averageTerPct?.let { "Average TER ${percent(it, 2)} · about ${Money.format(b.yearlyCostCents)} a year" }
                ?: if (b.missingTer.isEmpty()) "Single stocks have no TER." else "No TER known yet.",
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** The funds still missing an ISIN or a TER; each opens its holding's edit screen. */
@Composable
private fun NeedsAttention(b: Breakdown, holdings: List<Holding>, onEdit: (Long) -> Unit) {
    if (b.missingIsin.isEmpty() && b.missingTer.isEmpty()) return
    SectionCard(title = "Needs attention") {
        Missing("Add the ISIN of", b.missingIsin, holdings, onEdit)
        Missing("Add the TER of", b.missingTer, holdings, onEdit)
    }
}

@Composable
private fun Missing(title: String, symbols: List<String>, holdings: List<Holding>, onEdit: (Long) -> Unit) {
    if (symbols.isEmpty()) return
    Caption("$title:")
    for (symbol in symbols) {
        val h = holdings.firstOrNull { it.symbol == symbol } ?: continue
        Text(
            h.name, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onEdit(h.id) }.padding(vertical = 10.dp),
        )
    }
}

@Composable
private fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
}
