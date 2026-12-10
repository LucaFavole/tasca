package app.tasca.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tasca.data.NetWorthPoint
import app.tasca.domain.Money
import app.tasca.domain.NetWorthDay
import app.tasca.domain.NetWorthLine
import app.tasca.domain.NetWorthRange
import app.tasca.domain.netWorthSeries
import app.tasca.domain.today
import app.tasca.ui.AmountsText
import app.tasca.ui.LocalAmountsHidden
import app.tasca.ui.components.CHART_MILLIS
import app.tasca.ui.components.SectionCard
import app.tasca.ui.components.chartColors
import app.tasca.ui.components.rememberHaptics
import app.tasca.ui.formatDate
import app.tasca.ui.money
import app.tasca.ui.motion
import app.tasca.ui.percent
import app.tasca.ui.signedMoney
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atTime
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The net worth over time, from the daily points: the [lines] that are on, over the [range] picked, up to today. A day
 * with no point carries the last one forward. A finger along the chart picks a day, and the figures above it are that
 * day's; lifting it goes back to today. With amounts hidden the lines stay, and no amount shows or is read aloud.
 * [allAccounts] says that Stats looks at one account, which the chart doesn't follow.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NetWorthCard(
    points: List<NetWorthPoint>,
    allAccounts: Boolean,
    lines: Set<NetWorthLine>,
    range: NetWorthRange,
    onToggle: (NetWorthLine) -> Unit,
    onRange: (NetWorthRange) -> Unit,
) {
    val haptics = rememberHaptics()
    val today = today()
    val offered = NetWorthRange.offered(points.firstOrNull()?.date, today)
    val shown = range.takeIf { it in offered } ?: NetWorthRange.ALL
    val days = remember(points, shown, today) { netWorthSeries(points, shown, today) }
    SectionCard(title = if (allAccounts) "Net worth, all accounts" else "Net worth") {
        if (days.isEmpty()) {
            Text(EMPTY, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@SectionCard
        }
        val colors = netWorthColors()
        if (offered.size > 1) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                offered.forEach { r ->
                    FilterChip(r == shown, {
                        if (r != shown) haptics.tick()
                        onRange(r)
                    }, label = { Text(r.label) })
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        val picked = remember(days) { mutableStateOf<Int?>(null) }
        val day = days[picked.value ?: days.lastIndex]
        Readout(day, lines, colors)
        Spacer(Modifier.height(12.dp))
        Chart(days, lines, colors, picked)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(axisDate(days.first().date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(axisDate(days.last().date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            NetWorthLine.entries.forEach { line ->
                val on = line in lines
                FilterChip(
                    on,
                    {
                        if (on && lines.size == 1) haptics.reject() else haptics.tick()
                        onToggle(line)
                    },
                    label = { Text(line.label) },
                    leadingIcon = { Dot(colors.getValue(line)) },
                )
            }
        }
    }
}

/** What the card says before the first point. */
internal const val EMPTY = "Tasca records your net worth once a day, the first time you open it. The chart starts with the first day recorded."

/** What each line is called on its chip and in the figures above the chart. */
internal val NetWorthLine.label: String
    get() = when (this) {
        NetWorthLine.NET_WORTH -> "Net worth"
        NetWorthLine.CASH -> "Cash"
        NetWorthLine.INVESTED -> "Invested"
        NetWorthLine.GAIN -> "Gain or loss"
    }

/** Each line's colour: the theme's own for the net worth, and the chart colours for its parts. */
@Composable
private fun netWorthColors(): Map<NetWorthLine, Color> {
    val chart = chartColors()
    return mapOf(
        NetWorthLine.NET_WORTH to MaterialTheme.colorScheme.primary,
        NetWorthLine.CASH to chart[1],
        NetWorthLine.INVESTED to chart[0],
        NetWorthLine.GAIN to chart[2],
    )
}

@Composable
private fun Dot(color: Color) = Box(Modifier.size(DOT_SIZE).background(color, CircleShape))

/** [day]'s date, then one row for each line that is on: its colour, its name and its amount. */
@Composable
private fun Readout(day: NetWorthDay, lines: Set<NetWorthLine>, colors: Map<NetWorthLine, Color>) {
    Text(longDate(day.date), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(4.dp))
    val on = NetWorthLine.entries.filter { it in lines }
    FigureRows(
        names = on.map<NetWorthLine, @Composable () -> Unit> { line ->
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(colors.getValue(line))
                    Spacer(Modifier.width(DOT_SPACE))
                    Text(line.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        amounts = on.map<NetWorthLine, @Composable () -> Unit> { line ->
            {
                val cents = line.cents(day.figures)
                AmountsText(
                    if (line == NetWorthLine.GAIN) signedMoney(cents) else money(cents),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                    autoSize = TextAutoSize.StepBased(maxFontSize = MaterialTheme.typography.titleMedium.fontSize),
                )
            }
        },
    )
}

/** The room a [Dot] and the space after it take, which an amount under its name is indented by. */
private val DOT_SPACE = 8.dp
private val DOT_SIZE = 10.dp

/**
 * Rows of a name and an amount. While every row's name and amount fit side by side, the amounts line up on the right;
 * when one row doesn't, as at large text, every amount goes under its name, so that all the rows look alike.
 */
@Composable
private fun FigureRows(names: List<@Composable () -> Unit>, amounts: List<@Composable () -> Unit>) {
    val contents = listOf<@Composable () -> Unit>({ names.forEach { it() } }, { amounts.forEach { it() } })
    Layout(contents, Modifier.fillMaxWidth()) { (nameParts, amountParts), constraints ->
        val width = constraints.maxWidth
        val gap = 12.dp.roundToPx()
        val between = 4.dp.roundToPx()
        val indent = (DOT_SIZE + DOT_SPACE).roundToPx()
        val side = nameParts.indices.all { i ->
            nameParts[i].maxIntrinsicWidth(Constraints.Infinity) + gap + amountParts[i].maxIntrinsicWidth(Constraints.Infinity) <= width
        }
        val placedNames = nameParts.map { it.measure(Constraints(maxWidth = width)) }
        val placedAmounts = amountParts.map { it.measure(Constraints(maxWidth = if (side) width else (width - indent).coerceAtLeast(0))) }
        val heights = placedNames.indices.map { i ->
            if (side) maxOf(placedNames[i].height, placedAmounts[i].height) else placedNames[i].height + placedAmounts[i].height
        }
        layout(width, heights.sum() + between * (heights.size - 1).coerceAtLeast(0)) {
            var y = 0
            heights.forEachIndexed { i, h ->
                val name = placedNames[i]
                val amount = placedAmounts[i]
                if (side) {
                    name.placeRelative(0, y + (h - name.height) / 2)
                    amount.placeRelative(width - amount.width, y + (h - amount.height) / 2)
                } else {
                    name.placeRelative(0, y)
                    amount.placeRelative(indent, y + name.height)
                }
                y += h + between
            }
        }
    }
}

/**
 * The lines of [days], on a scale that fits the [lines] that are on, drawn in from the left when the range or the
 * lines change. A drag picks the day under the finger into [picked], with a tick at each new day, and lifting the
 * finger lets it go; a tap picks a day, or lets it go when it is the one picked.
 */
@Composable
private fun Chart(days: List<NetWorthDay>, lines: Set<NetWorthLine>, colors: Map<NetWorthLine, Color>, picked: MutableState<Int?>) {
    val haptics = rememberHaptics()
    val hidden = LocalAmountsHidden.current
    val drawn = NetWorthLine.entries.filter { it in lines }
    val values = drawn.flatMap { line -> days.map { line.cents(it.figures) } }
    val low = values.min()
    val high = values.max()
    // The lines keep off a band at the top and at the bottom, where the highest and lowest amounts are written.
    val band = with(LocalDensity.current) { MaterialTheme.typography.labelSmall.lineHeight.toPx() }

    val reveal = remember { Animatable(0f) }
    val spec = motion<Float>(CHART_MILLIS)
    LaunchedEffect(days.first().date, days.size, lines) {
        reveal.snapTo(0f)
        reveal.animateTo(1f, spec)
    }

    var width by remember { mutableFloatStateOf(1f) }
    fun indexAt(x: Float) = if (days.size == 1) 0 else (x / width * (days.size - 1)).roundToInt().coerceIn(0, days.lastIndex)
    fun pick(x: Float) {
        val i = indexAt(x)
        if (i != picked.value) {
            haptics.tick()
            picked.value = i
        }
    }
    var dragX by remember { mutableFloatStateOf(0f) }
    val guide = MaterialTheme.colorScheme.outline
    val ring = MaterialTheme.colorScheme.surfaceContainer
    val description = netWorthDescription(days, hidden)

    Box(Modifier.fillMaxWidth().height(180.dp)) {
        Canvas(
            Modifier.fillMaxWidth().height(180.dp)
                .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
                .semantics { contentDescription = description }
                .draggable(
                    rememberDraggableState { dx -> dragX += dx; pick(dragX) },
                    Orientation.Horizontal,
                    onDragStarted = { start -> dragX = start.x; pick(start.x) },
                    onDragStopped = { picked.value = null },
                )
                .pointerInput(days) {
                    detectTapGestures { at ->
                        val i = indexAt(at.x)
                        haptics.tick()
                        picked.value = if (picked.value == i) null else i
                    }
                },
        ) {
            fun x(i: Int) = if (days.size == 1) size.width / 2 else size.width * i / days.lastIndex
            // A line that never moves sits halfway.
            fun y(cents: Long) = band + (size.height - 2 * band) * (1f - if (high == low) 0.5f else (cents - low).toFloat() / (high - low))
            clipRect(right = size.width * reveal.value) {
                // The net worth goes on top of its parts.
                for (line in drawn.reversed()) {
                    val path = Path()
                    days.forEachIndexed { i, d ->
                        val point = Offset(x(i), y(line.cents(d.figures)))
                        if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                    }
                    val thick = if (line == NetWorthLine.NET_WORTH) 3.dp else 2.dp
                    drawPath(path, colors.getValue(line), style = Stroke(thick.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            val at = picked.value ?: if (days.size == 1) 0 else null
            if (at != null) {
                if (picked.value != null) drawLine(guide, Offset(x(at), 0f), Offset(x(at), size.height), 1.dp.toPx())
                for (line in drawn) {
                    val center = Offset(x(at), y(line.cents(days[at].figures)))
                    drawCircle(ring, 6.dp.toPx(), center)
                    drawCircle(colors.getValue(line), 4.dp.toPx(), center)
                }
            }
        }
        if (!hidden) {
            val label = MaterialTheme.typography.labelSmall
            val grey = MaterialTheme.colorScheme.onSurfaceVariant
            Text(Money.format(high, compact = true), Modifier.align(Alignment.TopStart), style = label, color = grey)
            Text(Money.format(low, compact = true), Modifier.align(Alignment.BottomStart), style = label, color = grey)
        }
    }
}

private fun longDate(date: LocalDate) = formatDate(date.atTime(0, 0), "d MMM yyyy")

private fun axisDate(date: LocalDate) = formatDate(date.atTime(0, 0), "MMM yyyy")

/**
 * What a screen reader hears for the chart: its first and last day and how the net worth moved between them. With
 * [hidden] amounts, only the direction and the percent.
 */
internal fun netWorthDescription(days: List<NetWorthDay>, hidden: Boolean): String {
    val first = days.first().figures.netWorthCents
    val last = days.last().figures.netWorthCents
    val pct = if (first > 0 && last != first) " " + percent(abs(last - first) * 100.0 / first) else ""
    val move = when {
        last > first -> "up$pct"
        last < first -> "down$pct"
        else -> "unchanged"
    }
    val span = "Net worth from ${longDate(days.first().date)} to ${longDate(days.last().date)}"
    return if (hidden) "$span, $move" else "$span, from ${Money.format(first)} to ${Money.format(last)}, $move"
}
