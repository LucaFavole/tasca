package app.tasca

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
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
import app.tasca.data.Holding
import app.tasca.data.Ledger
import app.tasca.domain.Money
import app.tasca.domain.Pillar
import app.tasca.domain.PillarTargets
import app.tasca.domain.Target
import app.tasca.domain.today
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
        assertEquals(1, count("Targets use ${eur(1_950_00)} a month: the middle of your last 6 months."))
        assertEquals(1, count("The first pillars are full: your next savings can go to long-term investing."))
        assertEquals(0, count("is idle", substring = true), "idle cash is said on its own card, not in a banner")
        val seen = mutableSetOf<String>()
        eachRow {
            onAllNodes(hasText("", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
                .flatMap { it.config.getOrElse(SemanticsProperties.Text) { emptyList() } }.forEach { seen += it.text }
        }
        for (text in listOf(
            "Liquidity", "${eur(5_850_00)} in accounts", eur(5_850_00), "of ${eur(5_850_00)} · 3 months",
            "Emergency fund", "Money market ETF · ${eur(5_700_00)} in accounts", eur(11_700_00), "of ${eur(11_700_00)} · 6 months",
            "Planned expenses", "No goals yet",
            "Long-term", "Emerging ETF · World ETF", eur(22_800_00), "what is left",
            "Idle cash", eur(7_450_00), "Cash beyond what the first pillars need: invest it, or keep it for a goal.",
            "Where each one counts", "Account · Liquidity, Emergency fund, Idle",
            "The first account in your list with money, so it is your everyday account: it fills Liquidity first. " +
                "Pick a default account for expenses in Settings to choose another.",
            "Its fund data says it holds cash (extraETF): the emergency fund takes it first.",
            "Full",
        )) assertTrue(text in seen, "\"$text\" is on the page")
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
            "The emergency fund takes money market funds first, then your accounts' cash in the order of your list, your everyday account last.",
        )) assertEquals(1, count(text), text)
    }

    @Test fun withAmountsHiddenThePageShowsSharesOnly() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = pillarsOn(ledger(savings = 6_000_00))
        vm.setAmountsHidden(true)
        stats(vm)
        waitFor("Your money in pillars")
        waitFor("Your emergency fund is short while money is invested.", substring = true)
        assertEquals(1, count("Your next savings go to your emergency fund."))
        eachRow { assertEquals(0, count("€", substring = true), "no amount on the page") }
        // The summary, the warning, Liquidity, then the emergency fund.
        onNode(hasScrollToIndexAction()).performScrollToIndex(3)
        waitForIdle()
        onNodeWithText("Emergency fund").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("What fills it")
        assertEquals(0, count("€", substring = true), "no amount in what fills it")
        // 10.350 € of 11.700 €: the money market ETF's 6.000 € and 4.350 € of Savings' 6.000 €, whose other 1.650 € is in Liquidity.
        for (text in listOf("88% of 6 months", "73% of it; the rest is in Liquidity.")) assertEquals(1, count(text), text)
        assertEquals(1, count("Money market ETF · 42% in accounts"), "the cash part as a share of the pillar")
        onNode(hasText("Money market ETF · counted as cash") and hasText("58%")).assertExists()
        onNode(hasText("Savings · account") and hasText("42%")).assertExists()
    }

    /** A fund known only by a name that says money market: why it may be cash, what would settle it, and the warning waiting. */
    private fun ledgerWithASwap(): Ledger = ledger(savings = 6_000_00).also { ledger ->
        runBlocking {
            val broker = ledger.dao.accounts().single { it.name == "Broker" }
            ledger.saveAccount(broker.copy(initialCents = broker.initialCents + 3_000_00))
            ledger.dao.upsertHolding(Holding(accountId = broker.id, symbol = "SWAP", name = "EUR Overnight Rate Swap", quantity = 10.0, investedCents = 3_000_00))
        }
    }

    @Test fun aFundThatMayBeCashSaysWhatWouldSettleIt() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        stats(pillarsOn(ledgerWithASwap()))
        waitFor("May be cash")
        for (text in listOf(
            "EUR Overnight Rate Swap",
            "Its name says money market, so it may be cash. Update fund data on Investments may settle it, or answer below. Until then it counts as long-term.",
            "If it is cash, it may fill your first pillars, so the warning about investing while one is short waits.",
        )) assertEquals(1, count(text), text)
        assertEquals(0, count("short while", substring = true), "the warning waits")
    }

    @Test fun answeringThatAFundIsCashSettlesItForEveryAccountHoldingIt() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val ledger = ledgerWithASwap()
        stats(pillarsOn(ledger))
        waitFor("May be cash")
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("It's cash"))
        onNodeWithText("It's cash").performSemanticsAction(SemanticsActions.OnClick)
        waitUntil(timeoutMillis = 10_000) { count("May be cash") == 0 }
        assertEquals(true, runBlocking { ledger.dao.fund("SWAP")!!.typed.cashLike })
    }

    @Test fun answeringThatAFundIsntCashKeepsItLongTermAndAsksNoMore() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val ledger = ledgerWithASwap()
        stats(pillarsOn(ledger))
        waitFor("May be cash")
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("It isn't"))
        onNodeWithText("It isn't").performSemanticsAction(SemanticsActions.OnClick)
        waitUntil(timeoutMillis = 10_000) { count("May be cash") == 0 }
        assertEquals(false, runBlocking { ledger.dao.fund("SWAP")!!.typed.cashLike })
    }

    @Test fun theMayBeCashCardKeepsItsWordsWholeOnANarrowPhoneAtLargeText() = runDesktopComposeUiTest((360 * PX_PER_DP).toInt(), (640 * PX_PER_DP).toInt()) {
        stats(pillarsOn(ledgerWithASwap()), fontScale = 2f)
        // The card comes after the summary, below the first screen at this size; each row is scrolled to in turn.
        waitFor("Your money in pillars")
        var seen = false
        eachRow {
            assertEquals(emptyList(), brokenWords())
            if (count("May be cash") > 0) seen = true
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

    /** On a 360 dp phone at 200 % text, the three pages' names shrink rather than break, and no word of the page or of what fills a pillar breaks. */
    @Test fun thePageKeepsItsWordsWholeOnANarrowPhoneAtLargeText() = runDesktopComposeUiTest((360 * PX_PER_DP).toInt(), (640 * PX_PER_DP).toInt()) {
        stats(pillarsOn(ledger(savings = 6_000_00)), fontScale = 2f)
        waitFor("Your money in pillars")
        for (label in listOf("Spending", "Net worth", "Pillars")) assertWhole(hasText(label), "the $label page's name")
        eachRow { assertEquals(emptyList(), brokenWords()) }
        // The summary, the warning, Liquidity, then the emergency fund.
        onNode(hasScrollToIndexAction()).performScrollToIndex(3)
        waitForIdle()
        onNodeWithText("Emergency fund").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("What fills it")
        waitForIdle()
        assertEquals(emptyList(), brokenWords(), "what fills it")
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
            waitFor("May be cash")
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("May be cash"))
            waitForIdle()
            png("pillars-pending-${if (dark) "dark" else "light"}")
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
