package app.tasca.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.tasca.data.TxnKind
import app.tasca.data.TxnRow
import app.tasca.ui.MoneyText
import app.tasca.domain.Money
import app.tasca.ui.AmountsText
import app.tasca.ui.money
import kotlin.jvm.JvmName
import app.tasca.ui.AppIcons
import app.tasca.ui.Illustration
import app.tasca.ui.IllustrationImage
import app.tasca.ui.theme.LocalMoneyColors

@Composable
fun IconBubble(icon: String?, color: Color, size: Dp = 40.dp, selected: Boolean = false) {
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(if (selected) color else color.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(AppIcons[icon], null, tint = if (selected) Color.White else color, modifier = Modifier.size(size * 0.55f))
    }
}

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 1.dp,
    ) {
        Column(Modifier.padding(16.dp)) {
            if (title != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    action?.invoke()
                }
                Spacer(Modifier.height(8.dp))
            }
            content()
        }
    }
}

/**
 * A pair of figures after an optional [lead], such as an account's name, laid out so that at the phone's large text
 * sizes no word of either breaks across lines:
 * - [first], [separator] and [second] on one line when they fit beside [lead]'s longest word;
 * - else [first] above [second], aligned to [stackedAlignment], without the separator;
 * - and when even that leaves [lead] less than its longest word, [lead] on a line of its own above the figures.
 *
 * [lead] takes the width the figures leave, and the figures sit at the end. Each slot emits at most one layout node,
 * [first] exactly one. The separator is only drawn: a screen reader skips it.
 */
@Composable
fun SideBySideOrStacked(
    first: @Composable () -> Unit,
    separator: @Composable () -> Unit,
    second: @Composable () -> Unit,
    stackedAlignment: Alignment.Horizontal,
    modifier: Modifier = Modifier,
    lead: @Composable () -> Unit = {},
) = Layout(
    listOf(lead, first, { Box(Modifier.clearAndSetSemantics {}) { separator() } }, second), modifier,
) { (leads, firsts, separators, seconds), constraints ->
    val name = leads.singleOrNull()
    val start = firsts.single()
    val end = seconds.singleOrNull()
    val height = constraints.maxHeight
    val room = constraints.maxWidth - (name?.minIntrinsicWidth(height) ?: 0)
    val inLine = listOfNotNull(start, separators.single(), end).sumOf { it.maxIntrinsicWidth(height) } <= room
    val loose = constraints.copy(minWidth = 0, minHeight = 0)
    val figures = (if (inLine) listOfNotNull(start, separators.single(), end) else listOfNotNull(start, end)).map { it.measure(loose) }
    val figuresWidth = if (inLine) figures.sumOf { it.width } else figures.maxOf { it.width }
    val figuresHeight = if (inLine) figures.maxOf { it.height } else figures.sumOf { it.height }
    val nameAbove = figuresWidth > room
    val named = name?.measure(loose.copy(maxWidth = if (nameAbove) constraints.maxWidth else constraints.maxWidth - figuresWidth))
    val width = if (name == null) figuresWidth.coerceIn(constraints.minWidth, constraints.maxWidth) else constraints.maxWidth
    val nameHeight = named?.height ?: 0
    val totalHeight = (if (nameAbove) nameHeight + figuresHeight else maxOf(nameHeight, figuresHeight)).coerceAtLeast(constraints.minHeight)
    // Worked out left to right; placeRelative mirrors it all for a right-to-left language.
    layout(width, totalHeight) {
        val figuresTop = if (nameAbove) nameHeight else (totalHeight - figuresHeight) / 2
        named?.placeRelative(0, if (nameAbove) 0 else (totalHeight - nameHeight) / 2)
        var x = width - figuresWidth
        var y = figuresTop
        figures.forEach {
            if (inLine) {
                it.placeRelative(x, figuresTop + (figuresHeight - it.height) / 2)
                x += it.width
            } else {
                it.placeRelative(width - figuresWidth + stackedAlignment.align(it.width, figuresWidth, LayoutDirection.Ltr), y)
                y += it.height
            }
        }
    }
}

/**
 * [cents] in [style], bold and on one line. It is hidden with the other amounts unless [alwaysShown]. A long amount or the phone's large text makes it smaller instead of
 * breaking it over two lines, where a balance is easy to misread. Only where even the smallest size is too wide, such as
 * a narrow split screen, is its end cut off. When the amount changes, the digits that differ roll to their new value.
 */
