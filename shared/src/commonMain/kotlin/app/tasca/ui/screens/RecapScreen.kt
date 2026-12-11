package app.tasca.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingDown
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.tasca.domain.Biggest
import app.tasca.domain.CategoryShare
import app.tasca.domain.Money
import app.tasca.domain.MonthRecap
import app.tasca.domain.MonthReview
import app.tasca.domain.Move
import app.tasca.domain.NetWorthLine
import app.tasca.domain.Recap
import app.tasca.domain.RecapPage
import app.tasca.domain.monthName
import app.tasca.ui.LocalAmountsHidden
import app.tasca.ui.LocalReduceMotion
import app.tasca.ui.backClosesPages
import app.tasca.ui.components.IconBubble
import app.tasca.ui.components.SectionCard
import app.tasca.ui.components.ShareBar
import app.tasca.ui.components.chartColors
import app.tasca.ui.formatDate
import app.tasca.ui.keepEdgeGesturesOff
import app.tasca.ui.percent
import app.tasca.ui.signedAmountText
import app.tasca.ui.theme.LocalMoneyColors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.atTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.abs
import kotlin.random.Random

/**
 * The full-screen recap of a month that has ended: its pages one at a time, under a progress bar with one segment per
 * page and the X. A swipe sideways or a tap on a side third changes the page; the X, Back, a swipe down and Done on
 * the last page close it, and [onClose] marks the month as seen. The first time a month shows as good, [celebrate]
 * says so and confetti falls over the cover, unless the phone reduces motion, which also makes the pages change at once.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun RecapScreen(review: MonthReview, celebrate: () -> Boolean, onClose: () -> Unit) {
    val pager = rememberPagerState { review.pages.size }
    val still = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val onClosed by rememberUpdatedState(onClose)
    // Once closing has started, Back and a second tap are the screen's below, during the fade out.
    var closing by remember { mutableStateOf(false) }
    fun close() {
        if (closing) return
        closing = true
        onClosed()
    }
    fun go(page: Int) {
        if (page in review.pages.indices) scope.launch { if (still) pager.scrollToPage(page) else pager.animateScrollToPage(page) }
    }
    // Deprecated for NavigationEventHandler, as on Home: on Android this is androidx.activity's BackHandler. On iPhone
    // Back is the swipe from the left edge, which is taken and does nothing, so that the recap isn't left by accident.
    @Suppress("DEPRECATION")
    BackHandler(enabled = !closing) { if (backClosesPages) close() }
    val limit = with(LocalDensity.current) { PULL_TO_CLOSE.toPx() }
    val pull = remember(limit, still) { PullDown(limit, still) { close() } }
    val titles = review.pages.map { it.title(review.month) }
    Surface(Modifier.fillMaxSize().graphicsLayer { translationY = pull.offset }.nestedScroll(pull), color = MaterialTheme.colorScheme.background) {
        Box {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Progress(pager.currentPage, titles, Modifier.weight(1f))
                    IconButton(onClick = ::close) { Icon(Icons.Outlined.Close, "Close recap") }
                }
                HorizontalPager(
                    pager,
                    Modifier.weight(1f).fillMaxWidth().keepEdgeGesturesOff()
                        .semantics {
                            // What a tap on either side does, for a screen reader.
                            customActions = listOfNotNull(
                                CustomAccessibilityAction("Next page") { go(pager.currentPage + 1); true }.takeIf { pager.currentPage < review.pages.lastIndex },
                                CustomAccessibilityAction("Previous page") { go(pager.currentPage - 1); true }.takeIf { pager.currentPage > 0 },
                            )
                        }
                        .pointerInput(review.pages.size, still) {
                        detectTapGestures { at ->
                            when {
                                at.x < size.width / 3f -> go(pager.currentPage - 1)
                                at.x > size.width * 2 / 3f -> go(pager.currentPage + 1)
                            }
                        }
                    },
                ) { i ->
                    val page = review.pages[i]
                    PageLayout(
                        review.month, page.title(review.month),
                        footer = if (i == review.pages.lastIndex) {
                            { FilledTonalButton(onClick = ::close, Modifier.fillMaxWidth()) { Text("Done") } }
                        } else null,
                    ) {
                        when (page) {
                            is RecapPage.Verdict -> VerdictPage(page)
                            is RecapPage.WhereItWent -> WhereItWentPage(page)
                            is RecapPage.Totals -> TotalsPage(page, review.month)
                            is RecapPage.NetWorthMonth -> NetWorthPage(page, review.month)
                            is RecapPage.Extras -> ExtrasPage(page, review.month)
                        }
                    }
                }
            }
            (review.pages.firstOrNull() as? RecapPage.Verdict)?.recap?.takeIf { it is Recap.Good }?.let { good ->
                ConfettiOnce(good.month, celebrate, still, Modifier.matchParentSize())
            }
        }
    }
}

/** How far a swipe down must take the recap for it to close when the finger lifts. */
private val PULL_TO_CLOSE = 120.dp

