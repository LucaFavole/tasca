package app.tasca.ui.screens

import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.IconButton
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasca.data.MonthTotal
import app.tasca.data.TxnKind
import app.tasca.domain.CategoryMonth
import app.tasca.domain.Insights
import app.tasca.domain.Money
import app.tasca.domain.StatsRange
import app.tasca.domain.historyMonths
import app.tasca.domain.usualMonths
import app.tasca.domain.oneDecimal
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.StatsPage
import app.tasca.ui.formatDate
import app.tasca.ui.components.EmptyHint
import app.tasca.ui.components.IconBubble
import app.tasca.ui.components.SegmentLabel
import app.tasca.ui.components.ShareBar
import app.tasca.ui.components.eased
import app.tasca.ui.components.rememberHaptics
import app.tasca.ui.components.SectionCard
import app.tasca.ui.theme.LocalMoneyColors
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.atTime
import kotlinx.datetime.yearMonth
import kotlin.math.abs

/**
 * Stats, in pages picked on a segmented control at its top: Spending, Net worth while the chart is on, and Pillars
 * while the four pillars are on. It opens on the page last shown. The page changes on a tap only, as a swipe would
 * fight the net worth chart's finger and, on iPhone, the swipe from the left edge that goes back. Each page reads its
 * figures only while it shows.
 */
@Composable
fun StatsScreen(
    vm: AppViewModel, contentPadding: PaddingValues, onCategory: (Long) -> Unit, onSettings: () -> Unit, onPillarsSettings: () -> Unit,
    onGoals: (adding: Boolean) -> Unit = {},
) {
    val pillarsOn by vm.pillarsOn.collectAsStateWithLifecycle()
    val pages = StatsPage.entries.filter { it.shows(pillarsOn) }
    val stored by vm.statsPage.collectAsStateWithLifecycle()
    val page = stored.takeIf { it in pages } ?: pages.first()
    val settings = @Composable { IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings") } }
    val listPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp)
    // Each page keeps where it was scrolled to while the other one shows.
    val pageStates = rememberSaveableStateHolder()
    Column {
        if (pages.size > 1) Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PageSwitch(pages, page, Modifier.weight(1f), vm::setStatsPage)
            settings()
        }
        pageStates.SaveableStateProvider(page.name) {
            when (page) {
                // With one page, Settings stays beside the ranges, as Stats had it before it had pages.
                StatsPage.SPENDING -> SpendingPage(vm, listPadding, onCategory, settings.takeIf { pages.size == 1 })
                StatsPage.NET_WORTH -> NetWorthPage(vm, listPadding)
                StatsPage.PILLARS -> PillarsPage(vm, listPadding, onPillarsSettings, onGoals)
            }
        }
    }
}

/** The pages as segments, which a screen reader reads as tabs with their selected state. */
@Composable
private fun PageSwitch(pages: List<StatsPage>, page: StatsPage, modifier: Modifier, onPage: (StatsPage) -> Unit) {
    val haptics = rememberHaptics()
    SingleChoiceSegmentedButtonRow(modifier) {
        pages.forEachIndexed { i, p ->
            SegmentedButton(
                selected = p == page,
                onClick = {
                    if (p != page) haptics.tick()
                    onPage(p)
                },
                shape = SegmentedButtonDefaults.itemShape(i, pages.size),
                modifier = Modifier.semantics { role = Role.Tab },
            ) { SegmentLabel(p.label, p == page) }
        }
    }
}

