package app.tasca

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import app.tasca.data.Ledger
import app.tasca.data.NetWorth
import app.tasca.data.NetWorthPoint
import app.tasca.domain.Money
import app.tasca.domain.NetWorthLine
import app.tasca.domain.NetWorthRange
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.formatDate
import app.tasca.ui.screens.EMPTY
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
import kotlin.test.assertTrue

/**
 * The net worth chart at the top of Stats, on made-up points: 420 days up to today, every seventh one missing so that
 * the day before carries over. PNGs, at two widths, light and dark and at 200 % text, are written only with
 * -Pscreenshots=<folder>.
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

    private fun ledger(points: Boolean = true): Ledger = inMemoryLedger().also { ledger ->
        runBlocking {
            ledger.ensureSeeded()
            if (points) ledger.dao.insertPoints((0 until span).filter { it % 7 != 3 }.map { i ->
                NetWorthPoint(today.minus(span - 1 - i, DateTimeUnit.DAY), figures(i))
            })
        }
    }

    private fun ComposeUiTest.stats(vm: AppViewModel, fontScale: Float = 1f, haptics: RecordedHaptics? = null) {
        showApp(vm, fontScale, haptics)
        waitFor("Expenses")
        openTab("Stats")
        waitFor("Net worth")
    }

    private fun ComposeUiTest.count(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size

    /** Taps the card's chip [label]; Stats' own ranges, above the card, have a "1Y" too. */
    private fun ComposeUiTest.tapChip(label: String) =
        onAllNodes(hasText(label) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).onLast()
            .performSemanticsAction(SemanticsActions.OnClick)

    private val chart = hasContentDescription("Net worth from", substring = true)

    private fun longDate(date: LocalDate) = formatDate(date.atTime(0, 0), "d MMM yyyy")
    private fun axisDate(date: LocalDate) = formatDate(date.atTime(0, 0), "MMM yyyy")

    @Test fun theCardShowsTodayAndOnlyTheRangesThePointsReachPast() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        stats(AppViewModel(ledger(), tempSettings()))
        waitFor(Money.format(todays.netWorthCents))
        waitFor(longDate(today))
        assertEquals(2, count("1Y"), "Stats' months and the card's")
        assertEquals(1, count("All"))
        assertEquals(0, count("5Y"))
        val first = today.minus(span - 1, DateTimeUnit.DAY)
        waitFor(axisDate(first))

        tapChip("1Y")
        waitFor(axisDate(today.minus(1, DateTimeUnit.YEAR)))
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

    @Test fun aFingerAlongTheChartShowsThatDayWithATick() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val haptics = RecordedHaptics()
        stats(AppViewModel(ledger(), tempSettings()), haptics = haptics)
        waitFor(longDate(today))
        haptics.felt.clear()

        onNode(chart).performTouchInput {
            down(Offset(right - 4f, centerY))
            moveTo(center)
        }
        waitForIdle()
        assertEquals(0, count(longDate(today)), "an earlier day")
        assertTrue(HapticFeedbackType.SegmentTick in haptics.felt)
        png("net-worth-scrub")

        onNode(chart).performTouchInput { up() }
        waitFor(longDate(today))
    }

    @Test fun hiddenAmountsKeepTheLinesAndShowNoAmount() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(), tempSettings())
        vm.setAmountsHidden(true)
        vm.toggleNetWorthLine(NetWorthLine.GAIN)
        stats(vm)
        waitFor(longDate(today))
        waitFor("Amount hidden")
        val nets = (0 until span).map { figures(it).netWorthCents }
        for (amount in listOf(Money.format(todays.netWorthCents), Money.signed(todays.gainCents), Money.format(nets.max(), true), Money.format(nets.min(), true))) {
            assertEquals(0, count(amount), amount)
        }
        val description = onNode(chart).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().single()
        assertFalse(Money.symbol() in description, description)
        png("net-worth-hidden")
    }

    @Test fun withNoPointTheCardSaysWhenTheChartStarts() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        stats(AppViewModel(ledger(points = false), tempSettings()))
        waitFor(EMPTY)
        png("net-worth-empty")
    }

    @Test fun withTheFlagOffStatsHasNoCard() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        Features.netWorthChart = false
        try {
            showApp(AppViewModel(ledger(), tempSettings()))
            waitFor("Expenses")
            openTab("Stats")
            waitFor("This month")
            assertEquals(0, count("Net worth"))
        } finally {
            Features.netWorthChart = true
        }
    }

    /** The card at 411 and 360 dp, light and dark, at 100 % and 200 % text, with some sets of lines. */
    @Test fun screenshots() {
        assumeTrue("only with -Pscreenshots", shots != null)
        val sizes = listOf(411 to 914, 360 to 640)
        val lineSets = listOf(
            setOf(NetWorthLine.NET_WORTH),
            NetWorthLine.entries.toSet(),
            setOf(NetWorthLine.CASH, NetWorthLine.INVESTED),
        )
        for ((width, height) in sizes) for (dark in listOf(false, true)) for (scale in listOf(1f, 2f)) for ((n, lines) in lineSets.withIndex()) {
            if (n > 0 && scale == 2f && dark) continue
            runDesktopComposeUiTest((width * PX_PER_DP).toInt(), (height * PX_PER_DP).toInt()) {
                val vm = AppViewModel(ledger(), tempSettings())
                vm.setTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
                NetWorthLine.entries.filter { it in lines }.forEach { if (it !in vm.netWorthLines.value) vm.toggleNetWorthLine(it) }
                if (NetWorthLine.NET_WORTH !in lines) vm.toggleNetWorthLine(NetWorthLine.NET_WORTH)
                stats(vm, fontScale = scale)
                waitFor(longDate(today))
                png("net-worth-$width-${if (dark) "dark" else "light"}-${(scale * 100).toInt()}-${lines.joinToString("+") { it.name.lowercase() }}")
            }
        }
    }
}