/**
 * A swipe down that pulls the recap along, once a page that scrolls is at its top, and closes it ([onClose]) when the
 * finger lifts past [limit] pixels. Short of it, the recap goes back up, at once while the phone reduces motion.
 */
private class PullDown(private val limit: Float, private val still: Boolean, private val onClose: () -> Unit) : NestedScrollConnection {
    /** How far the recap is pulled down, in pixels. */
    var offset by mutableFloatStateOf(0f)
        private set

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        // Pushed back up while pulled: undo the pull before the page scrolls.
        if (offset <= 0f || available.y >= 0f) return Offset.Zero
        val before = offset
        offset = (offset + available.y).coerceAtLeast(0f)
        return Offset(0f, offset - before)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
        offset += available.y
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (offset <= 0f) return Velocity.Zero
        when {
            offset >= limit -> onClose()
            still -> offset = 0f
            else -> Animatable(offset).animateTo(0f, tween(200)) { offset = value }
        }
        return available
    }
}

/** One segment per page, filled up to the [current] one; a screen reader hears the page's number and title as it changes. */
@Composable
private fun Progress(current: Int, titles: List<String>, modifier: Modifier) {
    val filled = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    val count = titles.size
    Row(
        modifier.clearAndSetSemantics {
            contentDescription = "Page ${current + 1} of $count, ${titles[current]}"
            liveRegion = LiveRegionMode.Polite
        },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        repeat(count) { i ->
            Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (i <= current) filled else track))
        }
    }
}

/**
 * A page: the month and its [title] at the top, its content in the middle of the room left, and the [footer], Done,
 * at the bottom. It all scrolls when it is taller than the screen, at large text.
 */
@Composable
private fun PageLayout(month: YearMonth, title: String, footer: (@Composable () -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val room = maxHeight
        Layout(
            contents = listOf(
                {
                    Column {
                        Text(
                            month.format(LONG_MONTH).replaceFirstChar(Char::uppercase),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                    }
                },
                { Column(Modifier.padding(vertical = 20.dp), content = content) },
                { if (footer != null) footer() },
            ),
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = room)
                .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 24.dp),
        ) { (header, body, foot), constraints ->
            val loose = constraints.copy(minHeight = 0)
            val h = header.map { it.measure(loose) }
            val b = body.map { it.measure(loose) }
            val f = foot.map { it.measure(loose) }
            val hh = h.sumOf { it.height }
            val bh = b.sumOf { it.height }
            val fh = f.sumOf { it.height }
            val height = maxOf(constraints.minHeight, hh + bh + fh)
            layout(constraints.maxWidth, height) {
                var y = 0
                h.forEach { it.place(0, y); y += it.height }
                y = hh + (height - hh - bh - fh) / 2
                b.forEach { it.place(0, y); y += it.height }
                y = height - fh
                f.forEach { it.place(0, y); y += it.height }
            }
        }
    }
}

