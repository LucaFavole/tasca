package app.tasca.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.tasca.domain.Breakdown
import app.tasca.ui.BreakdownChart
import app.tasca.ui.DonutPart
import app.tasca.ui.PartColor
import app.tasca.ui.components.Donut
import app.tasca.ui.components.SectionCard
import app.tasca.ui.components.chartColors
import app.tasca.ui.components.noDataGrey
import app.tasca.ui.components.Slice as Arc

/** The grey of Other and No data, readable on the cards of light and dark themes alike. */
@Composable
internal fun neutral(): Color = noDataGrey(MaterialTheme.colorScheme.outline, MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun partColors(): (PartColor) -> Color {
    val palette = chartColors()
    val rest = MaterialTheme.colorScheme.onSurfaceVariant
    val none = neutral()
    return {
        when (it) {
            is PartColor.Palette -> palette[it.index]
            PartColor.Rest -> rest
            PartColor.NoData -> none
        }
    }
}

/**
 * The donut of [chart] with its legend beside it, or under it when the card is too narrow for the font size. Sectors
 * keep seven in colour; the rest is one grey arc, listed one by one after Show all.
 */
@Composable
internal fun ChartCard(chart: BreakdownChart, b: Breakdown, values: Values) {
    val parts = chart.parts(b, sectors = 7)
    if (parts.isEmpty()) return
    val colorOf = partColors()
    var all by rememberSaveable { mutableStateOf(false) }
    SectionCard(title = chart.title) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth / LocalDensity.current.fontScale < 260.dp) {
                Column {
                    ChartDonut(parts, colorOf, Modifier.align(Alignment.CenterHorizontally).size(160.dp))
                    Spacer(Modifier.height(12.dp))
                    Legend(parts, colorOf, values, all, { all = !all }, Modifier.fillMaxWidth())
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ChartDonut(parts, colorOf, Modifier.weight(0.34f).aspectRatio(1f))
                    Spacer(Modifier.width(16.dp))
                    Legend(parts, colorOf, values, all, { all = !all }, Modifier.weight(0.66f))
                }
            }
        }
    }
}

/**
 * The ring of [parts] with the largest one's percent and full name in its hole. The hole does not grow with the font
 * size, so its text keeps its size too; the first legend line says the same at the reader's size.
 */
@Composable
private fun ChartDonut(parts: List<DonutPart>, colorOf: (PartColor) -> Color, modifier: Modifier) {
    Donut(parts.map { Arc(it.cents, colorOf(it.color)) }, modifier, thickness = 14.dp) {
        val top = parts.first()
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density)) {
            Column(Modifier.padding(horizontal = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(top.percent, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(
                    top.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** One line per part; a merged rest is one "N more sectors" line until [all] lists its members one by one. */
@Composable
private fun Legend(parts: List<DonutPart>, colorOf: (PartColor) -> Color, values: Values, all: Boolean, onAll: () -> Unit, modifier: Modifier) {
    val total = parts.sumOf { it.cents }
    val visible = { p: DonutPart -> shown(p.cents * 100.0 / total, parts.size) }
    val members = parts.flatMap { it.members }.filter(visible)
    Column(modifier) {
        for (p in parts) when {
            p.members.isEmpty() -> if (visible(p)) LegendLine(colorOf(p.color), p.shortLabel, values.of(p))
            members.isEmpty() -> {}
            all -> members.forEach { LegendLine(colorOf(it.color), it.shortLabel, values.of(it)) }
            else -> LegendLine(colorOf(p.color), "${members.size} more sectors", values.of(p))
        }
        if (members.isNotEmpty()) {
            val named = parts.count { it.color is PartColor.Palette && visible(it) } + members.size
            TextButton(onClick = onAll, contentPadding = PaddingValues(start = 18.dp, end = 8.dp)) {
                Text(if (all) "Show fewer" else "Show all $named")
                Icon(if (all) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
            }
        }
    }
}

/** A legend line on one line: the names are short enough for it, so the ellipsis is a last resort. */
@Composable
private fun LegendLine(color: Color, name: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
