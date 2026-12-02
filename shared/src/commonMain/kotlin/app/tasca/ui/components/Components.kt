package app.tasca.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import app.tasca.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.tasca.data.TxnKind
import app.tasca.data.TxnRow
import app.tasca.domain.Money
import app.tasca.ui.AppIcons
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
        Text(
            sign + Money.format(row.amountCents),
            style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
            color = if (transfer) MaterialTheme.colorScheme.onSurface else kindColor(row.kind),
        )
    }
}

data class Slice(val value: Long, val color: Color)

@Composable
fun Donut(slices: List<Slice>, modifier: Modifier = Modifier, thickness: Dp = 22.dp, center: @Composable () -> Unit) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val stroke = thickness.toPx()
            val d = size.minDimension - stroke
            val topLeft = Offset((size.width - d) / 2, (size.height - d) / 2)
            if (slices.none { it.value > 0 }) {
                drawArc(track, 0f, 360f, false, topLeft, Size(d, d), style = Stroke(stroke))
                return@Canvas
            }
            val arcs = donutArcs(slices.map { it.value })
            slices.forEachIndexed { i, s ->
                val arc = arcs[i]
                if (arc.sweep > 0f) {
                    drawArc(s.color, arc.start, arc.sweep, false, topLeft, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Butt))
                }
            }
        }
        center()
    }
}

/** Where a donut part is drawn, in degrees clockwise from 3 o'clock as canvases count them; nothing when [sweep] is 0. */
data class DonutArc(val start: Float, val sweep: Float)

/**
 * The arcs of a donut whose parts are [values], one per value, starting at the top with a small gap between parts.
 * A part too small to see still gets a sliver, so it never leaves a blank notch in the ring; a value of 0 or less
 * gets none.
 */
fun donutArcs(values: List<Long>): List<DonutArc> {
    val total = values.filter { it > 0 }.sum().toFloat()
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

/** A thin bar filled to [fraction] of its width, over a track. */
@Composable
fun ShareBar(fraction: Float, color: Color) {
    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxWidth(fraction).height(6.dp).clip(CircleShape).background(color))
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

@Composable
fun EmptyHint(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
    )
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
        if (pct != null) Text("$pct%", Modifier.width(44.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, maxLines = 1)
        Text(Money.format(amount), Modifier.widthIn(min = 84.dp), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, maxLines = 1)
    }
}

/**
 * An iPhone-style segmented control: one grey track, the chosen segment a raised light pill with bolder text, so the
 * choice reads from shape and weight and not from colour alone. Each segment is at least [height] tall (44dp or more
 * for a tap target).
 */
@Composable
fun Segmented(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, height: Dp = 44.dp, items: List<@Composable (Boolean) -> Unit>) {
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items.forEachIndexed { i, content ->
            val on = i == selected
            Surface(
                modifier = Modifier.weight(1f).heightIn(min = height - 6.dp)
                    .selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(i) }),
                shape = RoundedCornerShape(9.dp),
                color = if (on) MaterialTheme.colorScheme.surface else Color.Transparent,
                shadowElevation = if (on) 1.dp else 0.dp,
            ) {
                Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), contentAlignment = Alignment.Center) { content(on) }
            }
        }
    }
}

/** A [Segmented] of plain words. */
@Composable
fun Segmented(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, height: Dp = 40.dp) =
    Segmented(selected, onSelect, modifier, height, labels.map { label ->
        { on: Boolean ->
            Text(
                label, style = MaterialTheme.typography.labelLarge, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    })

/**
 * What a screen shows when there is nothing yet: a round icon, a title, one sentence that says what to do, and, when
 * there is a first step to take, one button for it.
 */
@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, actionLabel: String? = null, onAction: () -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 300.dp),
        )
        if (actionLabel != null) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = onAction, shape = CircleShape, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(actionLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** A thin bar at the right edge that shows how far [state] has scrolled, so a cut-off list is seen to continue. */
fun Modifier.scrollIndicator(state: ScrollState, color: Color): Modifier = drawWithContent {
    drawContent()
    if (state.maxValue > 0 && state.maxValue != Int.MAX_VALUE) {
        val view = size.height
        val thumb = (view * view / (view + state.maxValue)).coerceAtLeast(24.dp.toPx())
        val y = (view - thumb) * state.value / state.maxValue
        drawRoundRect(color, Offset(size.width - 4.dp.toPx(), y), Size(3.dp.toPx(), thumb), CornerRadius(1.5.dp.toPx()))
    }
}