/** The months picked at the top, for all accounts or the one picked: this month, the months' bars, the categories and the averages. */
@Composable
private fun SpendingPage(vm: AppViewModel, listPadding: PaddingValues, onCategory: (Long) -> Unit, settings: (@Composable () -> Unit)?) {
    val range by vm.statsRange.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    var picking by remember { mutableStateOf(false) }
    val totals by vm.statsTotals.collectAsStateWithLifecycle()
    val insights by vm.insights.collectAsStateWithLifecycle()
    val balances by vm.balances.collectAsStateWithLifecycle()
    val selected by vm.selectedAccount.collectAsStateWithLifecycle()
    val categories by vm.statsCategories.collectAsStateWithLifecycle()
    val picked by vm.statsMonth.collectAsStateWithLifecycle()
    val month = picked.takeIf { it in range.months } ?: range.to
    val ins = insights
    TopRow(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        picker = { Box(Modifier.padding(start = 4.dp)) { AccountPicker(balances, selected, showBalance = false) { vm.selectedAccount.value = it } } },
        ranges = {
            // 16 dp at both ends, inside the scroll: at rest the chips line up with the cards, and scrolled they reach
            // the screen's edges.
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(3 to "3M", 6 to "6M", 12 to "1Y").forEach { (n, label) ->
                    FilterChip(range.preset == n, {
                        if (range.preset != n) haptics.tick()
                        vm.statsRange.value = StatsRange.last(n)
                    }, label = { Text(label) })
                }
                FilterChip(
                    range.preset == null, { picking = true },
                    label = { Text(if (range.preset == null) shortRange(range) else "Custom") },
                    leadingIcon = { Icon(Icons.Outlined.DateRange, null, Modifier.size(16.dp)) },
                )
            }
        },
        settings = { if (settings != null) Box(Modifier.padding(end = 4.dp)) { settings() } },
    )
    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (ins == null) return@LazyColumn
        item { ThisMonth(ins) }
        item { Months(range, totals, month) { vm.statsMonth.value = it } }
        item { Categories(month, categories) { vm.statsMonth.value = month; onCategory(it) } }
        item { Overview(ins, range) }
        if (ins.tips.isNotEmpty()) item { Tips(ins.tips) }
    }
    if (picking) RangePicker(range, onDismiss = { picking = false }) { vm.statsRange.value = it; picking = false }
}

/** The net worth chart, of all accounts, with its own ranges. */
@Composable
private fun NetWorthPage(vm: AppViewModel, listPadding: PaddingValues) {
    val points by vm.netWorthPoints.collectAsStateWithLifecycle()
    val known by vm.netWorthKnown.state.collectAsStateWithLifecycle()
    val lines by vm.netWorthLines.collectAsStateWithLifecycle()
    val range by vm.netWorthRange.collectAsStateWithLifecycle()
    LazyColumn(contentPadding = listPadding) {
        // As soon as there are points, also while Stats comes back and the database hasn't answered again; empty only once known.
        if (known || points.isNotEmpty()) item { NetWorthCard(points, lines, range, vm::toggleNetWorthLine, vm::setNetWorthRange) }
    }
}

/**
 * The account picker, the ranges and, when Stats has one page, Settings on one line. When they don't fit, as at large
 * text, the ranges go on a line of their own under the others, and scroll sideways if even that is too narrow.
 */
@Composable
private fun TopRow(modifier: Modifier, picker: @Composable () -> Unit, ranges: @Composable () -> Unit, settings: @Composable () -> Unit) {
    Layout({ Box { picker() }; Box { ranges() }; Box { settings() } }, modifier) { (pickerBox, rangesBox, settingsBox), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val width = constraints.maxWidth
        val s = settingsBox.measure(loose)
        val oneLine = pickerBox.maxIntrinsicWidth(constraints.maxHeight) + rangesBox.maxIntrinsicWidth(constraints.maxHeight) + s.width <= width
        val r = rangesBox.measure(if (oneLine) loose else loose.copy(maxWidth = width))
        val p = pickerBox.measure(loose.copy(maxWidth = (width - s.width - if (oneLine) r.width else 0).coerceAtLeast(0)))
        val first = if (oneLine) maxOf(p.height, r.height, s.height) else maxOf(p.height, s.height)
        layout(width, if (oneLine) first else first + r.height) {
            p.placeRelative(0, (first - p.height) / 2)
            s.placeRelative(width - s.width, (first - s.height) / 2)
            if (oneLine) r.placeRelative(width - s.width - r.width, (first - r.height) / 2) else r.placeRelative(0, first)
        }
    }
}

