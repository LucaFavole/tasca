package app.tasca.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import app.tasca.data.Fund
import app.tasca.data.Holding
import app.tasca.data.Quote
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
 * keep seven in colour; the rest is one grey arc, listed one by one after Show all. Tapping a legend line opens what
 * that part is made of; tapping the donut shows it large with every part named.
 */
@Composable
internal fun ChartCard(
    chart: BreakdownChart,
    b: Breakdown,
    values: Values,
    holdings: List<Holding>,
    quotes: Map<String, Quote>,
    funds: List<Fund>,
    onEdit: (Long) -> Unit,
    askedLarge: Boolean = false,
    onLargeShown: () -> Unit = {},
) {
    val parts = chart.parts(b, sectors = 7)
    if (parts.isEmpty()) return
    val colorOf = partColors()
    var all by rememberSaveable { mutableStateOf(false) }
    var open by remember { mutableStateOf<DonutPart?>(null) }
    var large by remember { mutableStateOf(false) }
    LaunchedEffect(askedLarge) {
        if (askedLarge) {
            large = true
            onLargeShown()
        }
    }
    val enlarge = Modifier.clip(CircleShape).clickable(onClickLabel = "Show larger") { large = true }
    SectionCard(title = chart.title) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth / LocalDensity.current.fontScale < 260.dp) {
                Column {
                    ChartDonut(parts, colorOf, Modifier.align(Alignment.CenterHorizontally).size(160.dp).then(enlarge))
                    Spacer(Modifier.height(12.dp))
                    Legend(parts, colorOf, values, all, { all = !all }, { open = it }, Modifier.fillMaxWidth())
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ChartDonut(parts, colorOf, Modifier.weight(0.34f).aspectRatio(1f).then(enlarge))
                    Spacer(Modifier.width(12.dp))
                    Legend(parts, colorOf, values, all, { all = !all }, { open = it }, Modifier.weight(0.66f))
                }
            }
        }
    }
    open?.let { part ->
        val detail = remember(part, holdings, quotes, funds) { chart.detail(part.label, holdings, quotes, funds) }
        SliceSheet(part, detail, values, holdings, onEdit) { open = null }
    }
    if (large) LargeChart(chart.title, parts, colorOf, values) { large = false }
}

/** The donut of a card at nearly the screen's width, over every part by its full name, a merged rest one by one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LargeChart(title: String, parts: List<DonutPart>, colorOf: (PartColor) -> Color, values: Values, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(16.dp))
            Donut(
                parts.map { Arc(it.cents, colorOf(it.color)) },
                Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(0.8f).aspectRatio(1f), thickness = 30.dp,
            ) {
                val top = parts.first()
                Column(Modifier.padding(horizontal = 44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(top.percent, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(
                        top.label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            val total = parts.sumOf { it.cents }
            val named = parts.flatMap { it.members.ifEmpty { listOf(it) } }
            for (p in named) if (shown(p.cents * 100.0 / total, named.size)) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(colorOf(p.color)))
                    Text(p.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(values.of(p), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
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

/**
 * One line per part, each opening its part's details; a merged rest is one "N more sectors" line, which lists its
 * members one by one, as Show all does.
 */
@Composable
private fun Legend(
    parts: List<DonutPart>,
    colorOf: (PartColor) -> Color,
    values: Values,
    all: Boolean,
    onAll: () -> Unit,
    onOpen: (DonutPart) -> Unit,
    modifier: Modifier,
) {
    val total = parts.sumOf { it.cents }
    val visible = { p: DonutPart -> shown(p.cents * 100.0 / total, parts.size) }
    val members = parts.flatMap { it.members }.filter(visible)
    val line: @Composable (DonutPart) -> Unit = { p -> LegendLine(colorOf(p.color), p.shortLabel, values.of(p), "Show details") { onOpen(p) } }
    Column(modifier) {
        for (p in parts) when {
            p.members.isEmpty() -> if (visible(p)) line(p)
            members.isEmpty() -> {}
            all -> members.forEach { line(it) }
            else -> LegendLine(colorOf(p.color), "${members.size} more sectors", values.of(p), "Show all sectors", onAll)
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

/** A legend line on one line, the names being short enough for it, so the ellipsis is a last resort; all of it is the touch target. Kept low, since the owner wants the lines close together. */
@Composable
private fun LegendLine(color: Color, name: String, value: String, onClickLabel: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 26.dp).clip(MaterialTheme.shapes.small)
            .clickable(onClickLabel = onClickLabel, onClick = onClick).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