private fun RecapPage.title(month: YearMonth): String {
    val name = monthName(month.month).replaceFirstChar(Char::uppercase)
    return when (this) {
        is RecapPage.Verdict -> "$name is done"
        is RecapPage.WhereItWent -> "Where it went"
        is RecapPage.Totals -> "Earned, spent, saved"
        is RecapPage.NetWorthMonth -> "Net worth"
        is RecapPage.Extras -> "Also in $name"
    }
}

/** A large figure in the income colour, for good news only: a page with none starts with its words. */
@Composable
private fun BigFigure(text: String) {
    OneLine(text, MaterialTheme.typography.displayLarge, LocalMoneyColors.current.income)
}

/** A figure on one line, smaller as it needs to be so that a long one, or one at large text, never wraps. */
@Composable
private fun OneLine(text: String, style: TextStyle, color: Color) {
    Text(
        text, color = color, fontWeight = FontWeight.SemiBold, style = style, maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 20.sp, maxFontSize = style.fontSize),
    )
}

/** What the first page says about [recap]: a good month's [percent] drawn large, the [lead] beside it, a [detail] and the [caption]. */
internal data class VerdictWords(val percent: String?, val lead: String, val detail: String?, val caption: String)

/**
 * The first page's words, those of the month recap card: a month that went up gets no figure and no colour. While
 * amounts are [hidden], a clause with an amount is dropped, never masked.
 */
internal fun verdictWords(recap: Recap, hidden: Boolean): VerdictWords {
    val leftOut = listOfNotNull(recap.rent?.let { "rent ($it)" }, recap.losses?.let { "losses on sales ($it)" })
    val counted = if (leftOut.isEmpty()) "Counted: all your expenses." else "Counted: all expenses except ${leftOut.joinToString(" and ")}."
    fun usual(months: Int) = "$counted A usual month is the middle of $months recent months."
    fun names(top: List<String>) = top.joinToString(" and ")
    val name = monthName(recap.month.month).replaceFirstChar(Char::uppercase)
    return when (recap) {
        is Recap.Good -> VerdictWords(
            percent(recap.pct.toDouble(), 0),
            "less spent than in a usual month",
            recap.fell?.let { f ->
                if (hidden) "${f.name} went down the most." else "${f.name} went down the most: ${Money.format(f.cents, compact = true)} less."
            },
            usual(recap.usualOf),
        )
        is Recap.Usual -> VerdictWords(null, "A usual month for spending.", "The most went to ${names(recap.top)}.", usual(recap.usualOf))
        is Recap.More -> VerdictWords(null, "More than a usual month.", "The most went to ${names(recap.top)}.", usual(recap.usualOf))
        is Recap.NoVerdict -> VerdictWords(
            null, "See where it went on the next page.", null,
            when (recap.why) {
                Recap.Why.THIN_MONTH -> "Few expenses were logged in $name, so it isn't compared with a usual month."
                Recap.Why.SHORT_HISTORY -> "Once you've logged ${MonthRecap.MIN_USUAL_MONTHS} full months, the recap compares each month with a usual one."
            },
        )
    }
}

