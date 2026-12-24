package app.tasca

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.hasClickAction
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
import app.tasca.data.Holding
import app.tasca.data.Ledger
import app.tasca.domain.Money
import app.tasca.domain.Pillar
import app.tasca.domain.PillarTargets
import app.tasca.domain.Target
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.name
import app.tasca.ui.StatsPage
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicReference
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

    /** The worked example, offline: saving a holding fetches prices, which only fail here. */
    private fun ledger(savings: Long = 14_800_00): Ledger = inMemoryLedger { _, _ -> error("offline") }.also { runBlocking { it.seedPillars(today, savings) } }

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

    private fun ComposeUiTest.scrollTo(text: String) = onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))

    /** Opens the choice for the account or holding [name] in Where each one counts. */
    private fun ComposeUiTest.choose(name: String) {
        scrollTo(name)
        onNode(hasText(name) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        waitFor("Leave out")
    }

    private fun ComposeUiTest.option(label: String) =
        onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).performSemanticsAction(SemanticsActions.OnClick)

    private fun AppViewModel.source(name: String) = pillars.value?.sources?.map { it.source }?.firstOrNull { it.name == name }

    @Test fun thePageOpensTheTargetsAsTheyAreNow() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        openFromThePage(pillarsOn())
        for (text in listOf(
            "${eur(1_950_00)}, from your expenses", "3 months · ${eur(5_850_00)} · ±10%", "6 months · ${eur(11_700_00)} · ±10%", "Your goals · ±10%",
        )) waitFor(text)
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
        waitFor("3 months · ${eur(5_850_00)} · ±10%")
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

    /** What is typed is read as the keypad reads it: dots group thousands. Nothing typed can crash the screen. */
    @Test fun aTypedSpendingIsReadAsTheKeypadReadsIt() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = pillarsOn()
        openFromThePage(vm)
        for ((typed, cents) in listOf("2.500" to 2_500_00L, "1.234,56" to 1_234_56L, "1.000.000" to 1_000_000_00L)) {
            tap("What the targets use")
            waitFor("A month, in €")
            onNode(hasSetTextAction()).performTextReplacement(typed)
            tap("Save")
            waitUntil(timeoutMillis = 5_000) { vm.pillarSpending.value == cents }
        }
        tap("What the targets use")
        waitFor("A month, in €")
        onNode(hasSetTextAction()).performTextReplacement("123456789012345678")
        waitFor("Type an amount above zero, or leave it empty.")
        onNodeWithText("Save").assertIsNotEnabled()
        tap("Cancel")
        assertEquals(1_000_000_00L, vm.pillarSpending.value)
    }

    @Test fun cancelKeepsTheTargetAsItWas() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = pillarsOn()
        openFromThePage(vm)
        tap("Liquidity")
        waitFor("3 months of spending")
        tap("An amount")
        onNode(hasSetTextAction()).performTextReplacement("4000")
        tap("Cancel")
        waitForIdle()
        assertEquals(Target.Months(3), vm.pillarTargets.value.liquidity)
        waitFor("3 months · ${eur(5_850_00)} · ±10%")
    }

    @Test fun backFromAnAmountToMonthsSavesTheMonths() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = pillarsOn()
        openFromThePage(vm)
        tap("Liquidity")
        waitFor("3 months of spending")
        tapIcon("More months")
        tap("An amount")
        waitFor("Target, in €")
        assertEquals(0, count("Type an amount above zero"), "no error before anything is typed")
        onNodeWithText("Save").assertIsNotEnabled()
        onNode(hasSetTextAction()).performTextReplacement("abc")
        waitFor("Type an amount above zero")
        tap("Months")
        waitFor("4 months of spending")
        tap("Save")
        waitUntil(timeoutMillis = 5_000) { vm.pillarTargets.value.liquidity == Target.Months(4) }
    }

    @Test fun aTypedTargetForPlannedExpensesShowsOnItsCard() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = pillarsOn()
        vm.setPillarTargets(PillarTargets(planned = Target.Amount(5_000_00)))
        pillarsPage(vm)
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Planned expenses"))
        waitFor("of ${eur(5_000_00)}")
        assertEquals(0, count("Known costs within 10 years, such as a car or a wedding."), "a typed target, no goals to ask for")
    }

    @Test fun withoutThreeMonthsOfExpensesATypedTargetStillCounts() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        // Main with 6.000 € and no expenses yet.
        val ledger = inMemoryLedger().also { l ->
            runBlocking {
                l.ensureSeeded()
                val main = l.dao.accounts().first()
                l.saveAccount(main.copy(initialCents = 6_000_00))
            }
        }
        val vm = pillarsOn(ledger)
        vm.setPillarTargets(PillarTargets(liquidity = Target.Amount(4_000_00)))
        pillarsPage(vm)
        waitFor("of ${eur(4_000_00)}")
        assertEquals(1, count("Full"), "Liquidity")
        waitFor("Needs 3 full months of expenses, or a monthly spending in Targets and choices")
    }

    @Test fun aTargetCanBeAnAmountWithAMarginOfItsOwn() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = pillarsOn()
        openFromThePage(vm)
        tap("Liquidity")
        waitFor("3 months of spending")
        waitFor("= ${eur(5_850_00)}")
        tap("An amount")
        onNode(hasSetTextAction()).performTextReplacement("4000")
        onNode(hasContentDescription("Margin")).performSemanticsAction(SemanticsActions.SetProgress) { it(20f) }
        waitFor("In range within ±20%")
        onNode(hasContentDescription("Margin")).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "20 percent"))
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
        waitFor("= ${eur(5_850_00)}")
        onNodeWithContentDescription("Fewer months").assertIsNotEnabled()
        repeat(9) { tapIcon("More months") }
        waitFor("12 months of spending")
        onNodeWithContentDescription("More months").assertIsNotEnabled()
        repeat(9) { tapIcon("Fewer months") }
        tap("Save")
        waitUntil(timeoutMillis = 5_000) { vm.pillarTargets.value.emergency == Target.Months(3) }
        waitFor("3 months · ${eur(5_850_00)} · ±10%")
        assertEquals(2, count("3 months · ${eur(5_850_00)} · ±10%"), "Liquidity's and now the emergency fund's")
    }

    @Test fun liquidityGoesDownToOneMonth() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = pillarsOn()
        openFromThePage(vm)
        tap("Liquidity")
        waitFor("3 months of spending")
        repeat(2) { tapIcon("Fewer months") }
        waitFor("1 month of spending")
        onNodeWithContentDescription("Fewer months").assertIsNotEnabled()
        tap("Save")
        waitUntil(timeoutMillis = 5_000) { vm.pillarTargets.value.liquidity == Target.Months(1) }
        waitFor("1 month · ${eur(1_950_00)} · ±10%")
    }

    @Test fun anAccountCanBePutInAPillarByHandAndGoBackToAutomatic() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = pillarsOn()
        openFromThePage(vm)
        choose("Savings")
        assertEquals(0, count("Long-term"), "account cash is never long-term")
        option("Emergency fund")
        tap("Save")
        waitFor("You put it in Emergency fund.")
        assertEquals(1, count("Set by you"))
        waitUntil(timeoutMillis = 10_000) { vm.source("Savings")?.pinned == Pillar.EMERGENCY }
        scrollTo("Back to automatic")
        tap("Back to automatic")
        waitUntil(timeoutMillis = 10_000) { count("Set by you") == 0 }
        assertEquals(null, vm.source("Savings")?.pinned)
    }

    @Test fun anAccountWithNoCashShowsItsPillarAndCanOnlySortItselfOrBeLeftOut() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val ledger = ledger()
        runBlocking { ledger.dao.setAccountPillar(ledger.dao.accounts().single { it.name == "Broker" }.id, 1) }
        openFromThePage(pillarsOn(ledger))
        scrollTo("Broker")
        waitFor("Account · No cash now")
        waitFor("You put it in Liquidity, where it counts once it holds money.")
        assertEquals(1, count("Set by you"))
        choose("Broker")
        for (pillar in listOf("Liquidity", "Emergency fund", "Planned expenses")) {
            val radios = onAllNodes(hasText(pillar) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).fetchSemanticsNodes()
            assertEquals(0, radios.size, pillar)
        }
        waitFor("Only money above zero can go in a pillar.")
        waitFor("Leaves out its investments too")
        tap("Cancel")
        tap("Back to automatic")
        waitUntil(timeoutMillis = 10_000) { count("Account · No cash now") == 0 }
    }

    @Test fun editingAHoldingKeepsWhereItWasPut() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val ledger = ledger()
        val vm = AppViewModel(ledger, tempSettings())
        val world = runBlocking { ledger.dao.holdings().single { it.symbol == "WORLD" } }
        runBlocking { ledger.dao.setHoldingPillar(world.id, 4) }
        // As the holding screen builds it, from its fields alone.
        vm.saveHolding(Holding(world.id, world.accountId, world.symbol, world.name, 120.0, world.investedCents))
        waitUntil(timeoutMillis = 10_000) { runBlocking { ledger.dao.holding(world.id)!!.quantity } == 120.0 }
        assertEquals(4, runBlocking { ledger.dao.holding(world.id)!!.pillar })
    }

    @Test fun aHoldingCanBeLeftOutOrNotCountedAsCash() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val ledger = ledger()
        val vm = pillarsOn(ledger)
        openFromThePage(vm)
        choose("World ETF")
        option("Leave out")
        tap("Save")
        waitFor("Holding · Left out")
        waitFor("You left it out, so it counts in no pillar and not in the total.")
        waitUntil(timeoutMillis = 10_000) { vm.pillars.value?.leftOut?.map { it.name } == listOf("World ETF") }
        choose("Money market ETF")
        tap("No")
        tap("Save")
        waitFor("You don't count it as cash, though its fund data does, so it is long-term.")
        assertEquals(false, runBlocking { ledger.dao.fund("MM")!!.typed.cashLike })
    }

    @Test fun resetToAutomaticClearsEveryChoiceAndTheTypedSpendingButKeepsTheTargets() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val ledger = ledger()
        val vm = pillarsOn(ledger)
        val targets = PillarTargets(liquidity = Target.Months(4))
        vm.setPillarTargets(targets)
        vm.setPillarSpending(2_000_00)
        runBlocking {
            ledger.dao.setAccountPillar(ledger.dao.accounts().single { it.name == "Savings" }.id, 1)
            ledger.setCashLike("MM", false)
        }
        openFromThePage(vm)
        waitUntil(timeoutMillis = 10_000) { count("Set by you") == 2 }
        scrollTo("Reset to automatic")
        tap("Reset to automatic")
        waitFor("Reset to automatic?")
        tap("Reset")
        waitUntil(timeoutMillis = 10_000) { count("Set by you") == 0 && vm.pillarSpending.value == null }
        assertEquals(targets, vm.pillarTargets.value)
        assertEquals(null, runBlocking { ledger.dao.fund("MM")!!.typed.cashLike })
    }

    @Test fun theSpendingTargetsMarginsAndAlertsGoInTheBackup() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val from = pillarsOn()
        val targets = PillarTargets(Target.Amount(4_000_00), Target.Months(9), Target.Goals, mapOf(Pillar.LIQUIDITY to 5, Pillar.EMERGENCY to 20, Pillar.PLANNED to 15))
        from.setPillarTargets(targets)
        from.setPillarSpending(2_100_00)
        from.setPillarAlerts(true)
        val backup = AtomicReference<ByteArray?>()
        from.exportExcel { backup.set(it); true }
        waitUntil(timeoutMillis = 10_000) { backup.get() != null }
        val settings = tempSettings()
        val vm = AppViewModel(inMemoryLedger(), settings)
        vm.importExcel { backup.get()!! }
        waitUntil(timeoutMillis = 10_000) { vm.pillarTargets.value == targets }
        assertEquals(2_100_00L, vm.pillarSpending.value)
        assertEquals(true, vm.pillarAlerts.value)
        runBlocking { withTimeout(5_000) { settings.prefs.first { it.pillarTargets == targets && it.pillarSpending == 2_100_00L && it.pillarAlerts } } }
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
        // The amount, typed in its field. On the desktop no keyboard comes up, so the field only takes the focus.
        tap("An amount")
        onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        onNode(hasSetTextAction()).performTextReplacement("4.000")
        waitForIdle()
        assertEquals(emptyList(), brokenWords(), "the amount")
        tap("Cancel")
        scrollTo("Where each one counts")
        assertEquals(emptyList(), brokenWords(), "where each one counts")
        choose("Money market ETF")
        assertEquals(emptyList(), brokenWords(), "a holding's choice")
        tap("Cancel")
        scrollTo("Reset to automatic")
        assertEquals(emptyList(), brokenWords(), "reset")
        tap("Reset to automatic")
        waitFor("Reset to automatic?")
        assertEquals(emptyList(), brokenWords(), "reset's dialog")
    }

    @Test fun screenshots() {
        assumeTrue("only with -Pscreenshots", shots != null)
        for (dark in listOf(false, true)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = pillarsOn()
            vm.setTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
            openFromThePage(vm)
            waitFor("3 months · ${eur(5_850_00)} · ±10%")
            waitForIdle()
            val theme = if (dark) "dark" else "light"
            png("pillars-targets-$theme")
            tap("Liquidity")
            waitFor("3 months of spending")
            waitForIdle()
            png("pillars-target-dialog-$theme")
            tap("Cancel")
            scrollTo("Where each one counts")
            waitForIdle()
            png("pillars-choices-$theme")
            choose("Money market ETF")
            waitForIdle()
            png("pillars-choice-dialog-$theme")
        }
    }
}
