package app.tasca

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import app.tasca.data.Account
import app.tasca.data.Holding
import app.tasca.data.Ledger
import app.tasca.domain.Money
import app.tasca.domain.Pillar
import app.tasca.domain.PillarTargets
import app.tasca.domain.Target
import app.tasca.domain.today
import app.tasca.ui.screens.format
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import app.tasca.ui.AppViewModel
import app.tasca.ui.Settings
import app.tasca.ui.StatsPage
import app.tasca.ui.components.chartColors
import app.tasca.ui.screens.chartColor
import app.tasca.ui.screens.inkOn
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Pillars page in Stats, on the plan's worked example (made up): the switch in Settings that adds it, the pillars
 * with their amounts or, while amounts are hidden, their shares, what fills a pillar, and large text. PNGs, light and
 * dark, at 100 % and 200 % text, with amounts shown and hidden, are written only with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class PillarsPageTest {
    private val today = today()

    private fun ledger(savings: Long = 14_800_00): Ledger = inMemoryLedger().also { runBlocking { it.seedPillars(today, savings) } }

    private fun eur(cents: Long) = Money.format(cents, true)

    private fun ComposeUiTest.count(text: String, substring: Boolean = false) =
        onAllNodesWithText(text, substring, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun ComposeUiTest.tapIcon(description: String) = onNodeWithContentDescription(description).performSemanticsAction(SemanticsActions.OnClick)

    private fun ComposeUiTest.hasPillarsPage() = onAllNodes(hasText("Pillars") and isTab).fetchSemanticsNodes().isNotEmpty()

    /** A view model with the pillars on, on the Pillars page. */
    private fun pillarsOn(ledger: Ledger = ledger(), settings: Settings = tempSettings()) = AppViewModel(ledger, settings).apply {
        setPillars(true)
        setStatsPage(StatsPage.PILLARS)
    }

    private fun ComposeUiTest.stats(vm: AppViewModel, fontScale: Float = 1f) {
        showApp(vm, fontScale)
        waitFor("Expenses")
        openTab("Stats")
    }

    /** Scrolls the page's list to each of its rows in turn, running [check] at each. */
    private fun ComposeUiTest.eachRow(check: () -> Unit) {
        val list = onNode(hasScrollToIndexAction())
        val rows = list.fetchSemanticsNode().config[SemanticsProperties.CollectionInfo].rowCount
        for (i in 0 until rows) {
            list.performScrollToIndex(i)
            waitForIdle()
            check()
        }
    }

    @Test fun theSwitchInSettingsAddsThePillarsPageAndTakesItAway() {
        val settings = tempSettings()
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = AppViewModel(ledger(), settings)
            assertFalse(vm.pillarsOn.value, "off until turned on")
            stats(vm)
            waitFor("This month")
            assertFalse(hasPillarsPage())

            tapIcon("Settings")
            waitFor("Appearance")
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Four pillars"))
            waitFor("as Paolo Coletti suggests", substring = true)
            // The switch on the Four pillars row: the one whose middle is nearest the row's name.
            val name = onNodeWithText("Four pillars").fetchSemanticsNode().boundsInRoot.center.y
            val switches = onAllNodes(isToggleable())
            val switch = switches[switches.fetchSemanticsNodes().withIndex().minBy { abs(it.value.boundsInRoot.center.y - name) }.index]
            switch.assertIsOff().performSemanticsAction(SemanticsActions.OnClick)
            waitUntil(timeoutMillis = 5_000) { vm.pillarsOn.value }

            tapIcon("Back")
            waitUntil(timeoutMillis = 10_000) { hasPillarsPage() }
            openTab("Pillars")
            waitFor("Your money in pillars")
            onNode(hasText("Pillars") and isTab).assertIsSelected()

            // Off again: the page goes, and Stats shows Spending.
            vm.setPillars(false)
            waitFor("This month")
            assertFalse(hasPillarsPage())
            assertEquals(0, count("Your money in pillars"))
        }
        runBlocking { withTimeout(5_000) { settings.prefs.first { !it.pillars && it.statsPage == StatsPage.PILLARS } } }
    }

    @Test fun thePageSortsTheWorkedExample() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        stats(pillarsOn())
        waitFor("Your money in pillars")
        waitFor(eur(47_800_00))
        val seen = mutableSetOf<String>()
        eachRow {
            onAllNodes(hasText("", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
                .flatMap { it.config.getOrElse(SemanticsProperties.Text) { emptyList() } }.forEach { seen += it.text }
        }
        for (text in listOf(
            "Liquidity", eur(5_850_00), "of ${eur(5_850_00)} · 3 months",
            "Emergency fund", eur(11_700_00), "of ${eur(11_700_00)} · 6 months",
            "Planned expenses", "Known costs within 10 years, such as a car or a wedding.",
            "Long-term", eur(22_800_00), "what is left",
            "Idle cash", eur(7_450_00), "Invest it, or keep it for a goal.",
            "Where each one counts", "Targets and choices", "Full",
        )) assertTrue(text in seen, "\"$text\" is on the page")
        // The summary keeps the total, the bar and its legend; a card, its figures; where each one counts stays closed.
        for (gone in listOf("Targets use", "next savings", "short while", "in accounts", "World ETF", "Account ·")) {
            assertTrue(seen.none { gone in it }, "nothing says \"$gone\"")
        }
    }

    @Test fun whereEachOneCountsOpensWithATapAndSaysWhetherItIsOpen() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        stats(pillarsOn())
        waitFor("Your money in pillars")
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Where each one counts"))
        fun toggle() = onNode(hasText("Where each one counts") and hasClickAction())
        toggle().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        toggle().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        assertEquals(0, count("Account · Liquidity, Emergency fund, Idle"), "closed at first")
        toggle().performSemanticsAction(SemanticsActions.OnClick)
        waitFor("Account · Liquidity, Emergency fund, Idle")
        toggle().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
        for (text in listOf(
            "The first account in your list with money, so it is your everyday account: it fills Liquidity first. " +
                "Pick a default account for expenses in Settings to choose another.",
            "Its fund data says it holds cash (extraETF): it counts in the emergency fund and, once that's full, in planned expenses, never in Liquidity.",
        )) {
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
            assertEquals(1, count(text), text)
        }
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Where each one counts"))
        toggle().performSemanticsAction(SemanticsActions.OnClick)
        waitUntil(timeoutMillis = 10_000) { count("Account · Liquidity, Emergency fund, Idle") == 0 }
    }

    @Test fun aTapOnAPillarShowsWhatFillsIt() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        stats(pillarsOn())
        waitFor("Your money in pillars")
        onNodeWithText("Emergency fund").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("What fills it")
        for (text in listOf(
            "${eur(11_700_00)} of ${eur(11_700_00)} · 6 months",
            "Money market ETF · counted as cash", eur(6_000_00),
            "Savings · account", eur(5_700_00),
            "${eur(5_700_00)} of its ${eur(14_800_00)}: ${eur(1_650_00)} is in Liquidity and ${eur(7_450_00)} is idle.",
            "The emergency fund takes every money market fund first, and keeps what planned expenses don't need, even beyond its target; " +
                "if they fall short, your accounts' cash fills the rest, in the order of your list, your everyday account last.",
        )) assertEquals(1, count(text), text)
    }

    @Test fun withAmountsHiddenThePageShowsSharesOnly() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = pillarsOn(ledger(savings = 6_000_00))
        vm.setAmountsHidden(true)
        stats(vm)
        waitFor("Your money in pillars")
        eachRow { assertEquals(0, count("€", substring = true), "no amount on the page") }
        // The summary, Liquidity, then the emergency fund.
        onNode(hasScrollToIndexAction()).performScrollToIndex(2)
        waitForIdle()
        onNodeWithText("Emergency fund").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("What fills it")
        assertEquals(0, count("€", substring = true), "no amount in what fills it")
        // 10.350 € of 11.700 €: the money market ETF's 6.000 € and 4.350 € of Savings' 6.000 €, whose other 1.650 € is in Liquidity.
        for (text in listOf("88% of 6 months", "73% of it; the rest is in Liquidity.")) assertEquals(1, count(text), text)
        onNode(hasText("Money market ETF · counted as cash") and hasText("58%")).assertExists()
        onNode(hasText("Savings · account") and hasText("42%")).assertExists()
    }

    /** A fund known only by a name that says money market, which the page asks about. */
    private fun ledgerWithASwap(): Ledger = ledger(savings = 6_000_00).also { ledger ->
        runBlocking {
            val broker = ledger.dao.accounts().single { it.name == "Broker" }
            ledger.saveAccount(broker.copy(initialCents = broker.initialCents + 3_000_00))
            ledger.dao.upsertHolding(Holding(accountId = broker.id, symbol = "SWAP", name = "EUR Overnight Rate Swap", quantity = 10.0, investedCents = 3_000_00))
        }
    }

    @Test fun aFundThatMayBeCashIsAskedAboutInOneLine() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        stats(pillarsOn(ledgerWithASwap()))
        waitFor("EUR Overnight Rate Swap may be cash")
        assertEquals(1, count("It's cash"))
        assertEquals(1, count("It isn't"))
        for (gone in listOf("Its name says", "may fill", "short while")) assertEquals(0, count(gone, substring = true), gone)
    }

    @Test fun answeringThatAFundIsCashSettlesItForEveryAccountHoldingIt() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val ledger = ledgerWithASwap()
        stats(pillarsOn(ledger))
        waitFor("may be cash", substring = true)
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("It's cash"))
        onNodeWithText("It's cash").performSemanticsAction(SemanticsActions.OnClick)
        waitUntil(timeoutMillis = 10_000) { count("may be cash", substring = true) == 0 }
        assertEquals(true, runBlocking { ledger.dao.fund("SWAP")!!.typed.cashLike })
    }

    @Test fun answeringThatAFundIsntCashKeepsItLongTermAndAsksNoMore() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val ledger = ledgerWithASwap()
        stats(pillarsOn(ledger))
        waitFor("may be cash", substring = true)
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("It isn't"))
        onNodeWithText("It isn't").performSemanticsAction(SemanticsActions.OnClick)
        waitUntil(timeoutMillis = 10_000) { count("may be cash", substring = true) == 0 }
        assertEquals(false, runBlocking { ledger.dao.fund("SWAP")!!.typed.cashLike })
    }

    @Test fun aFundHeldInTwoAccountsIsAskedAboutOnce() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val ledger = ledgerWithASwap().also { ledger ->
            runBlocking {
                val bank = ledger.saveAccount(Account(name = "Bank", color = 0, initialCents = 2_000_00))
                ledger.dao.upsertHolding(Holding(accountId = bank, symbol = "SWAP", name = "EUR Overnight Rate Swap", quantity = 5.0, investedCents = 2_000_00))
            }
        }
        stats(pillarsOn(ledger))
        waitFor("may be cash", substring = true)
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("It's cash"))
        assertEquals(1, count("It's cash"), "one answer for the fund")
        onNodeWithText("It's cash").performSemanticsAction(SemanticsActions.OnClick)
        waitUntil(timeoutMillis = 10_000) { count("may be cash", substring = true) == 0 }
    }

    @Test fun theMayBeCashCardKeepsItsWordsWholeOnANarrowPhoneAtLargeText() = runDesktopComposeUiTest((360 * PX_PER_DP).toInt(), (640 * PX_PER_DP).toInt()) {
        stats(pillarsOn(ledgerWithASwap()), fontScale = 2f)
        // The card comes after the summary, below the first screen at this size; each row is scrolled to in turn.
        waitFor("Your money in pillars")
        var seen = false
        eachRow {
            assertEquals(emptyList(), brokenWords())
            if (count("EUR Overnight Rate Swap may be cash") > 0) seen = true
        }
        assertTrue(seen, "the card was on screen at some row")
    }

    @Test fun aTargetTypedAsAnAmountSaysNoMonths() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = pillarsOn()
        vm.setPillarTargets(PillarTargets(liquidity = Target.Amount(4_000_00)))
        stats(vm)
        waitFor("of ${eur(4_000_00)}")
        assertEquals(1, count("of ${eur(11_700_00)} · 6 months"), "the emergency fund's target is still in months")
        assertEquals(0, count("null", substring = true))
        vm.setAmountsHidden(true)
        waitFor("of its target")
        assertEquals(0, count("null", substring = true))
    }

    @Test fun aOneMonthTargetSaysMonthInTheSingular() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = pillarsOn()
        vm.setPillarTargets(PillarTargets(liquidity = Target.Months(1)))
        stats(vm)
        waitFor("of ${eur(1_950_00)} · 1 month")
        onNode(hasText("of ${eur(1_950_00)} · 1 month") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        waitFor("What fills it")
        assertEquals(1, count(" of ${eur(1_950_00)} · 1 month", substring = true), "what fills it says the target too")
        vm.setAmountsHidden(true)
        waitFor("of 1 month")
        assertEquals(1, count("% of 1 month", substring = true), "what fills it, with amounts hidden")
        assertEquals(0, count("1 months", substring = true))
    }

    @Test fun withNothingToSortThePageSaysSo() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        // Main at zero and no investments.
        val ledger = inMemoryLedger().also { runBlocking { it.ensureSeeded() } }
        stats(pillarsOn(ledger))
        waitFor("Nothing to sort yet: an account's balance or an investment shows here, in its pillar.")
        assertEquals(0, count("Your money in pillars"))
    }

    /** Each pillar's number stands out from its disc by 4.5:1 or more, in light and dark. */
    @Test fun theDigitsOnTheDiscsAreReadable() {
        for (surface in listOf(Color.White, Color.Black)) for (p in Pillar.entries) {
            val disc = chartColors(surface)[p.chartColor]
            val (lighter, darker) = listOf(disc.luminance(), inkOn(disc).luminance()).sortedDescending()
            val contrast = (lighter + 0.05f) / (darker + 0.05f)
            assertTrue(contrast >= 4.5f, "$p on a ${if (surface == Color.White) "light" else "dark"} card: $contrast:1")
        }
    }

    @Test fun theSwitchKeepsItsWordsWholeOnANarrowPhoneAtLargeText() = runDesktopComposeUiTest((360 * PX_PER_DP).toInt(), (640 * PX_PER_DP).toInt()) {
        showApp(AppViewModel(ledger(), tempSettings()), fontScale = 2f)
        waitFor("Expenses")
        tapIcon("Settings")
        // Settings' first cards fill the screen at this size, so wait for its way back rather than a card further down.
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithContentDescription("Back").fetchSemanticsNodes().isNotEmpty() }
        for (part in listOf("Four pillars", "Off: Stats has no Pillars page.")) {
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText(part, substring = true))
            waitForIdle()
            assertEquals(emptyList(), brokenWords(), part)
        }
    }

    @Test fun withTheFeatureOffThereIsNoSwitchAndNoPage() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        Features.pillars = false
        try {
            val vm = pillarsOn()
            stats(vm)
            waitFor("This month")
            assertFalse(hasPillarsPage())
            tapIcon("Settings")
            waitFor("Appearance")
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Vibration"))
            assertEquals(0, count("Four pillars"))
        } finally {
            Features.pillars = true
        }
    }

    @Test fun theSwitchGoesInTheBackup() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val backup = AtomicReference<ByteArray?>()
        pillarsOn().exportExcel { backup.set(it); true }
        waitUntil(timeoutMillis = 10_000) { backup.get() != null }
        val settings = tempSettings()
        val vm = AppViewModel(inMemoryLedger(), settings)
        assertFalse(vm.pillarsOn.value)
        vm.importExcel { backup.get()!! }
        waitUntil(timeoutMillis = 10_000) { vm.pillarsOn.value }
        runBlocking { withTimeout(5_000) { settings.prefs.first { it.pillars } } }
    }

    /**
     * On a 360 dp phone at 200 % text, the three pages' names shrink rather than break, and no word of the page, of
     * Where each one counts opened, or of what fills a pillar breaks.
     */
    @Test fun thePageKeepsItsWordsWholeOnANarrowPhoneAtLargeText() = runDesktopComposeUiTest((360 * PX_PER_DP).toInt(), (640 * PX_PER_DP).toInt()) {
        stats(pillarsOn(ledger(savings = 6_000_00)), fontScale = 2f)
        waitFor("Your money in pillars")
        for (label in listOf("Spending", "Net worth", "Pillars")) assertWhole(hasText(label), "the $label page's name")
        eachRow { assertEquals(emptyList(), brokenWords()) }
        // Where each one counts, opened and read a screen at a time: it is taller than one at this size.
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Where each one counts"))
        onNode(hasText("Where each one counts") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        waitFor("Account · Liquidity, Emergency fund")
        repeat(12) {
            assertEquals(emptyList(), brokenWords(), "where each one counts")
            onNode(hasScrollToIndexAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 500f) }
            waitForIdle()
        }
        // The summary, Liquidity, then the emergency fund.
        onNode(hasScrollToIndexAction()).performScrollToIndex(2)
        waitForIdle()
        onNodeWithText("Emergency fund").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("What fills it")
        waitForIdle()
        assertEquals(emptyList(), brokenWords(), "what fills it")
    }

    /** The worked example with its two goals. */
    private fun withGoals(): Ledger = inMemoryLedger().also { runBlocking { it.seedPillars(today, goals = true) } }

    /** [months] from now, as the card writes a goal's month, on one line. */
    private fun month(months: Int) = today.yearMonth.plus(months, DateTimeUnit.MONTH).format("MMM yyyy").replace(' ', '\u00A0')

    /** Brings the Planned expenses card, with its goals, into view. */
    private fun ComposeUiTest.toPlanned() {
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Long-term"))
        waitForIdle()
    }

    @Test fun plannedExpensesListTheGoalsInOrderWithHowMuchOfEachTheyHold() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        stats(pillarsOn(withGoals()))
        waitFor("Your money in pillars")
        toPlanned()
        for (text in listOf(
            "of ${eur(21_000_00)}", "${eur(13_550_00)} to go",
            "1. Wedding · ${month(WEDDING_IN)}", "${eur(7_450_00)} of ${eur(12_000_00)}",
            "2. New car · ${month(CAR_IN)}", "${eur(0)} of ${eur(9_000_00)}",
        )) waitFor(text)
        assertEquals(0, count("Idle cash"), "the goals take the cash that was idle")
        assertEquals(0, count("Known costs within 10 years, such as a car or a wedding."))

        onNodeWithText("What fills it").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("${eur(7_450_00)} of its ${eur(14_800_00)}", substring = true)
    }

    @Test fun aTapOnPlannedExpensesOpensTheGoalsWithHowMuchOfEachIsCovered() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        stats(pillarsOn(withGoals()))
        waitFor("Your money in pillars")
        toPlanned()
        onNodeWithText("Planned expenses").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("${eur(7_450_00)} covered")
        waitFor("Not covered yet")
        assertEquals(1, count("Add a goal"))
        assertEquals(0, count("New goal"), "a tap on the card opens the goals, not a new one")
    }

    @Test fun thePlannedCardKeepsItsWordsWholeOnANarrowPhoneAtLargeText() = runDesktopComposeUiTest((360 * PX_PER_DP).toInt(), (640 * PX_PER_DP).toInt()) {
        stats(pillarsOn(withGoals()), fontScale = 2f)
        waitFor("Your money in pillars")
        eachRow { assertEquals(emptyList(), brokenWords()) }
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("What fills it"))
        waitForIdle()
        onNodeWithText("What fills it").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("${eur(7_450_00)} of ${eur(21_000_00)}")
        waitForIdle()
        assertEquals(emptyList(), brokenWords(), "what fills Planned expenses")
    }

    @Test fun withNoGoalsPlannedExpensesOfferToAddOne() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        stats(pillarsOn())
        waitFor("Your money in pillars")
        toPlanned()
        waitFor("Known costs within 10 years, such as a car or a wedding.")
        onNodeWithText("Add a goal").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("New goal")
    }

    @Test fun withAmountsHiddenTheGoalsShowHowMuchOfEachIsCoveredInPercent() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = pillarsOn(withGoals())
        vm.setAmountsHidden(true)
        stats(vm)
        waitFor("Your money in pillars")
        toPlanned()
        // 7.450 € of 21.000 €, of 12.000 € and of 9.000 €.
        for (text in listOf("35%", "of the goals", "To go", "62%", "0%")) waitFor(text)
        assertEquals(0, count(eur(7_450_00), substring = true))
    }

    @Test fun goalsScreenshots() {
        assumeTrue("only with -Pscreenshots", shots != null)
        for (dark in listOf(false, true)) for (scale in listOf(1f, 2f)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = pillarsOn(withGoals())
            vm.setTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
            stats(vm, scale)
            waitFor("Your money in pillars")
            // At large text the card is taller than the screen: its top, with the goals below.
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Planned expenses"))
            waitForIdle()
            val name = "${if (dark) "dark" else "light"}-${(scale * 100).toInt()}"
            png("pillars-planned-$name")
            onNodeWithText("Planned expenses").performSemanticsAction(SemanticsActions.OnClick)
            waitFor("Not covered yet")
            waitForIdle()
            png("goals-covered-$name")
        }
    }

    /** A picture of the page: the worked example, or with the emergency fund [short]; [sheet] opens what fills it. */
    private class Shot(val short: Boolean, val dark: Boolean, val scale: Float, val hidden: Boolean, val sheet: Boolean)

    @Test fun screenshots() {
        assumeTrue("only with -Pscreenshots", shots != null)
        val wanted = listOf(
            Shot(short = false, dark = false, scale = 1f, hidden = false, sheet = true),
            Shot(short = false, dark = true, scale = 1f, hidden = false, sheet = true),
            Shot(short = false, dark = false, scale = 2f, hidden = false, sheet = false),
            Shot(short = false, dark = true, scale = 2f, hidden = false, sheet = false),
            Shot(short = false, dark = false, scale = 1f, hidden = true, sheet = true),
            Shot(short = false, dark = true, scale = 1f, hidden = true, sheet = false),
            Shot(short = true, dark = false, scale = 1f, hidden = false, sheet = true),
            Shot(short = true, dark = true, scale = 1f, hidden = true, sheet = false),
        )
        for (w in wanted) {
            val (dark, scale, hidden) = Triple(w.dark, w.scale, w.hidden)
            runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
                val name = if (w.short) "short" else "full"
                val vm = pillarsOn(ledger(if (w.short) 6_000_00 else 14_800_00))
                vm.setTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
                vm.setAmountsHidden(hidden)
                stats(vm, scale)
                waitFor("Your money in pillars")
                waitForIdle()
                val shot = "pillars-$name-${if (dark) "dark" else "light"}-${(scale * 100).toInt()}${if (hidden) "-hidden" else ""}"
                png(shot)
                onNode(hasScrollToIndexAction()).performScrollToIndex(onNode(hasScrollToIndexAction()).fetchSemanticsNode().config[SemanticsProperties.CollectionInfo].rowCount - 1)
                waitForIdle()
                png("$shot-end")
                if (w.sheet) {
                    onNode(hasScrollToIndexAction()).performScrollToIndex(0)
                    waitForIdle()
                    onNodeWithText("Emergency fund").performSemanticsAction(SemanticsActions.OnClick)
                    waitFor("What fills it")
                    waitForIdle()
                    png("$shot-sheet")
                }
            }
        }
        for (dark in listOf(false, true)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = pillarsOn(ledgerWithASwap())
            vm.setTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
            stats(vm)
            waitFor("may be cash", substring = true)
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("may be cash", substring = true))
            waitForIdle()
            png("pillars-pending-${if (dark) "dark" else "light"}")
        }
        for (dark in listOf(false, true)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = pillarsOn()
            vm.setTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
            stats(vm)
            waitFor("Your money in pillars")
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Where each one counts"))
            onNode(hasText("Where each one counts") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
            waitFor("Account · Liquidity, Emergency fund, Idle")
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Account · Liquidity, Emergency fund, Idle"))
            waitForIdle()
            png("pillars-where-open-${if (dark) "dark" else "light"}")
        }
        for (dark in listOf(false, true)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = AppViewModel(ledger(), tempSettings())
            vm.setTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
            showApp(vm)
            waitFor("Expenses")
            tapIcon("Settings")
            waitFor("Appearance")
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Four pillars"))
            waitForIdle()
            png("pillars-settings-${if (dark) "dark" else "light"}")
        }
    }
}
