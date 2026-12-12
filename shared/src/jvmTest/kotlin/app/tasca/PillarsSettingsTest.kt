package app.tasca

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import app.tasca.data.Ledger
import app.tasca.domain.Money
import app.tasca.domain.Pillar
import app.tasca.domain.Target
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.StatsPage
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The pillars' targets and choices: opened from the Pillars page and from Settings, the monthly spending typed or
 * from the expenses, each target in months, as an amount or the goals, with its margin; and how each pillar reads its
 * target on the page. Amounts are made up. PNGs only with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class PillarsSettingsTest {
    private val today = today()

    private fun ledger(savings: Long = 14_800_00): Ledger = inMemoryLedger().also { runBlocking { it.seedPillars(today, savings) } }

    private fun eur(cents: Long) = Money.format(cents, true)

    private fun ComposeUiTest.count(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun ComposeUiTest.tap(text: String) = onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)

    private fun ComposeUiTest.tapIcon(description: String) = onNodeWithContentDescription(description).performSemanticsAction(SemanticsActions.OnClick)

    private fun pillarsOn(ledger: Ledger = ledger()) = AppViewModel(ledger, tempSettings()).apply {
        setPillars(true)
        setStatsPage(StatsPage.PILLARS)
    }

    private fun ComposeUiTest.pillarsPage(vm: AppViewModel, fontScale: Float = 1f) {
        showApp(vm, fontScale)
        waitFor("Expenses")
        openTab("Stats")
        waitFor("Your money in pillars")
    }

    /** The pillars' settings, opened with the button at the foot of the Pillars page's summary. */
    private fun ComposeUiTest.openFromThePage(vm: AppViewModel, fontScale: Float = 1f) {
        pillarsPage(vm, fontScale)
        tap("Targets and choices")
        waitFor("Monthly spending")
    }

    @Test fun thePageOpensTheTargetsAsTheyAreNow() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        openFromThePage(pillarsOn())
        for (text in listOf("${eur(1_950_00)}, from your expenses", "3 months · ±10%", "6 months · ±10%", "Your goals · ±10%")) waitFor(text)
    }

    @Test fun settingsOpensThemUnderFourPillarsWhileThePillarsAreOn() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(), tempSettings())
        showApp(vm)
        waitFor("Expenses")
        tapIcon("Settings")
        waitFor("Appearance")
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Four pillars"))
        assertEquals(0, count("Targets and choices"), "not while the pillars are off")
        vm.setPillars(true)
        waitFor("Targets and choices")
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Targets and choices"))
        tap("Targets and choices")
        waitFor("Monthly spending")
        waitFor("3 months · ±10%")
    }

    @Test fun aTypedMonthlySpendingSetsTheTargetsUntilItIsEmptiedAgain() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = pillarsOn()
        openFromThePage(vm)
        tap("What the targets use")
        waitFor("Leave it empty to use your expenses.")
        onNode(hasSetTextAction()).performTextReplacement("0")
        waitFor("Type an amount above zero, or leave it empty.")
        onNodeWithText("Save").assertIsNotEnabled()
        onNode(hasSetTextAction()).performTextReplacement("2500")
        onNodeWithText("Save").assertIsEnabled()
        tap("Save")
        waitUntil(timeoutMillis = 5_000) { vm.pillarSpending.value == 2_500_00L }
        waitFor("${eur(2_500_00)}, as you typed it")

        tapIcon("Back")
        waitFor("Targets use ${eur(2_500_00)} a month, as you typed it.")
        waitFor("of ${eur(7_500_00)} · 3 months")

        tap("Targets and choices")
        waitFor("Monthly spending")
        tap("What the targets use")
        waitFor("Leave it empty to use your expenses.")
        onNode(hasSetTextAction()).performTextReplacement("")
        tap("Save")
        waitUntil(timeoutMillis = 5_000) { vm.pillarSpending.value == null }
        waitFor("${eur(1_950_00)}, from your expenses")
    }

    @Test fun aTargetCanBeAnAmountWithAMarginOfItsOwn() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = pillarsOn()
        openFromThePage(vm)
        tap("Liquidity")
        waitFor("3 months of spending")
        tap("An amount")
        onNode(hasSetTextAction()).performTextReplacement("4000")
        onNode(hasContentDescription("Margin")).performSemanticsAction(SemanticsActions.SetProgress) { it(20f) }
        waitFor("In range within ±20%")
        tap("Save")
        waitUntil(timeoutMillis = 5_000) { vm.pillarTargets.value.liquidity == Target.Amount(4_000_00) }
        assertEquals(20, vm.pillarTargets.value.margin(Pillar.LIQUIDITY))
        waitFor("${eur(4_000_00)} · ±20%")

        tapIcon("Back")
        waitFor("of ${eur(4_000_00)}")
    }

    @Test fun theEmergencyFundKeepsToThreeToTwelveMonths() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = pillarsOn()
        openFromThePage(vm)
        tap("Emergency fund")
        waitFor("6 months of spending")
        repeat(3) { tapIcon("Fewer months") }
        waitFor("3 months of spending")
        onNodeWithContentDescription("Fewer months").assertIsNotEnabled()
        tap("Save")
        waitUntil(timeoutMillis = 5_000) { vm.pillarTargets.value.emergency == Target.Months(3) }
        waitFor("3 months · ±10%")
        assertEquals(2, count("3 months · ±10%"), "Liquidity's and now the emergency fund's")
    }

    @Test fun aPillarSaysWhetherItIsFullInRangeOrUnder() {
        // Savings at 7.000 €: the emergency fund holds 11.350 € of 11.700 €, 350 € short, within its 10%.
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            pillarsPage(pillarsOn(ledger(savings = 7_000_00)))
            waitFor("In range")
            assertEquals(1, count("Full"), "Liquidity")
        }
        // Savings at 6.000 €: 10.350 €, under the range's 10.530 €.
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = pillarsOn(ledger(savings = 6_000_00))
            pillarsPage(vm)
            waitFor("${eur(1_350_00)} under")
            vm.setAmountsHidden(true)
            waitFor("Under")
            assertEquals(0, count("${eur(1_350_00)} under"))
        }
    }

    /** On a 360 dp phone at 200 % text, neither the screen nor a target's dialog breaks a word. */
    @Test fun theScreenAndItsDialogsKeepTheirWordsWholeAtLargeText() = runDesktopComposeUiTest((360 * PX_PER_DP).toInt(), (640 * PX_PER_DP).toInt()) {
        openFromThePage(pillarsOn(), fontScale = 2f)
        assertEquals(emptyList(), brokenWords(), "the screen")
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Planned expenses"))
        assertEquals(emptyList(), brokenWords(), "the targets")
        tap("Liquidity")
        waitFor("3 months of spending")
        assertEquals(emptyList(), brokenWords(), "a target's dialog")
    }

    @Test fun screenshots() {
        assumeTrue("only with -Pscreenshots", shots != null)
        for (dark in listOf(false, true)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = pillarsOn()
            vm.setTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
            openFromThePage(vm)
            waitFor("3 months · ±10%")
            waitForIdle()
            val theme = if (dark) "dark" else "light"
            png("pillars-targets-$theme")
            tap("Liquidity")
            waitFor("3 months of spending")
            waitForIdle()
            png("pillars-target-dialog-$theme")
        }
    }
}
