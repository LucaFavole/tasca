package app.tasca

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import app.tasca.ui.StatsPage
import app.tasca.ui.NET_WORTH_ROUTE
import app.tasca.ui.TascaUi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.tasca.data.Ledger
import app.tasca.data.NetWorth
import app.tasca.data.NetWorthPoint
import app.tasca.domain.Money
import app.tasca.domain.NetWorthLine
import app.tasca.domain.NetWorthRange
import app.tasca.domain.netWorthSeries
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.LocalReduceMotion
import app.tasca.ui.formatDate
import app.tasca.ui.screens.EMPTY
import app.tasca.ui.screens.NetWorthCard
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atTime
import kotlinx.datetime.minus
import org.junit.Assume.assumeTrue
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The net worth chart on Stats' Net worth page, on made-up points: 420 days up to today, every seventh one missing so
 * that the day before carries over. PNGs, at two widths, light and dark, at 200 % text and in three colour themes,
 * are written only with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class NetWorthChartTest {
    private val today = today()
    private val span = 420

    /** A made-up day: cash that grows with a monthly wave, a monthly saving plan, and a gain that swings. */
    private fun figures(i: Int) = NetWorth(
        cashCents = 1_200_000L + i * 1_500L + (i % 30) * 4_000L,
        investedCents = 2_000_000L + (i / 30) * 50_000L,
        gainCents = (150_000 * sin(i / 40.0)).toLong() + i * 300L,
    )

    private val todays = figures(span - 1)
    /** Made-up points over [days] days up to today, every seventh one missing. */
    private fun pointsOver(days: Int) = (0 until days).filter { it % 7 != 3 }.map { i -> NetWorthPoint(today.minus(days - 1 - i, DateTimeUnit.DAY), figures(i)) }
    private val points = pointsOver(span)
    /** Every day the chart shows at All, carried over where a point is missing. */
    private val all = netWorthSeries(points, NetWorthRange.ALL, today)

    private fun ledger(withPoints: Boolean = true, days: Int = span): Ledger = inMemoryLedger().also { ledger ->
        runBlocking {
            ledger.ensureSeeded()
            if (withPoints) ledger.dao.insertPoints(pointsOver(days))
        }
    }

    /** Stats on its Net worth page, scrolled down to [to], the end of the card unless told otherwise. */
    private fun ComposeUiTest.stats(vm: AppViewModel, fontScale: Float = 1f, haptics: RecordedHaptics? = null, to: String = "Gain or loss") {
        showApp(vm, fontScale, haptics)
        waitFor("Expenses")
        openTab("Stats")
        waitFor("This month")
        openTab("Net worth")
        waitFor(to)
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText(to))
        waitForIdle()
    }

    private fun ComposeUiTest.count(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size

    /** The card's chip [label], a range or a line: the last of that name, as the page's own tab is also called Net worth. */
    private fun ComposeUiTest.chip(label: String) = onAllNodes(hasText(label) and isSelectable()).onLast()

    private fun ComposeUiTest.tapChip(label: String) = chip(label).performSemanticsAction(SemanticsActions.OnClick)

    private val chart = hasContentDescription("Net worth chart from", substring = true)

    private fun ComposeUiTest.top(matcher: SemanticsMatcher) = onNode(matcher).fetchSemanticsNode().boundsInRoot.top

    /** Where day [i] of [all] is across the chart, in its own pixels, while amounts are hidden and leave no room on the right. */
    private fun ComposeUiTest.xOf(i: Int): Float = onNode(chart).fetchSemanticsNode().size.width.toFloat() * i / all.lastIndex

    private fun longDate(date: LocalDate) = formatDate(date.atTime(0, 0), "d MMM yyyy")
    private fun axisDate(date: LocalDate) = formatDate(date.atTime(0, 0), "MMM yyyy")

    @Test fun theCardShowsTodayAndAllFourRanges() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        stats(AppViewModel(ledger(), tempSettings()))
        waitFor(Money.format(todays.netWorthCents))
        waitFor(longDate(today))
        assertEquals(1, count("1Y"), "the card's alone: Stats' own months stay on Spending")
        assertEquals(3, count("Net worth"), "the page's tab, the line's chip and its row: the card has no title")
        assertEquals(listOf(1, 1, 1), listOf(count("5Y"), count("10Y"), count("All")), "also while the points cover less than five years")
        waitFor(axisDate(all.first().date))

        tapChip("1Y")
        waitFor(axisDate(today.minus(1, DateTimeUnit.YEAR)))
        tapChip("10Y")
        // Over two years, the dates under the chart are years alone, evenly spaced.
        waitFor((today.year - 2).toString())
        assertEquals(0, count(axisDate(today.minus(10, DateTimeUnit.YEAR))))
        waitFor(longDate(today))
    }

    @Test fun aStoredRangeLongerThanThePointsShowsItsWholeSpan() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val settings = tempSettings()
        runBlocking { settings.update { it.copy(netWorthRange = NetWorthRange.FIVE_YEARS) } }
        val vm = AppViewModel(ledger(), settings)
        stats(vm)
        chip("5Y").assert(isSelected())
        waitFor((today.year - 2).toString())
        assertEquals(NetWorthRange.FIVE_YEARS, vm.netWorthRange.value)
    }

    @Test fun beforeTheFirstPointAFingerPicksTheFirstDay() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(), tempSettings())
        vm.setAmountsHidden(true)
        vm.setNetWorthRange(NetWorthRange.TEN_YEARS)
        stats(vm)
        waitFor(longDate(today))
        // Ten years across, and 420 days of points: the left edge is years before the first one.
        onNode(chart).performTouchInput { click(Offset(4f, centerY)) }
        waitFor(longDate(all.first().date))
    }

    @Test fun linesTurnOnAndOffAndTheLastOneOnStays() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val haptics = RecordedHaptics()
        val vm = AppViewModel(ledger(), tempSettings())
        stats(vm, haptics = haptics)
        assertEquals(setOf(NetWorthLine.NET_WORTH), vm.netWorthLines.value)
        assertEquals(1, count("Cash"), "only the chip while the line is off")

        tapChip("Cash")
        waitFor(Money.format(todays.cashCents))
        assertEquals(2, count("Cash"), "the chip and its row")

        tapChip("Net worth")
        waitUntil { vm.netWorthLines.value == setOf(NetWorthLine.CASH) }
        assertEquals(0, count(Money.format(todays.netWorthCents)))

        haptics.felt.clear()
        tapChip("Cash")
        waitForIdle()
        assertEquals(setOf(NetWorthLine.CASH), vm.netWorthLines.value, "the last line on stays")
        assertEquals(listOf(HapticFeedbackType.Reject), haptics.felt)
        assertEquals(2, count("Cash"))

        tapChip("Gain or loss")
        waitFor(Money.signed(todays.gainCents))
    }

    @Test fun theLinesAndTheRangeAreKeptForTheNextStart() {
        val settings = tempSettings()
        val ledger = ledger()
        val vm = AppViewModel(ledger, settings)
        vm.toggleNetWorthLine(NetWorthLine.INVESTED)
        vm.toggleNetWorthLine(NetWorthLine.NET_WORTH)
        vm.setNetWorthRange(NetWorthRange.YEAR)
        runBlocking { withTimeout(5_000) { settings.prefs.first { it.netWorthRange == NetWorthRange.YEAR && it.netWorthLines == setOf(NetWorthLine.INVESTED) } } }

        val next = AppViewModel(ledger, settings)
        assertEquals(setOf(NetWorthLine.INVESTED), next.netWorthLines.value)
        assertEquals(NetWorthRange.YEAR, next.netWorthRange.value)
    }

    @Test fun aFingerAlongTheChartShowsTheDayUnderItWithOneTickPerMonth() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val haptics = RecordedHaptics()
        val vm = AppViewModel(ledger(), tempSettings())
        vm.setAmountsHidden(true)
        stats(vm, haptics = haptics)
        waitFor(longDate(today))
        // The first of a month past the middle, and the days 20 before and after it: one new month apart.
        val newMonth = (all.size / 2 until all.size).first { all[it].date.day == 1 }
        val from = newMonth - 20
        val to = newMonth + 20
        haptics.felt.clear()

        onNode(chart).performTouchInput {
            down(Offset(xOf(from), centerY))
            var x = xOf(from)
            while (x < xOf(to)) {
                x = minOf(x + 1f, xOf(to))
                moveTo(Offset(x, centerY))
            }
        }
        waitForIdle()
        waitFor(longDate(all[to].date))
        assertEquals(listOf(HapticFeedbackType.SegmentTick), haptics.felt, "one tick for the one new month, not one a day or a pixel")
        png("net-worth-scrub")

        onNode(chart).performTouchInput { up() }
        waitFor(longDate(today))
    }

    @Test fun aTapHoldsADayAndASecondTapLetsItGo() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(), tempSettings())
        vm.setAmountsHidden(true)
        stats(vm)
        waitFor(longDate(today))
        onNode(chart).performTouchInput { click(Offset(xOf(100), centerY)) }
        waitFor(longDate(all[100].date))
        assertEquals(0, count(longDate(today)))
        onNode(chart).performTouchInput { click(Offset(xOf(100), centerY)) }
        waitFor(longDate(today))
    }

    @Test fun theFiguresKeepTheirHeightWhileAFingerRunsAlongTheChart() {
        for (scale in listOf(1f, 2f)) runDesktopComposeUiTest(720, 2400) {
            val vm = AppViewModel(ledger(), tempSettings())
            NetWorthLine.entries.forEach { if (it !in vm.netWorthLines.value) vm.toggleNetWorthLine(it) }
            stats(vm, fontScale = scale)
            val before = top(chart)
            onNode(chart).performTouchInput {
                down(Offset(right - 4f, centerY))
                for (x in listOf(0.8f, 0.6f, 0.4f, 0.2f, 0.05f)) moveTo(Offset(width * x, centerY))
            }
            waitForIdle()
            assertEquals(before, top(chart), "at ${(scale * 100).toInt()} %")
            onNode(chart).performTouchInput { up() }
        }
    }

    @Test fun hiddenAmountsKeepTheLinesAndShowNoAmount() {
        for (hidden in listOf(false, true)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = AppViewModel(ledger(), tempSettings())
            vm.setAmountsHidden(hidden)
            vm.toggleNetWorthLine(NetWorthLine.GAIN)
            stats(vm)
            waitFor(longDate(today))
            val gain = Money.signed(todays.gainCents)
            val net = Money.format(todays.netWorthCents)
            val description = onNode(chart).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().single()
            if (hidden) {
                waitFor("Amount hidden")
                assertEquals(0, count(gain))
                assertEquals(0, count(net))
                assertFalse(Money.symbol() in description, description)
                png("net-worth-hidden")
            } else {
                // The same figures show, and are read, while amounts aren't hidden: the checks above look for real ones.
                assertEquals(1, count(gain))
                assertEquals(1, count(net))
                assertTrue(net in description, description)
            }
        }
    }

    /** The app's link, from a cold start and while Stats shows Spending, opens the Net worth page, which Stats then opens on. */
    @Test fun theWidgetsLinkOpensTheNetWorthPage() {
        for (cold in listOf(true, false)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = AppViewModel(ledger(), tempSettings())
            val link = mutableStateOf<String?>(if (cold) NET_WORTH_ROUTE else null)
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP)) { TascaUi(vm, NoPlatform, link) }
            }
            if (!cold) {
                waitFor("Expenses")
                openTab("Stats")
                waitFor("This month")
                link.value = NET_WORTH_ROUTE
            }
            waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Gain or loss") and isSelectable()).fetchSemanticsNodes().isNotEmpty() }
            waitForIdle()
            onNode(hasText("Net worth") and isTab).assertIsSelected()
            onNode(hasText("Spending") and isTab).assertIsNotSelected()
            assertEquals(0, count("This month"), "cold: $cold")
            chip("10Y").assertIsDisplayed()
            onNode(hasText("Gain or loss") and isSelectable()).assertIsDisplayed()
            assertEquals(null, link.value, "the link is followed once")
            assertEquals(StatsPage.NET_WORTH, vm.statsPage.value)
        }
    }

    @Test fun withNoPointTheCardSaysWhenTheChartStarts() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        stats(AppViewModel(ledger(withPoints = false), tempSettings()), to = EMPTY)
        waitFor(EMPTY)
        png("net-worth-empty")
    }

    /** With the chart off, Stats is one page, as before it had pages, also when Net worth was the page last shown. */
    @Test fun withTheFlagOffStatsIsOnePageWithNoCard() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        Features.netWorthChart = false
        try {
            val settings = tempSettings()
            runBlocking { settings.update { it.copy(statsPage = StatsPage.NET_WORTH) } }
            showApp(AppViewModel(ledger(), settings))
            waitFor("Expenses")
            openTab("Stats")
            waitFor("This month")
            assertEquals(0, onAllNodes(hasText("Spending") and isTab).fetchSemanticsNodes().size, "no pages")
            onNodeWithContentDescription("Settings").assertExists()
            waitFor("3M")
            val list = onNode(hasScrollToIndexAction())
            list.performScrollToIndex(list.fetchSemanticsNode().config[SemanticsProperties.CollectionInfo].rowCount - 1)
            waitForIdle()
            assertEquals(0, count("Net worth"))
        } finally {
            Features.netWorthChart = true
        }
    }

    /** The card alone, as Stats lays it out, at the frame after all four lines are turned on and when it has settled. */
    private fun ComposeUiTest.lineChange(reduceMotion: Boolean): Pair<List<Int>, List<Int>> {
        var lines by mutableStateOf(setOf(NetWorthLine.NET_WORTH))
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, 1f)) {
                TascaTheme(ThemeMode.LIGHT) {
                    CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                        Box(Modifier.width(411.dp).padding(16.dp)) { NetWorthCard(points, lines, NetWorthRange.ALL, {}, {}) }
                    }
                }
            }
        }
        waitForIdle()
        mainClock.autoAdvance = false
        lines = NetWorthLine.entries.toSet()
        mainClock.advanceTimeByFrame()
        val first = pixels()
        mainClock.advanceTimeBy(2_000)
        return first to pixels()
    }

    @Test fun linesTurnedOnEaseInAndAtOnceWithReduceMotion() {
        runDesktopComposeUiTest(900, 1600) {
            val (first, settled) = lineChange(reduceMotion = false)
            assertNotEquals(first, settled, "the lines ease in")
        }
        runDesktopComposeUiTest(900, 1600) {
            val (first, settled) = lineChange(reduceMotion = true)
            assertEquals(first, settled, "at once")
        }
    }

    /**
     * The card at 411 and 360 dp, light and dark, at 100 % and 200 % text, with some sets of lines; and with all four
     * lines in the themes whose own colour is close to a chart colour.
     */
    @Test fun screenshots() {
        assumeTrue("only with -Pscreenshots", shots != null)
        val sizes = listOf(411 to 914, 360 to 640)
        val lineSets = listOf(setOf(NetWorthLine.NET_WORTH), NetWorthLine.entries.toSet(), setOf(NetWorthLine.CASH, NetWorthLine.INVESTED))
        fun ComposeUiTest.card(vm: AppViewModel, lines: Set<NetWorthLine>, scale: Float) {
            NetWorthLine.entries.filter { it in lines }.forEach { if (it !in vm.netWorthLines.value) vm.toggleNetWorthLine(it) }
            if (NetWorthLine.NET_WORTH !in lines) vm.toggleNetWorthLine(NetWorthLine.NET_WORTH)
            stats(vm, fontScale = scale)
            // The card at the top of the screen, as far down as it fits.
            val list = onNode(hasScrollToIndexAction())
            list.performScrollToIndex(list.fetchSemanticsNode().config[SemanticsProperties.CollectionInfo].rowCount - 1)
            waitForIdle()
            waitFor(longDate(today))
        }
        for ((width, height) in sizes) for (dark in listOf(false, true)) for (scale in listOf(1f, 2f)) for ((n, lines) in lineSets.withIndex()) {
            if (n > 0 && scale == 2f && dark) continue
            runDesktopComposeUiTest((width * PX_PER_DP).toInt(), (height * PX_PER_DP).toInt()) {
                val vm = AppViewModel(ledger(), tempSettings())
                vm.setTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
                card(vm, lines, scale)
                png("net-worth-$width-${if (dark) "dark" else "light"}-${(scale * 100).toInt()}-${lines.joinToString("+") { it.name.lowercase() }}")
            }
        }
        for (theme in listOf(ColorTheme.MIDNIGHT, ColorTheme.PROFESSIONAL, ColorTheme.FOREST)) for (dark in listOf(false, true)) {
            if (theme.darkOnly && !dark) continue
            runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
                val vm = AppViewModel(ledger(), tempSettings())
                vm.setTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
                vm.setColors(theme)
                card(vm, NetWorthLine.entries.toSet(), 1f)
                png("net-worth-theme-${theme.name.lowercase()}-${if (dark) "dark" else "light"}")
            }
        }
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = AppViewModel(ledger(), tempSettings())
            vm.setTheme(ThemeMode.LIGHT)
            card(vm, NetWorthLine.entries.toSet(), 1f)
            tapChip("1Y")
            waitFor(axisDate(today.minus(1, DateTimeUnit.YEAR)))
            png("net-worth-411-light-100-1y")
        }
        // Five and ten years across, with 420 days of points: the line starts partway, with nothing before it.
        for (label in listOf("5Y", "10Y")) for ((width, height) in sizes) for (lines in listOf(setOf(NetWorthLine.NET_WORTH), NetWorthLine.entries.toSet())) {
            if (width == 360 && lines.size > 1) continue
            runDesktopComposeUiTest((width * PX_PER_DP).toInt(), (height * PX_PER_DP).toInt()) {
                val vm = AppViewModel(ledger(), tempSettings())
                vm.setTheme(ThemeMode.LIGHT)
                card(vm, lines, 1f)
                tapChip(label)
                waitForIdle()
                png("net-worth-$width-light-100-${label.lowercase()}-${if (lines.size == 1) "net_worth" else "all"}")
            }
        }
        // All, with about three years of points: years alone under the chart.
        for ((width, height) in sizes) for (scale in listOf(1f, 2f)) {
            runDesktopComposeUiTest((width * PX_PER_DP).toInt(), (height * PX_PER_DP).toInt()) {
                val vm = AppViewModel(ledger(days = 3 * 365 + 40), tempSettings())
                vm.setTheme(ThemeMode.LIGHT)
                card(vm, setOf(NetWorthLine.NET_WORTH), scale)
                png("net-worth-$width-light-${(scale * 100).toInt()}-all-3y")
            }
        }
    }
}