/** The spending verdict: a good month's percent large in the income colour, then the words, then what was counted. */
@Composable
private fun VerdictPage(page: RecapPage.Verdict) {
    val hidden = LocalAmountsHidden.current
    val words = remember(page.recap, hidden) { verdictWords(page.recap, hidden) }
    if (words.percent != null) BigFigure(words.percent)
    Text(words.lead, style = MaterialTheme.typography.headlineSmall)
    if (words.detail != null) {
        Spacer(Modifier.height(16.dp))
        Text(words.detail, style = MaterialTheme.typography.bodyLarge)
    }
    Spacer(Modifier.height(16.dp))
    Text(words.caption, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun WhereItWentPage(page: RecapPage.WhereItWent) {
    val hidden = LocalAmountsHidden.current
    SectionCard {
        val largest = page.top.first().cents.toFloat()
        page.top.forEachIndexed { i, c ->
            if (i > 0) Spacer(Modifier.height(12.dp))
            CategoryRow(c.icon, c.color, c.name, if (c.rent) "Rent" else null, share(c, page.totalCents, hidden)) {
                ShareBar(c.cents / largest, Color(c.color))
            }
        }
    }
    if (page.up.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        MovesCard("More than usual", page.up, Icons.AutoMirrored.Outlined.TrendingUp)
    }
    if (page.down.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        MovesCard("Less than usual", page.down, Icons.AutoMirrored.Outlined.TrendingDown)
    }
}

/** A category's amount, or its share of the month's spending while amounts are hidden. */
private fun share(c: CategoryShare, total: Long, hidden: Boolean): String =
    if (hidden) percent(c.cents * 100.0 / total, 0) else Money.format(c.cents, compact = true)

@Composable
private fun MovesCard(title: String, moves: List<Move>, arrow: ImageVector) {
    val hidden = LocalAmountsHidden.current
    SectionCard(title = title) {
        moves.forEachIndexed { i, m ->
            if (i > 0) Spacer(Modifier.height(12.dp))
            val usual = when {
                m.new -> "New this month"
                m.usualCents == 0L -> "Usually nothing"
                hidden -> null
                else -> "A usual month: ${Money.format(m.usualCents, compact = true)}"
            }
            CategoryRow(m.icon, m.color, m.name, usual, moveText(m, hidden), arrow)
        }
    }
}

/**
 * How much [m] moved: its change in euros, or in percent of its usual month while amounts are hidden. From a usual
 * month of nothing there is no percent: "New" when it never had any, else "Up".
 */
internal fun moveText(m: Move, hidden: Boolean): String {
    val sign = if (m.cents >= m.usualCents) "+" else "−"
    val change = abs(m.cents - m.usualCents)
    return when {
        hidden && m.new -> "New"
        hidden && m.usualCents == 0L -> "Up"
        hidden -> sign + percent(change * 100.0 / m.usualCents, 0)
        else -> sign + Money.format(change, compact = true)
    }
}

@Composable
private fun CategoryRow(
    icon: String,
    color: Int,
    name: String,
    supporting: String?,
    trailing: String,
    trailingIcon: ImageVector? = null,
    below: (@Composable () -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconBubble(icon, Color(color), 32.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (trailingIcon != null) {
                    Icon(trailingIcon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                }
                Text(trailing, fontWeight = FontWeight.SemiBold)
            }
            if (supporting != null) {
                Text(supporting, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (below != null) {
                Spacer(Modifier.height(4.dp))
                below()
            }
        }
    }
}

/**
 * The savings rate large in the income colour, then a bar of earned split into spent and saved; a month that spent
 * more than it earned gets no large figure and no colour, as a month that went up doesn't on the first page.
 */
@Composable
private fun TotalsPage(page: RecapPage.Totals, month: YearMonth) {
    val hidden = LocalAmountsHidden.current
    val income = LocalMoneyColors.current.income
    val rate = page.ratePct
    when {
        rate == null -> Text("No income was logged in ${monthName(month.month).replaceFirstChar(Char::uppercase)}.", style = MaterialTheme.typography.headlineSmall)
        rate >= 0 -> {
            BigFigure(percent(rate, 0))
            Text("of what you earned, saved", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(16.dp))
            val spent = MaterialTheme.colorScheme.outline
            SplitBar(page.spentCents.toFloat() / page.earnedCents, spent, income)
            Spacer(Modifier.height(8.dp))
            LegendRow(spent, "Spent", percent(100 - rate, 0))
            LegendRow(income, "Saved", percent(rate, 0))
        }
        else -> Text("You spent ${percent(-rate, 0)} more than you earned.", style = MaterialTheme.typography.headlineSmall)
    }
    if (!hidden) {
        Spacer(Modifier.height(20.dp))
        SectionCard {
            FigureRow("Earned", Money.format(page.earnedCents), income)
            Spacer(Modifier.height(10.dp))
            FigureRow("Spent", Money.format(page.spentCents), MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(10.dp))
            FigureRow("Saved", Money.signed(page.savedCents), MaterialTheme.colorScheme.onSurface, bold = true)
        }
    }
}

@Composable
private fun FigureRow(label: String, value: String, color: Color, bold: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, color = color, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * The change since the end of the month before, large in the income colour when it rose, the month's line, and how
 * the month ended: cash beside invested, and the gain or loss. While amounts are hidden, percents only.
 */
@Composable
private fun NetWorthPage(page: RecapPage.NetWorthMonth, month: YearMonth) {
    val hidden = LocalAmountsHidden.current
    val income = LocalMoneyColors.current.income
    val change = page.end.netWorthCents - page.start.netWorthCents
    val pct = if (page.start.netWorthCents != 0L) change * 100.0 / abs(page.start.netWorthCents) else null
    val pctText = pct?.let { (if (it >= 0) "+" else "−") + percent(abs(it), 1) }
    val big = if (hidden) pctText else Money.signed(change)
    if (big != null) {
        OneLine(big, MaterialTheme.typography.displaySmall, if (change > 0) income else MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(4.dp))
    }
    Text(
        listOfNotNull(if (hidden) null else pctText, netWorthSince(page, month)).joinToString(" "),
        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(16.dp))
    SectionCard { MonthLine(page, month) }
    Spacer(Modifier.height(12.dp))
    SectionCard(title = "At the end of ${monthName(month.month).replaceFirstChar(Char::uppercase)}") {
        val end = page.end
        val colors = netWorthLineColors(MaterialTheme.colorScheme)
        val cash = colors.getValue(NetWorthLine.CASH)
        val invested = colors.getValue(NetWorthLine.INVESTED)
        val total = (end.cashCents.coerceAtLeast(0) + end.investedCents).coerceAtLeast(1)
        // While amounts are hidden, the parts as percents only, with no mask in place of the whole.
        if (!hidden) {
            FigureRow("Net worth", Money.format(end.netWorthCents), MaterialTheme.colorScheme.onSurface, bold = true)
            Spacer(Modifier.height(12.dp))
        }
        SplitBar(end.cashCents.coerceAtLeast(0) / total.toFloat(), cash, invested)
        Spacer(Modifier.height(8.dp))
        LegendRow(cash, "Cash", if (hidden) percent(end.cashCents.coerceAtLeast(0) * 100.0 / total, 0) else Money.format(end.cashCents, compact = true))
        LegendRow(invested, "Invested", if (hidden) percent(end.investedCents * 100.0 / total, 0) else Money.format(end.investedCents, compact = true))
        val gain = when {
            !hidden -> signedAmountText(end.gainCents, false)
            end.investedCents > 0 -> (if (end.gainCents >= 0) "+" else "−") + percent(abs(end.gainCents) * 100.0 / end.investedCents, 1)
            else -> null
        }
        if (gain != null) {
            Spacer(Modifier.height(8.dp))
            FigureRow("Gain or loss", gain, if (end.gainCents > 0) income else MaterialTheme.colorScheme.onSurface)
        }
    }
}

/**
 * Where the net worth page's change counts from: the end of the month before, or, when the first point is in the
 * month itself, that point's day.
 */
internal fun netWorthSince(page: RecapPage.NetWorthMonth, month: YearMonth): String =
    if (page.startDate < month.firstDay) "since the end of ${monthName(month.minus(1, DateTimeUnit.MONTH).month).replaceFirstChar(Char::uppercase)}"
    else "since ${formatDate(page.startDate.atTime(0, 0), "d MMM")}"

/** The first part of a bar in [first], the rest in [rest]. */
@Composable
private fun SplitBar(fraction: Float, first: Color, rest: Color) {
    Canvas(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape)) {
        val split = size.width * fraction.coerceIn(0f, 1f)
        drawRect(first, size = size.copy(width = split))
        drawRect(rest, topLeft = Offset(split, 0f), size = size.copy(width = size.width - split))
    }
}

@Composable
private fun LegendRow(color: Color, label: String, value: String) {
    Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

/** The month's net worth, a day at a time across its width, in the Stats chart's style: the line over a light tint. */
@Composable
private fun MonthLine(page: RecapPage.NetWorthMonth, month: YearMonth) {
    val line = MaterialTheme.colorScheme.primary
    val values = page.days.map { it.figures.netWorthCents }
    val low = values.min()
    val high = values.max()
    val lastDay = month.lastDay.day
    Column {
        Canvas(Modifier.fillMaxWidth().height(96.dp).clearAndSetSemantics { }) {
            val stroke = 3.dp.toPx()
            val span = (high - low).coerceAtLeast(1).toFloat()
            fun x(day: Int) = stroke / 2 + (day - 1f) / (lastDay - 1).coerceAtLeast(1) * (size.width - stroke)
            fun y(cents: Long) = if (high == low) size.height / 2 else stroke + (high - cents) / span * (size.height - 2 * stroke)
            if (page.days.size == 1) {
                drawCircle(line, stroke, Offset(x(page.days[0].date.day).coerceIn(stroke, size.width - stroke), y(page.days[0].figures.netWorthCents)))
                return@Canvas
            }
            val path = Path()
            page.days.forEachIndexed { i, d -> if (i == 0) path.moveTo(x(d.date.day), y(d.figures.netWorthCents)) else path.lineTo(x(d.date.day), y(d.figures.netWorthCents)) }
            val under = Path().apply {
                addPath(path)
                lineTo(x(page.days.last().date.day), size.height)
                lineTo(x(page.days.first().date.day), size.height)
                close()
            }
            drawPath(under, line.copy(alpha = 0.12f))
            drawPath(path, line, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Spacer(Modifier.height(6.dp))
        Row {
            val style = MaterialTheme.typography.labelSmall
            val grey = MaterialTheme.colorScheme.onSurfaceVariant
            Text(formatDate(month.firstDay.atTime(0, 0), "d MMM"), Modifier.weight(1f), style = style, color = grey)
            Text(formatDate(month.lastDay.atTime(0, 0), "d MMM"), style = style, color = grey)
        }
    }
}

@Composable
private fun ExtrasPage(page: RecapPage.Extras, month: YearMonth) {
    val hidden = LocalAmountsHidden.current
    page.biggest?.let { b -> BiggestCard(b, page.spentCents, page.rent, hidden) }
    val days = page.spendingDays
    val without = page.daysWithout
    if (days != null && without != null) {
        if (page.biggest != null) Spacer(Modifier.height(12.dp))
        SectionCard(title = "Days without spending") {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("$without", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                Text("of ${page.daysInMonth} days", Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(12.dp))
            MonthDots(days, page.daysInMonth, month)
        }
    }
}

/** The biggest expense, its share of the month's spending while amounts are hidden, and the rent it leaves out. */
@Composable
private fun BiggestCard(b: Biggest, spent: Long, rent: String?, hidden: Boolean) {
    SectionCard(title = "Biggest expense") {
        CategoryRow(
            b.icon, b.color, b.name,
            // An expense with no note is called by its category, which then isn't said twice.
            listOfNotNull(b.category.takeIf { it != b.name }, formatDate(b.date.atTime(0, 0), "d MMM")).joinToString(" · "),
            if (hidden) percent(b.cents * 100.0 / spent.coerceAtLeast(1), 0) else Money.format(b.cents),
        )
        val notes = listOfNotNull("Of the month's spending.".takeIf { hidden }, rent?.let { "Rent ($it) is left out." })
        if (notes.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(notes.joinToString(" "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * [month] as a grid of dots across the card, a week a row from Monday under the weekdays' initials in the phone's
 * language, with the [spending] days filled in the primary colour. Only a picture: the number above it says it.
 */
@Composable
private fun MonthDots(spending: Set<Int>, days: Int, month: YearMonth) {
    val filled = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceVariant
    val skip = month.firstDay.dayOfWeek.ordinal
    val rows = (skip + days + 6) / 7
    // A known Monday and the six days after it, named as the phone names them, as narrowly as it can.
    val initials = remember { (0..6).map { formatDate(LocalDate(2024, 1, 1).plus(it, DateTimeUnit.DAY).atTime(0, 0), "EEEEE") } }
    BoxWithConstraints(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
        // Two thirds of a column, up to 32 dp: about 32 dp on a 411 dp phone, smaller on a narrower one.
        val dot = minOf(maxWidth / 7 * 0.66f, 32.dp)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                initials.forEach {
                    Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            repeat(rows) { r ->
                Row {
                    repeat(7) { c ->
                        val day = r * 7 + c - skip + 1
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            if (day in 1..days) Box(Modifier.size(dot).clip(CircleShape).background(if (day in spending) filled else empty))
                        }
                    }
                }
            }
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(filled))
                Spacer(Modifier.width(6.dp))
                Text("A day with spending", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Confetti over the cover the first time [month] shows as good, after [celebrate] says so, unless the phone reduces
 * motion. [celebrate] is asked either way, once the recap is in front, so that with reduced motion the moment is spent too.
 */
@Composable
private fun ConfettiOnce(month: YearMonth, celebrate: () -> Boolean, still: Boolean, modifier: Modifier) {
    val burst = remember(month) { Animatable(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(month) {
        // Only once the recap is on screen and in front: never spent out of sight.
        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        if (celebrate() && !still) burst.animateTo(1f, tween(1600, easing = LinearEasing))
    }
    // Composed only while the burst is under way, and recomposed only as it starts and ends.
    val flying by remember(burst) { derivedStateOf { burst.value > 0f && burst.value < 1f } }
    if (flying) Confetti(month, burst::value, modifier)
}

/** One piece of confetti: where it starts across the screen, when it sets off, how it drifts, falls and spins. */
private class Piece(
    val x: Float, val delay: Float, val drift: Float, val speed: Float, val spin: Float,
    val width: Float, val height: Float, val dot: Boolean, val color: Color,
)

/** [CONFETTI] pieces falling down the screen as [progress] goes from 0 to 1, read only while drawing. */
@Composable
private fun Confetti(month: YearMonth, progress: () -> Float, modifier: Modifier) {
    val colors = chartColors()
    val pieces = remember(month, colors) {
        // Seeded by the month, so the same month always throws the same confetti.
        val random = Random(month.year * 12 + month.month.ordinal)
        List(CONFETTI) { i ->
            val dot = i % 3 == 2
            Piece(
                x = random.nextFloat(),
                delay = random.nextFloat() * 0.25f,
                drift = random.nextFloat() * 0.4f - 0.2f,
                speed = 0.6f + random.nextFloat() * 0.6f,
                spin = random.nextFloat() * 720f - 360f,
                width = if (dot) 4f else 8f + random.nextFloat() * 5f,
                height = if (dot) 4f else 4f + random.nextFloat() * 3f,
                dot = dot,
                color = colors[i % colors.size],
            )
        }
    }
    Canvas(modifier.clearAndSetSemantics { }) {
        val p = progress()
        for (piece in pieces) {
            val t = ((p - piece.delay) / (1 - piece.delay)).coerceIn(0f, 1f)
            val center = Offset((piece.x + piece.drift * t) * size.width, (-0.1f + piece.speed * t + 0.6f * t * t) * size.height)
            val alpha = if (t <= 0.7f) 1f else (1 - t) / 0.3f
            val w = piece.width.dp.toPx()
            val h = piece.height.dp.toPx()
            rotate(piece.spin * t, center) {
                if (piece.dot) drawCircle(piece.color, w / 2, center, alpha)
                else drawRect(piece.color, Offset(center.x - w / 2, center.y - h / 2), Size(w, h), alpha)
            }
        }
    }
}

private const val CONFETTI = 60
