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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tasca.data.Fund
import app.tasca.data.Holding
import app.tasca.data.Quote
import app.tasca.domain.Allocation
import app.tasca.domain.Money
import app.tasca.domain.Slice
import app.tasca.domain.exposure
import app.tasca.domain.oneDecimal
import app.tasca.ui.components.EmptyHint
import app.tasca.ui.components.SectionCard
import app.tasca.ui.formatTwoDecimals

/** The portfolio split by asset class, region and sector, and what its funds cost a year. */
@Composable
fun BreakdownView(holdings: List<Holding>, quotes: Map<String, Quote>, funds: List<Fund>, onEdit: (Long) -> Unit) {
    if (funds.none { f -> holdings.any { it.symbol == f.symbol } }) {
        EmptyHint("Fund data is fetched from Yahoo Finance with the prices.")
        return
    }
    val b = remember(holdings, quotes, funds) {
        Allocation.of(holdings.map { it.symbol to it.valueCents(quotes[it.symbol]) }, funds.associate { it.symbol to it.exposure() })
    }
    val bySymbol = holdings.associateBy { it.symbol }
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "Asset mix") { Slices(b.assets, "Unknown") { it.label } }
        SectionCard(title = "Regions") {
            Slices(b.regions, "Not set") { it.label }
            Missing("Add the region split of", b.missingRegion, bySymbol, onEdit)
        }
        SectionCard(title = "Sectors") {
            Text("Share of the stock part", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Slices(b.sectors, "No data") { it.label }
        }
        SectionCard(title = "Costs") {
            Text(
                b.averageTerPct?.let { "Average TER ${formatTwoDecimals(it)}% · about ${Money.format(b.yearlyCostCents)} a year" }
                    ?: if (b.missingTer.isEmpty()) "Single stocks have no TER" else "No TER known yet",
                style = MaterialTheme.typography.bodyLarge,
            )
            Missing("Add the TER of", b.missingTer, bySymbol, onEdit)
        }
    }
}

@Composable
private fun <K> Slices(slices: List<Slice<K>>, none: String, label: (K) -> String) {
    for (s in slices) {
        val color = if (s.key == null) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary
        Column(Modifier.padding(vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.key?.let(label) ?: none, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${oneDecimal(s.pct)}%", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Text(Money.format(s.cents), fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(4.dp))
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
                Box(Modifier.fillMaxWidth((s.pct / 100).toFloat()).height(6.dp).clip(CircleShape).background(color))
            }
        }
    }
}

/** The holdings behind [symbols], each opening its edit screen. */
@Composable
private fun Missing(title: String, symbols: List<String>, bySymbol: Map<String, Holding>, onEdit: (Long) -> Unit) {
    if (symbols.isEmpty()) return
    Text(
        "$title:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
    )
    for (symbol in symbols) {
        val h = bySymbol[symbol] ?: continue
        Text(
            h.name, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onEdit(h.id) }.padding(vertical = 8.dp),
        )
    }
}