@Composable
fun Amount(cents: Long, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified, alwaysShown: Boolean = false) {
    val text = if (alwaysShown) Money.format(cents) else money(cents)
    AmountsText(
        text, modifier, color = color, fontWeight = FontWeight.Bold,
        maxLines = 1, softWrap = false,
        // The line shrinks with the text, so a smaller amount doesn't sit in a gap.
        style = style.copy(lineHeight = 1.25.em),
        autoSize = TextAutoSize.StepBased(maxFontSize = style.fontSize),
        rolls = cents,
    )
}

@Composable
fun kindColor(kind: TxnKind): Color = when (kind) {
    TxnKind.EXPENSE -> LocalMoneyColors.current.expense
    TxnKind.INCOME -> LocalMoneyColors.current.income
    TxnKind.TRANSFER -> LocalMoneyColors.current.transfer
}

@Composable
fun TxnItem(row: TxnRow, perspectiveAccountId: Long? = null, onClick: () -> Unit) {
    val transfer = row.kind == TxnKind.TRANSFER
    val color = if (transfer) LocalMoneyColors.current.transfer else Color(row.categoryColor ?: 0xFF888888.toInt())
    val sign = when {
        row.kind == TxnKind.INCOME -> "+"
        row.kind == TxnKind.EXPENSE -> "−"
        perspectiveAccountId == row.toAccountId -> "+"
        perspectiveAccountId == row.accountId -> "−"
        else -> ""
    }
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (transfer) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.SwapHoriz, null, tint = color)
            }
        } else IconBubble(row.categoryIcon, color)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (transfer) "${row.accountName} → ${row.toAccountName}" else row.categoryName.orEmpty(),
                    style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (row.recurringId != null) {
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Outlined.Repeat, "Recurring", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val sub = listOfNotNull(row.note.ifBlank { null }, if (transfer) null else row.accountName).joinToString(" · ")
            if (sub.isNotEmpty()) {
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        // A single transaction always shows its amount, even while totals and balances are hidden.
        Text(
            sign + Money.format(row.amountCents),
            style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
            color = if (transfer) MaterialTheme.colorScheme.onSurface else kindColor(row.kind),
        )
    }
}

/** One part of a [Donut]. [key] tells which part of the ring it was before a change, such as a category's id; without one it is its place in the list. */
data class Slice(val value: Long, val color: Color, val key: Any? = null)

/**
 * A ring of [slices] around [center]. When the slices change, each one grows or shrinks to its new share instead of
 * jumping there, a new one opens from nothing and one that is gone closes. Slices whose order changed take their new
 * places at once and then change size.
 */
@Composable
fun Donut(slices: List<Slice>, modifier: Modifier = Modifier, thickness: Dp = 22.dp, center: @Composable () -> Unit) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val shares = eased(donutShares(slices), ::mixShares)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val stroke = thickness.toPx()
            val d = size.minDimension - stroke
            val topLeft = Offset((size.width - d) / 2, (size.height - d) / 2)
            val parts = shares()
            if (parts.none { it.share > 0f }) {
                drawArc(track, 0f, 360f, false, topLeft, Size(d, d), style = Stroke(stroke))
                return@Canvas
            }
            val arcs = donutArcs(parts.map { it.share })
            parts.forEachIndexed { i, s ->
                val arc = arcs[i]
                if (arc.sweep > 0f) {
                    drawArc(s.color, arc.start, arc.sweep, false, topLeft, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Butt))
                }
            }
        }
        center()
    }
}

/** A part of a donut as it is drawn: [share] of the ring, from 0 to 1. */
internal data class DonutShare(val key: Any, val share: Float, val color: Color)

/** The parts of [slices] worth drawing, each with its share of their total; none when nothing is above 0. */
internal fun donutShares(slices: List<Slice>): List<DonutShare> {
    val total = slices.sumOf { maxOf(it.value, 0L) }.toFloat()
    return slices.mapIndexedNotNull { i, s -> if (s.value > 0) DonutShare(s.key ?: i, s.value / total, s.color) else null }
}

/**
 * The parts of a donut [t] of the way [from] one set [to] another: a part in both changes its share and colour, a new
 * one grows from nothing in its new place, and one that is gone shrinks to nothing after the others.
 */
internal fun mixShares(from: List<DonutShare>, to: List<DonutShare>, t: Float): List<DonutShare> {
    val before = from.associateBy { it.key }
    val after = to.mapTo(HashSet()) { it.key }
    val staying = to.map { now ->
        val was = before[now.key]
        if (was == null) now.copy(share = now.share * t) else now.copy(share = was.share + (now.share - was.share) * t, color = lerp(was.color, now.color, t))
    }
    return staying + from.filter { it.key !in after }.map { it.copy(share = it.share * (1f - t)) }
}

/** Where a donut part is drawn, in degrees clockwise from 3 o'clock as canvases count them; nothing when [sweep] is 0. */
data class DonutArc(val start: Float, val sweep: Float)