@Composable
private fun ThisMonth(ins: Insights) {
    val p = ins.pace
    SectionCard(title = "This month") {
        Text(Money.format(p.spentCents), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("spent so far", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (p.usualMonthCents > 0) {
            val diff = p.spentCents - p.usualByTodayCents
            val color = if (diff > 0) LocalMoneyColors.current.expense else LocalMoneyColors.current.income
            Spacer(Modifier.height(10.dp))
            PaceBar(p.spentCents, p.usualByTodayCents, p.usualMonthCents, color)
            Spacer(Modifier.height(6.dp))
            Text(
                (if (diff > 0) "${Money.format(diff, true)} more" else "${Money.format(-diff, true)} less") +
                    " than usual by today · a usual month is ${Money.format(p.usualMonthCents, true)}",
                style = MaterialTheme.typography.bodySmall, color = color,
            )
        }
    }
}

/** Spent so far against a whole usual month; the tick marks where a usual month would be by today. New figures slide both there. */
@Composable
private fun PaceBar(spent: Long, usualToday: Long, usualMonth: Long, color: Color) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val marker = MaterialTheme.colorScheme.onSurface
    val max = maxOf(usualMonth, spent).toFloat()
    val filled = eased(spent / max)
    val mark = eased(usualToday / max)
    Canvas(Modifier.fillMaxWidth().height(10.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        drawRoundRect(color, size = Size(size.width * filled(), size.height), cornerRadius = r)
        val x = size.width * mark()
        drawRect(marker, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
    }
}

@Composable
private fun Overview(ins: Insights, range: StatsRange) {
    val title = if (range.preset != null) "Last ${range.preset} months, on average" else "${longRange(range)}, on average"
    SectionCard(title = title) {
        if (ins.months == 0) {
            Text(
                "Pick a range with at least one finished month to see averages.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SectionCard
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Figure("Earned", Money.format(ins.incomeCents, true), LocalMoneyColors.current.income, Modifier.weight(1f))
            Figure("Spent", Money.format(ins.expenseCents, true), LocalMoneyColors.current.expense, Modifier.weight(1f))
            Figure("Saved", Money.format(ins.savedCents, true), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Figure("Saving rate", ins.savingsRate?.let { "$it%" } ?: "–", MaterialTheme.colorScheme.primary)
            ins.runwayMonths?.let { Figure("Cash lasts", "${oneDecimal(it)} months", MaterialTheme.colorScheme.primary) }
        }
        if (ins.runwayMonths != null) Text(
            "How long your money outside investments covers your usual spending.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** A figure under its label. In the width it is given the value stays on one line, smaller when it has to be. */
@Composable
private fun Figure(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color,
            maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(maxFontSize = MaterialTheme.typography.titleMedium.fontSize),
        )
    }
}

@Composable
private fun Tips(tips: List<String>) {
    SectionCard {
        tips.forEachIndexed { i, tip ->
            if (i > 0) Spacer(Modifier.height(10.dp))
            Row {
                Icon(Icons.Outlined.Lightbulb, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(10.dp))
                Text(tip, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Income beside expenses month by month; tapping a month picks it, and its figures show under the chart. */
@Composable
private fun Months(range: StatsRange, totals: List<MonthTotal>, month: YearMonth, onPick: (YearMonth) -> Unit) {
    val income = LocalMoneyColors.current.income
    val expense = LocalMoneyColors.current.expense
    fun total(ym: YearMonth, kind: TxnKind) = totals.filter { it.month == ym.toString() && it.kind == kind }.sumOf { it.totalCents }
    SectionCard(title = "Income and expenses") {
        MonthBars(range.months.map { MonthBar(it, listOf(total(it, TxnKind.INCOME) to income, total(it, TxnKind.EXPENSE) to expense)) }, month, onPick)
        Spacer(Modifier.height(12.dp))
        val earned = total(month, TxnKind.INCOME)
        val spent = total(month, TxnKind.EXPENSE)
        Text(month.format(LONG_MONTH), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Figure("Earned", Money.format(earned, true), income, Modifier.weight(1f))
            Figure("Spent", Money.format(spent, true), expense, Modifier.weight(1f))
            Figure("Saved", Money.format(earned - spent, true), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
        }
    }
}

/** One month of [MonthBars]: the bars drawn side by side, each a value and its colour. */
internal class MonthBar(val month: YearMonth, val bars: List<Pair<Long, Color>>)

/**
 * Bars for each month, all on one scale. Tapping a month picks it; [selected] stands out. When the values change, each
 * bar rises or sinks to its new height, and a month that wasn't shown before rises from nothing.
 */
@Composable
internal fun MonthBars(months: List<MonthBar>, selected: YearMonth, onSelect: (YearMonth) -> Unit) {
    val haptics = rememberHaptics()
    val max = months.maxOfOrNull { m -> m.bars.maxOf { it.first } }?.coerceAtLeast(1) ?: 1
    // Each bar's height as a share of the chart's, by month and place.
    val heights = eased(months.flatMap { m -> m.bars.mapIndexed { j, (value, _) -> (m.month to j) to value.toFloat() / max } }.toMap()) { from, to, t ->
        to.mapValues { (bar, height) -> (from[bar] ?: 0f).let { it + (height - it) * t } }
    }
    // With many months only every few have room for a name. The picked month always has its own, and then the named
    // months beside it give theirs up, as a name may be wider than its month.
    val labelEvery = (months.size + 7) / 8
    val picked = months.indexOfFirst { it.month == selected }
    fun named(i: Int) = i == picked || (i % labelEvery == 0 && (picked % labelEvery == 0 || abs(i - picked) >= labelEvery))
    Row(Modifier.fillMaxWidth().selectableGroup()) {
        months.forEachIndexed { i, m ->
            val on = m.month == selected
            Column(
                Modifier.weight(1f)
                    .background(if (on) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent, MaterialTheme.shapes.small)
                    .selectable(on, role = Role.RadioButton) {
                        if (!on) haptics.tick()
                        onSelect(m.month)
                    }
                    .semantics { contentDescription = m.month.format(LONG_MONTH) }
                    .padding(top = 6.dp, bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Canvas(Modifier.fillMaxWidth().height(140.dp)) {
                    val gap = 2.dp.toPx()
                    val bar = ((size.width * 0.7f - gap * (m.bars.size - 1)) / m.bars.size).coerceAtMost(16.dp.toPx())
                    val left = (size.width - bar * m.bars.size - gap * (m.bars.size - 1)) / 2
                    val shares = heights()
                    m.bars.forEachIndexed { j, (_, color) ->
                        val h = size.height * (shares[m.month to j] ?: 0f)
                        drawRoundRect(color, Offset(left + j * (bar + gap), size.height - h), Size(bar, h), CornerRadius(3.dp.toPx()))
                    }
                }
                Text(
                    if (named(i)) m.month.format(MONTH).take(3) else "",
                    Modifier.wrapContentWidth(unbounded = true),
                    maxLines = 1, softWrap = false,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (on) FontWeight.Bold else null,
                    color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** What each category cost in [month], largest first, beside what it costs in a usual month; a row opens the category. */
@Composable
private fun Categories(month: YearMonth, all: List<CategoryMonth>, onCategory: (Long) -> Unit) {
    val usual = usualMonths(historyMonths(), all)
    val rows = all.filter { it.month == month.toString() && it.totalCents > 0 }.sortedByDescending { it.totalCents }
    SectionCard(title = "Spending in ${month.format(LONG_MONTH)}") {
        if (rows.isEmpty()) {
            Text("Nothing spent in this month.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@SectionCard
        }
        val top = rows.first().totalCents.toFloat()
        rows.forEach { c ->
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "See its history") { onCategory(c.categoryId) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBubble(c.icon, Color(c.color), 32.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Money.format(c.totalCents, true), fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(4.dp))
                    ShareBar(c.totalCents / top, Color(c.color))
                    usual[c.categoryId]?.let {
                        Text(
                            "A usual month: ${Money.format(it, true)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

internal fun YearMonth.format(pattern: String): String = formatDate(firstDay.atTime(0, 0), pattern)

private const val MONTH = "MMM"
internal const val LONG_MONTH = "MMMM yyyy"
private const val MONTH_YEAR = "MMM yyyy"

private fun shortRange(r: StatsRange): String = r.from.format(MONTH).take(3) + "–" + r.to.format(MONTH).take(3)

private fun longRange(r: StatsRange): String =
    if (r.from == r.to) r.from.format(MONTH_YEAR) else r.from.format(MONTH_YEAR) + " – " + r.to.format(MONTH_YEAR)

@Composable
private fun RangePicker(initial: StatsRange, onDismiss: () -> Unit, onPick: (StatsRange) -> Unit) {
    val now = today().yearMonth
    val choices = (0L..35L).map { now.minus(it, DateTimeUnit.MONTH) }
    var from by remember { mutableStateOf(initial.from) }
    var to by remember { mutableStateOf(initial.to) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Months to analyse") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MonthDropdown("From", from, choices) { from = it; if (to < it) to = it }
                MonthDropdown("To", to, choices.filter { it >= from }) { to = it }
                Text(
                    "Averages use only the finished months in this range.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onPick(StatsRange(from, to)) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun MonthDropdown(label: String, value: YearMonth, choices: List<YearMonth>, onChange: (YearMonth) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(56.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(onClick = { open = true }) {
                Text(value.format(MONTH_YEAR))
                Icon(Icons.Outlined.ArrowDropDown, null)
            }
            DropdownMenu(open, { open = false }, Modifier.heightIn(max = 320.dp)) {
                choices.forEach { m -> DropdownMenuItem({ Text(m.format(MONTH_YEAR)) }, { onChange(m); open = false }) }
            }
        }
    }
}
