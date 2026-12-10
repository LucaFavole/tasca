package app.tasca.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.tasca.data.NetWorthPoint
import app.tasca.domain.Money
import app.tasca.domain.NetWorthDay
import app.tasca.domain.NetWorthLine
import app.tasca.domain.NetWorthRange
import app.tasca.domain.chartScale
import app.tasca.domain.netWorthSeries
import app.tasca.domain.today
import app.tasca.ui.AmountsText
import app.tasca.ui.LocalAmountsHidden
import app.tasca.ui.amountText
import app.tasca.ui.components.eased
import app.tasca.ui.components.SectionCard
import app.tasca.ui.components.rememberHaptics
import app.tasca.ui.formatDate
import app.tasca.ui.money
import app.tasca.ui.percent
import app.tasca.ui.signedAmountText
import app.tasca.ui.signedMoney
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The net worth over time, from the daily points: the [lines] that are on, over the [range] picked, up to today. A day
 * with no point carries the last one forward. A finger along the chart picks a day, and the figures above it are that
 * day's; lifting it goes back to today. With amounts hidden the lines stay, and no amount shows or is read aloud.
 * [accountPicked] says that Stats looks at one account, which the chart doesn't follow.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NetWorthCard(
    points: List<NetWorthPoint>,
    accountPicked: Boolean,
    lines: Set<NetWorthLine>,
    range: NetWorthRange,
    onToggle: (NetWorthLine) -> Unit,
    onRange: (NetWorthRange) -> Unit,
) {
    val haptics = rememberHaptics()
    val today = today()
    // Every day recorded: a range is a window on it, so that a new range eases there instead of starting over.
    val all = remember(points, today) { netWorthSeries(points, NetWorthRange.ALL, today) }
    SectionCard(title = if (accountPicked) "Net worth, all accounts" else "Net worth") {
        if (all.isEmpty()) {
            Text(EMPTY, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@SectionCard
        }
        val scheme = MaterialTheme.colorScheme
        val colors = remember(scheme) { netWorthLineColors(scheme) }
        val hidden = LocalAmountsHidden.current
        // Before the first point when the range is longer than the points: the line starts partway across.
        val start = all.first().date.daysUntil(range.windowStart(today, all.first().date))
        val window = remember(all, start, lines, hidden) { Window(all, start, lines, hidden) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            NetWorthRange.entries.forEach { r ->
                FilterChip(r == range, {
                    if (r != range) haptics.tick()
                    onRange(r)
                }, label = { Text(r.label) })
            }
        }
        Spacer(Modifier.height(8.dp))
        // Read only where it shows, so that a finger along the chart redraws the figures and the chart, and nothing else.
        val picked = remember(all, start) { mutableStateOf<Int?>(null) }
        Readout(window, picked, colors)
        Spacer(Modifier.height(12.dp))
        Chart(window, colors, picked)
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

/**
 * The days of [all] from [start] on, with the [lines] that are on: what the readout, the chart and the dates under it
 * show. [start] counts from the first point and is below zero when the range begins before it; [days] are the ones
 * with a point or after one. What depends on the days alone is worked out once here, not at each new day a finger picks.
 */
private class Window(val all: List<NetWorthDay>, val start: Int, val lines: Set<NetWorthLine>, val hidden: Boolean) {
    val end = all.lastIndex
    val days = all.subList(start.coerceAtLeast(0), all.size)
    /** The range's first day, which comes before the first point when the range is the longer. */
    val firstDate: LocalDate = all.first().date.plus(start, DateTimeUnit.DAY)
    val drawn = NetWorthLine.entries.filter { it in lines }

    /** The lowest and highest amount of the lines that are on, without a list of every amount. */
    private val bounds: Pair<Long, Long> = run {
        var low = Long.MAX_VALUE
        var high = Long.MIN_VALUE
        for (d in days) for (line in drawn) {
            val v = line.cents(d.figures)
            if (v < low) low = v
            if (v > high) high = v
        }
        low to high
    }
    val scale = chartScale(bounds.first, bounds.second)
    val labels = if (hidden) emptyList() else scale.ticks.map { Money.format(it, compact = true) }
    /** Whether the gain is on and goes from a loss to a gain or back, which a zero line shows. */
    val gainCrossesZero = NetWorthLine.GAIN in lines && days.any { it.figures.gainCents < 0 } && days.any { it.figures.gainCents > 0 }
    val description = netWorthDescription(days, lines, hidden)
}

/**
 * Each line's colour in [scheme]: the theme's own for the net worth, and for its parts the chart colours, darker on a
 * light card so that every line stands out from it by at least 3 to 1. A part whose colour is close to another line's
 * in this theme takes the next one that isn't, so that the four lines can always be told apart.
 */
internal fun netWorthLineColors(scheme: ColorScheme): Map<NetWorthLine, Color> {
    val dark = scheme.surfaceContainer.luminance() < 0.5f
    val choices = if (dark) DarkLineColors else LightLineColors
    val taken = mutableListOf<Float>()
    hueOf(scheme.primary)?.let(taken::add)
    val parts = listOf(NetWorthLine.CASH to 0, NetWorthLine.INVESTED to 1, NetWorthLine.GAIN to 2).associate { (line, first) ->
        val color = (choices.drop(first) + choices.take(first)).firstOrNull { c -> taken.none { hueDistance(it, hueOf(c)!!) < MIN_HUE_APART } }
            ?: choices[first]
        taken += hueOf(color)!!
        line to color
    }
    return mapOf(NetWorthLine.NET_WORTH to scheme.primary) + parts
}

/** The chart colours a part can take, in the order they are tried: orange, blue, teal, then violet, pink and amber. */
private val LightLineColors = listOf(0xFFC4510F, 0xFF1F6FCC, 0xFF00806A, 0xFF6A4CE2, 0xFFB83280, 0xFF8F6200).map { Color(it) }
private val DarkLineColors = listOf(0xFFE76624, 0xFF338CED, 0xFF00A888, 0xFF9887EF, 0xFFE24D8B, 0xFFD28E05).map { Color(it) }

/** How far apart two lines' hues must be, in degrees, to be told apart at a glance. */
internal const val MIN_HUE_APART = 40f

/** [color]'s hue in degrees, or null for a grey, which has none to clash with. */
internal fun hueOf(color: Color): Float? {
    val high = max(color.red, max(color.green, color.blue))
    val low = min(color.red, min(color.green, color.blue))
    val chroma = high - low
    if (high == 0f || chroma / high < 0.2f) return null
    val h = when (high) {
        color.red -> ((color.green - color.blue) / chroma).mod(6f)
        color.green -> (color.blue - color.red) / chroma + 2f
        else -> (color.red - color.green) / chroma + 4f
    }
    return h * 60f
}

internal fun hueDistance(a: Float, b: Float): Float = abs(a - b).let { min(it, 360f - it) }

@Composable
private fun Dot(color: Color) = Box(Modifier.size(DOT_SIZE).background(color, CircleShape))

private val DOT_SIZE = 10.dp
/** The room after a [Dot]; an amount under its name is indented by both. */
private val DOT_SPACE = 8.dp

/**
 * The picked day's date, or today's, then one row for each line that is on: its colour, its name and its amount.
 * Whether the amounts sit beside their names or under them is decided for the widest amount of the window, so that
 * the card keeps its height while a finger runs along the chart.
 */
@Composable
private fun Readout(window: Window, picked: State<Int?>, colors: Map<NetWorthLine, Color>) {
    val style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
    val measurer = rememberTextMeasurer()
    val widest = remember(window.days, window.lines, window.hidden, style) {
        window.drawn.map { line ->
            // The widest amount is the lowest or the highest one; only those two are written out.
            var low = Long.MAX_VALUE
            var high = Long.MIN_VALUE
            for (d in window.days) line.cents(d.figures).let { if (it < low) low = it; if (it > high) high = it }
            listOf(low, high).maxOf { measurer.measure(amountOf(line, it, window.hidden), style).size.width }
        }
    }
    val day = window.all[picked.value ?: window.end]
    Text(longDate(day.date), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(4.dp))
    FigureRows(
        names = window.drawn.map<NetWorthLine, @Composable () -> Unit> { line ->
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(colors.getValue(line))
                    Spacer(Modifier.width(DOT_SPACE))
                    Text(line.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        amounts = window.drawn.map<NetWorthLine, @Composable () -> Unit> { line ->
            {
                val cents = line.cents(day.figures)
                AmountsText(
                    if (line == NetWorthLine.GAIN) signedMoney(cents) else money(cents),
                    style = style, maxLines = 1, softWrap = false,
                    autoSize = TextAutoSize.StepBased(maxFontSize = style.fontSize),
                )
            }
        },
        widest = widest,
    )
}

/** [cents] of [line] as its row writes it, hidden or not. */
private fun amountOf(line: NetWorthLine, cents: Long, hidden: Boolean): String =
    if (line == NetWorthLine.GAIN) signedAmountText(cents, hidden) else amountText(cents, hidden)

/**
 * Rows of a name and an amount. While every row's name and its [widest] amount fit side by side, the amounts line up
 * on the right; when one row doesn't, as at large text, every amount goes under its name, so that all the rows look
 * alike.
 */
@Composable
private fun FigureRows(names: List<@Composable () -> Unit>, amounts: List<@Composable () -> Unit>, widest: List<Int>) {
    val contents = listOf<@Composable () -> Unit>({ names.forEach { it() } }, { amounts.forEach { it() } })
    Layout(contents, Modifier.fillMaxWidth()) { (nameParts, amountParts), constraints ->
        val width = constraints.maxWidth
        val gap = 12.dp.roundToPx()
        val between = 4.dp.roundToPx()
        val indent = (DOT_SIZE + DOT_SPACE).roundToPx()
        val side = nameParts.indices.all { i ->
            nameParts[i].maxIntrinsicWidth(Constraints.Infinity) + gap + maxOf(widest[i], amountParts[i].maxIntrinsicWidth(Constraints.Infinity)) <= width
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
 * What the chart shows at a moment: the first day of its window, its scale, the room its amounts take on the right
 * and how visible each line is. A new range, a line turned on or off, or a new scale eases from one to the next as
 * Stats' bars and donut do; while the phone reduces motion it changes at once.
 */
private data class View(val start: Float, val low: Float, val high: Float, val gutter: Float, val alpha: List<Float>)

private fun mix(from: View, to: View, t: Float): View {
    fun lerp(a: Float, b: Float) = a + (b - a) * t
    return View(
        lerp(from.start, to.start), lerp(from.low, to.low), lerp(from.high, to.high), lerp(from.gutter, to.gutter),
        from.alpha.zip(to.alpha, ::lerp),
    )
}

/**
 * The [window]'s lines on a scale that hugs the lines that are on, with round amounts on grid lines on the right. The
 * net worth is the thicker line, over a light tint while it is the only one, with a dot on today; a zero line shows when the gain goes from a loss
 * to a gain. A drag picks the day under the finger into [picked], with a light tick at each new month, and lifting
 * the finger lets it go; a tap picks a day, or lets it go when it is the one picked.
 */
@Composable
private fun Chart(window: Window, colors: Map<NetWorthLine, Color>, picked: MutableState<Int?>) {
    val haptics = rememberHaptics()
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val gap = with(LocalDensity.current) { 8.dp.toPx() }
    val gutter = remember(window.labels, labelStyle) {
        if (window.labels.isEmpty()) 0f else window.labels.maxOf { measurer.measure(it, labelStyle).size.width } + gap
    }
    val target = View(
        window.start.toFloat(), window.scale.low.toFloat(), window.scale.high.toFloat(), gutter,
        NetWorthLine.entries.map { if (it in window.lines) 1f else 0f },
    )
    val view = eased(target, ::mix)

    var width by remember { mutableFloatStateOf(1f) }
    val plot = (width - gutter).coerceAtLeast(1f)
    val span = window.end - window.start
    // Before the first point there is no day to pick: the finger picks the first one.
    fun indexAt(x: Float) = (window.start + if (span == 0) 0 else (x.coerceIn(0f, plot) / plot * span).roundToInt()).coerceAtLeast(0)
    /** Picks the day under [x]; while dragging, a tick marks each new month the finger reaches. */
    fun pick(x: Float, dragging: Boolean) {
        val i = indexAt(x)
        val before = picked.value
        if (i == before) return
        if (dragging && before != null && window.all[i].date.yearMonth != window.all[before].date.yearMonth) haptics.tick()
        picked.value = i
    }

    val grid = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val zero = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    val guide = MaterialTheme.colorScheme.outline
    val ring = MaterialTheme.colorScheme.surfaceContainer
    Box(
        Modifier.fillMaxWidth().height(CHART_HEIGHT)
            .onSizeChanged { width = it.width.toFloat() }
            .semantics { contentDescription = window.description }
            // Only a sideways drag picks days, from where the finger is; an up or down one still scrolls Stats.
            .pointerInput(window.all, window.start, plot) {
                detectHorizontalDragGestures(
                    onDragStart = { at -> pick(at.x, dragging = false) },
                    onDragEnd = { picked.value = null },
                    onDragCancel = { picked.value = null },
                    onHorizontalDrag = { change, _ -> pick(change.position.x, dragging = true) },
                )
            }
            .pointerInput(window.all, window.start, plot) {
                detectTapGestures { at ->
                    val i = indexAt(at.x)
                    haptics.tick()
                    picked.value = if (picked.value == i) null else i
                }
            }
            .drawWithCache {
                // Rebuilt only when the size or the eased view changes; a picked day is drawn on top without it.
                val v = view()
                val plotWidth = (size.width - v.gutter).coerceAtLeast(1f)
                val inset = if (window.labels.isEmpty()) 6.dp.toPx() else measurer.measure("0", labelStyle).size.height / 2f + 2.dp.toPx()
                val days = window.all
                val first = v.start
                val run = (window.end - first).coerceAtLeast(0.001f)
                fun x(i: Int) = if (window.end == window.start) plotWidth else (i - first) / run * plotWidth
                fun y(cents: Long) = inset + (size.height - 2 * inset) * (1f - (cents - v.low) / (v.high - v.low))
                val shown = drawnIndices(floor(first).toInt().coerceAtLeast(0), window.end, plotWidth.roundToInt())
                val paths = NetWorthLine.entries.associateWith { line ->
                    Path().apply {
                        shown.forEachIndexed { k, i ->
                            val px = x(i)
                            val py = y(line.cents(days[i].figures))
                            if (k == 0) moveTo(px, py) else lineTo(px, py)
                        }
                    }
                }
                val tint = Path().apply {
                    addPath(paths.getValue(NetWorthLine.NET_WORTH))
                    lineTo(x(window.end), size.height - inset)
                    lineTo(x(shown.first()), size.height - inset)
                    close()
                }
                val texts = window.labels.map { measurer.measure(it, labelStyle) }
                onDrawBehind {
                    window.scale.ticks.forEachIndexed { i, tick ->
                        val at = y(tick)
                        drawLine(grid, Offset(0f, at), Offset(plotWidth, at), 1.dp.toPx())
                        texts.getOrNull(i)?.let { drawText(it, topLeft = Offset(size.width - it.size.width, at - it.size.height / 2f)) }
                    }
                    if (window.gainCrossesZero) drawLine(zero, Offset(0f, y(0)), Offset(plotWidth, y(0)), 1.dp.toPx())
                    clipRect(right = plotWidth) {
                        // The tint only while the net worth is the one line, so it never covers the others; it fades as they come.
                        val netWorth = colors.getValue(NetWorthLine.NET_WORTH)
                        val others = NetWorthLine.entries.filter { it != NetWorthLine.NET_WORTH }.maxOf { v.alpha[it.ordinal] }
                        val tintAlpha = TINT * v.alpha[NetWorthLine.NET_WORTH.ordinal] * (1f - others)
                        if (tintAlpha > 0f && window.end > window.start) drawPath(tint, netWorth.copy(alpha = tintAlpha))
                        // The net worth goes over its parts.
                        for (line in NetWorthLine.entries.reversed()) {
                            val alpha = v.alpha[line.ordinal]
                            if (alpha <= 0f) continue
                            val thick = if (line == NetWorthLine.NET_WORTH) 3.dp else 1.75.dp
                            drawPath(paths.getValue(line), colors.getValue(line).copy(alpha = alpha), style = Stroke(thick.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    }
                    fun dot(i: Int, line: NetWorthLine, radius: Float) {
                        val center = Offset(x(i), y(line.cents(days[i].figures)))
                        drawCircle(ring, radius + 2.dp.toPx(), center)
                        drawCircle(colors.getValue(line), radius, center)
                    }
                    val at = picked.value
                    if (at != null) {
                        drawLine(guide, Offset(x(at), 0f), Offset(x(at), size.height), 1.dp.toPx())
                        window.drawn.forEach { dot(at, it, 4.dp.toPx()) }
                    } else if (NetWorthLine.NET_WORTH in window.lines) {
                        dot(window.end, NetWorthLine.NET_WORTH, 3.5.dp.toPx())
                    }
                }
            },
    )
    AxisDates(window, gutter)
}

private val CHART_HEIGHT = 180.dp
/** How strong the tint under the net worth line is: light, like a picked month behind Stats' bars. */
private const val TINT = 0.12f

/**
 * The days from [from] to [to] that a line [buckets] pixels wide draws: all of them while they fit, else the last day
 * of each pixel's share, so that a step a day with no point carried forward stays where it was. Always the first
 * and the last day.
 */
internal fun drawnIndices(from: Int, to: Int, buckets: Int): List<Int> {
    val count = to - from + 1
    if (count <= 0) return emptyList()
    if (count <= buckets.coerceAtLeast(1)) return (from..to).toList()
    val out = ArrayList<Int>(buckets + 1)
    out += from
    for (b in 0 until buckets) {
        val last = from + ((b + 1L) * count / buckets).toInt() - 1
        if (last > out.last()) out += last
    }
    return out
}

/**
 * The dates under the chart. A window of two years or less shows its first and last date, with a light year at a new
 * year between them when it fits. A longer one shows only the years, at their first day, every one, two, five or more
 * years, the smallest step that keeps them [LABEL_GAP] apart at this width and text size: evenly spaced, so that no
 * year goes missing in the middle. The exact day is in the figures above the chart. [gutter] is the room the grid's
 * amounts take on the right, which the dates keep out of.
 */
@Composable
private fun AxisDates(window: Window, gutter: Float) {
    val first = window.firstDate
    val last = window.days.last().date
    val long = first.daysUntil(last) > YEARS_ONLY_DAYS
    val years = (first.year..last.year).map { LocalDate(it, 1, 1) }.filter { it > first && it <= last }
    val style = MaterialTheme.typography.labelSmall
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    Layout(
        content = {
            if (!long) {
                Text(axisDate(first), style = style, color = grey, maxLines = 1)
                Text(axisDate(last), style = style, color = grey, maxLines = 1)
            }
            years.forEach { Text(it.year.toString(), style = style, color = if (long) grey else grey.copy(alpha = 0.7f), maxLines = 1) }
        },
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    ) { parts, constraints ->
        val width = constraints.maxWidth
        val plot = (width - gutter).roundToInt().coerceAtLeast(1)
        val gap = LABEL_GAP.roundToPx()
        val placed = parts.map { it.measure(Constraints()) }
        val days = first.daysUntil(last).coerceAtLeast(1)
        val centres = years.map { plot.toFloat() * first.daysUntil(it) / days }
        val height = placed.maxOfOrNull { it.height } ?: 0
        if (long) {
            val lefts = yearLabels(years.map { it.year }, centres, placed.maxOfOrNull { it.width } ?: 0, plot, gap)
            layout(width, height) { placed.forEachIndexed { i, p -> lefts[i]?.let { p.placeRelative(it, 0) } } }
        } else {
            val start = placed[0]
            val end = placed[1]
            val endX = (plot - end.width).coerceAtLeast(start.width + gap)
            val yearParts = placed.drop(2)
            val yearX = fitLabels(start.width, endX, centres, yearParts.map { it.width }, gap)
            layout(width, height) {
                start.placeRelative(0, 0)
                if (endX + end.width <= width) end.placeRelative(endX, 0)
                yearParts.forEachIndexed { i, p -> yearX[i]?.let { p.placeRelative(it, 0) } }
            }
        }
    }
}

/** The least room between two labels under the chart, so that each reads on its own. */
private val LABEL_GAP = 12.dp

/** Longer than this, the dates under the chart are years alone. */
private const val YEARS_ONLY_DAYS = 2 * 366

/** The steps, in years, the year labels under a long window can take: the smallest that leaves room is used. */
private val YEAR_STEPS = listOf(1, 2, 5, 10, 20, 50, 100)

/**
 * Where the [years] under a long window go, each label [width] wide and centred at its year's first day in [centres],
 * on a chart [plot] wide: their left edges, or null for a year left out. Only the years that are multiples of a step
 * show, the smallest step that keeps every two of them at least [gap] apart, so they stay evenly spaced. A label is
 * moved in to keep inside the chart, or left out at the end when that would bring it too close to the next one. When
 * no year in the window is a multiple of the step, the last year shows alone.
 */
internal fun yearLabels(years: List<Int>, centres: List<Float>, width: Int, plot: Int, gap: Int): List<Int?> {
    if (years.isEmpty()) return emptyList()
    val perYear = if (years.size > 1) (centres.last() - centres.first()) / (years.last() - years.first()) else plot.toFloat()
    val step = YEAR_STEPS.firstOrNull { it * perYear >= width + gap } ?: YEAR_STEPS.last()
    val lefts: MutableList<Int?> = years.indices.map { i ->
        if (years[i] % step != 0) null else (centres[i] - width / 2f).roundToInt().coerceIn(0, (plot - width).coerceAtLeast(0))
    }.toMutableList()
    // Moved in at an edge, a label may come too close to its neighbour: then the edge one goes.
    val shown = lefts.indices.filter { lefts[it] != null }
    if (shown.size > 1) {
        val (a, b) = shown[0] to shown[1]
        if (lefts[b]!! - (lefts[a]!! + width) < gap) lefts[a] = null
        val (c, d) = shown[shown.size - 2] to shown.last()
        if (lefts[c] != null && lefts[d]!! - (lefts[c]!! + width) < gap) lefts[d] = null
    }
    // A step no year in the window is a multiple of: the last year alone, so the dates are never blank.
    if (lefts.all { it == null }) lefts[years.lastIndex] = (centres.last() - width / 2f).roundToInt().coerceIn(0, (plot - width).coerceAtLeast(0))
    return lefts
}

/**
 * Where the labels centred at [centres], [widths] wide, go between a first label ending at [from] and a last one
 * starting at [to]: their left edges, in order, or null for a label left out because it would overlap the one before
 * it or the last one, which [gap] keeps apart.
 */
internal fun fitLabels(from: Int, to: Int, centres: List<Float>, widths: List<Int>, gap: Int): List<Int?> {
    var reach = from + gap
    return centres.indices.map { i ->
        val x = (centres[i] - widths[i] / 2f).roundToInt()
        if (x >= reach && x + widths[i] + gap <= to) x.also { reach = x + widths[i] + gap } else null
    }
}

private fun longDate(date: LocalDate) = formatDate(date.atTime(0, 0), "d MMM yyyy")

private fun axisDate(date: LocalDate) = formatDate(date.atTime(0, 0), "MMM yyyy")

/**
 * What a screen reader hears for the chart: its first and last day, then how each of the [lines] that are on moved
 * between them. With [hidden] amounts, only the direction and the percent.
 */
internal fun netWorthDescription(days: List<NetWorthDay>, lines: Set<NetWorthLine>, hidden: Boolean): String {
    val parts = NetWorthLine.entries.filter { it in lines }.map { line ->
        val first = line.cents(days.first().figures)
        val last = line.cents(days.last().figures)
        val pct = if (first > 0 && last != first) " " + percent(abs(last - first) * 100.0 / first) else ""
        val move = when {
            last > first -> "up$pct"
            last < first -> "down$pct"
            else -> "unchanged"
        }
        if (hidden) "${line.label} $move" else "${line.label} from ${Money.format(first)} to ${Money.format(last)}, $move"
    }
    return "Net worth chart from ${longDate(days.first().date)} to ${longDate(days.last().date)}. " + parts.joinToString(". ")
}