/**
 * The arcs of a donut whose parts are [values], one per value, starting at the top with a small gap between parts.
 * A part too small to see still gets a sliver, so it never leaves a blank notch in the ring; a value of 0 or less
 * gets none.
 */
fun donutArcs(values: List<Long>): List<DonutArc> = donutArcs(values.map { it.toFloat() })

/** [donutArcs] for parts that are already shares of a whole. */
@JvmName("donutArcsOfShares")
internal fun donutArcs(values: List<Float>): List<DonutArc> {
    val total = values.filter { it > 0 }.sum()
    if (total <= 0f) return values.map { DonutArc(-90f, 0f) }
    val gap = if (values.count { it > 0 } > 1) 2f else 0f
    val sweeps = values.map { if (it > 0) maxOf(360f * it / total, gap + 1.5f) else 0f }
    val scale = 360f / sweeps.sum()
    var start = -90f
    return sweeps.map {
        val sweep = it * scale
        DonutArc(start + gap / 2, (sweep - gap).coerceAtLeast(0f)).also { start += sweep }
    }
}

/** A thin bar filled to [fraction] of its width, over a track. A new [fraction] slides the fill there. */
@Composable
fun ShareBar(fraction: Float, color: Color) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val filled = eased(fraction.coerceIn(0f, 1f))
    Canvas(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape)) {
        drawRect(track)
        val width = size.width * filled()
        val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
        if (width > 0f) drawRoundRect(color, Offset(left, 0f), Size(width, size.height), CornerRadius(size.height / 2))
    }
}

/**
 * Eight colours for the parts of a chart, the same in every colour theme, with steps for light and dark surfaces.
 * Neighbours in this order stay apart for colour-blind eyes too, so give them to the parts in order, never shuffled.
 */
@Composable
fun chartColors(): List<Color> = chartColors(MaterialTheme.colorScheme.surface)

/** [chartColors] for a theme whose surface is [surface]. */
internal fun chartColors(surface: Color): List<Color> = if (surface.luminance() < 0.5f) DarkChart else LightChart

private val LightChart = listOf(0xFF257DE0, 0xFFF47230, 0xFF00B894, 0xFFF2A600, 0xFFEE7FAC, 0xFF008A17, 0xFF6A4CE2, 0xFFEC4647).map { Color(it) }
private val DarkChart = listOf(0xFF338CED, 0xFFE76624, 0xFF00A888, 0xFFD28E05, 0xFFE24D8B, 0xFF0AAC23, 0xFF9887EF, 0xFFEB6263).map { Color(it) }
internal val chartColorCount = LightChart.size

/** The grey of Other and No data in charts, halfway between [outline] and [onSurfaceVariant]: readable on light and dark cards alike. */
internal fun noDataGrey(outline: Color, onSurfaceVariant: Color): Color = lerp(outline, onSurfaceVariant, 0.5f)

/**
 * What an empty screen or list says. Alone, [text] is one grey line. With an [illustration] it is the drawing, whose
 * coin falls into place in the first one shown after the app starts, then [text] centred under it and the [actions],
 * side by side while they fit and on more lines at large text.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmptyHint(text: String, illustration: Illustration? = null, actions: (@Composable () -> Unit)? = null) {
    if (illustration == null) {
        Text(
            text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
        )
        return
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IllustrationImage(illustration)
        Spacer(Modifier.height(12.dp))
        Text(
            text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actions != null) {
            FlowRow(
                Modifier.padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { actions() }
        }
    }
}

@Composable
fun LegendRow(icon: String?, color: Color, name: String, pct: Int?, amount: Long, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconBubble(icon, color, 36.dp)
        Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (pct != null) Text("$pct%", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        MoneyText(amount, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * The word on a segmented button. At large text a word too wide for its button shrinks instead of breaking across two
 * lines, down to 9 dp at any text scale. Material puts the check mark and an 8 dp gap beside the [selected] word but
 * offers the word the whole width, so the selected word is given only what they leave.
 */
@Composable
fun SegmentLabel(label: String, selected: Boolean) {
    val smallest = with(LocalDensity.current) { 9.dp.toSp() }
    Text(
        label,
        Modifier.layout { measurable, constraints ->
            val beside = if (selected && constraints.hasBoundedWidth) (SegmentedButtonDefaults.IconSize + 8.dp).roundToPx() else 0
            val room = (constraints.maxWidth - beside).coerceAtLeast(0)
            val placeable = measurable.measure(constraints.copy(minWidth = minOf(constraints.minWidth, room), maxWidth = room))
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        },
        maxLines = 1, softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = smallest, maxFontSize = LocalTextStyle.current.fontSize),
    )
}
