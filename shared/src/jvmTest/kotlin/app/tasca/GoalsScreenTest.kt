package app.tasca

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import app.tasca.data.Goal
import app.tasca.domain.Money
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.GOALS_ROUTE
import app.tasca.ui.LONG_TERM_GOAL
import app.tasca.ui.ShowAmounts
import app.tasca.ui.TascaUi
import app.tasca.ui.screens.GoalsScreen
import app.tasca.ui.screens.LONG_MONTH
import app.tasca.ui.screens.format
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.YearMonth
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Planned expenses: the goals in order, moved by dragging a handle or by a screen reader's Move up and Move down, and
 * added, edited, marked done and deleted in a sheet. PNGs at two widths, light and dark, at 100 % and 200 % text, are
 * written only with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class GoalsScreenTest {
    private val ledger = inMemoryLedger()
    private val vm = AppViewModel(ledger, tempSettings())
    private val haptics = RecordedHaptics()

    /** Made-up goals, the last one done. */
    private fun goals(vararg names: String, done: String? = null) = runBlocking {
        for ((i, name) in names.withIndex()) {
            ledger.saveGoal(Goal(name = name, amountCents = 300_000L * (i + 1), due = YearMonth(2027 + i, 3 * i + 1), done = name == done))
        }
    }

    private fun stored(): List<String> = runBlocking { ledger.dao.goals().map { it.name } }

    private fun ComposeUiTest.goalsScreen(fontScale: Float = 1f, mode: ThemeMode = ThemeMode.LIGHT) = setContent {
        CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, fontScale), LocalHapticFeedback provides haptics) {
            TascaTheme(mode) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { ShowAmounts { GoalsScreen(vm) {} } }
            }
        }
    }

    /** The goal row called [name]: the card a tap opens, which reads its name, amount and month. */
    private fun ComposeUiTest.row(name: String): SemanticsNodeInteraction = onNode(hasClickAction() and hasText(name))

    private fun ComposeUiTest.type(label: String, text: String) = onNode(hasSetTextAction() and hasText(label)).performTextReplacement(text)

    private fun ComposeUiTest.waitUntilStored(names: List<String>) = waitUntil(timeoutMillis = 5_000) { stored() == names }

    @Test fun aGoalIsAddedEditedAndMarkedDoneInTheSheet() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        goalsScreen()
        waitFor("No goals yet", substring = true)
        onNodeWithText("Add a goal").performClick()
        waitFor("New goal")
        val inAYear = today().yearMonth.plus(1, DateTimeUnit.YEAR)
        type("Name", "  Wedding ")
        type("Amount", "0")
        onNodeWithText("Save").performClick()
        waitFor("Write an amount above zero, such as 12.000")
        onNodeWithText("Save").assertIsNotEnabled()
        type("Amount", "12000")
        onNodeWithText("Save").assertIsEnabled().performClick()
        waitUntilStored(listOf("Wedding"))
        waitFor(Money.format(1_200_000, compact = true))
        waitFor(inAYear.format(LONG_MONTH))
        assertEquals(HapticFeedbackType.Confirm, haptics.felt.last())

        row("Wedding").performClick()
        waitFor("Edit goal")
        type("Amount", "15000,50")
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { runBlocking { ledger.dao.goals().single().amountCents } == 1_500_050L }

        onNodeWithText("Add a goal").performClick()
        waitFor("New goal")
        type("Name", "WEDDING")
        type("Amount", "100")
        waitFor("Another goal has this name")
        onNodeWithText("Save").assertIsNotEnabled()
        onNodeWithText("Cancel").performClick()

        row("Wedding").performClick()
        onNodeWithText("Mark done").performClick()
        waitFor("Done")
        waitUntil(timeoutMillis = 5_000) { runBlocking { ledger.dao.goals().single().done } }
        row("Wedding").performClick()
        onNodeWithText("Not done yet").performClick()
        waitUntil(timeoutMillis = 5_000) { runBlocking { !ledger.dao.goals().single().done } }
    }

    @Test fun theRouteShowsAmountsWhileTheyAreHiddenAndDeletingOffersUndoWhichPutsTheGoalBackInItsPlace() =
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            runBlocking { ledger.ensureSeeded() }
            goals("Wedding", "New car", "Kitchen")
            val route = mutableStateOf<String?>(null)
            setContent { CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, 1f)) { TascaUi(vm, NoPlatform, route) } }
            vm.setAmountsHidden(true)
            waitFor("Amount hidden")
            route.value = GOALS_ROUTE
            waitFor(Money.format(600_000, compact = true))
            val before = runBlocking { ledger.dao.goals() }
            row("New car").performClick()
            onNodeWithText("Delete").performClick()
            waitUntilStored(listOf("Wedding", "Kitchen"))
            waitFor("Undo")
            onNodeWithText("Undo").performSemanticsAction(SemanticsActions.OnClick)
            waitUntil(timeoutMillis = 5_000) { runBlocking { ledger.dao.goals() } == before }
        }

    /** The rows' names from the top of the screen down, as they are drawn, moved or not. */
    private fun ComposeUiTest.onScreen(vararg names: String) =
        names.sortedBy { row(it).fetchSemanticsNode().boundsInRoot.top }

    @Test fun aGoalDraggedByItsHandleMovesAndTheOrderIsSavedWhenItIsLetGo() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        goals("Wedding", "New car", "Kitchen")
        goalsScreen()
        waitFor("Kitchen")
        val wedding = row("Wedding")
        val step = row("New car").fetchSemanticsNode().boundsInRoot.height / 8
        // The handle is at the card's start, 28 dp in.
        wedding.performTouchInput { down(Offset(28 * PX_PER_DP, center.y)) }
        repeat(12) {
            wedding.performTouchInput { moveBy(Offset(0f, step)) }
            waitForIdle()
        }
        assertEquals(listOf("New car", "Wedding", "Kitchen"), onScreen("Wedding", "New car", "Kitchen"))
        assertEquals(listOf("Wedding", "New car", "Kitchen"), stored(), "nothing is saved while the finger is down")
        assertTrue(HapticFeedbackType.SegmentTick in haptics.felt, "passing a goal ticks")

        wedding.performTouchInput { up() }
        waitUntilStored(listOf("New car", "Wedding", "Kitchen"))
        waitForIdle()
        assertEquals(listOf("New car", "Wedding", "Kitchen"), onScreen("Wedding", "New car", "Kitchen"))
    }

    @Test fun aGoalDraggedPastATallerOneSwapsOnceAndStaysPastIt() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val long = "Kitchen renovation with new appliances"
        goals("Car", long, "Bike")
        goalsScreen(fontScale = 2f)
        waitFor("Bike")
        fun bounds(name: String) = row(name).fetchSemanticsNode().boundsInRoot
        val (a, b, c) = listOf(bounds("Car"), bounds(long), bounds("Bike"))
        val gap = b.top - a.bottom
        assertTrue(b.height > a.height + gap, "the long goal is taller than the short one and the gap together")
        // Car's middle passes the long goal's middle at [cross], and would pass Bike's at [stop]: go halfway between.
        val cross = a.height / 2 + gap + b.height / 2
        val stop = a.height / 2 + b.height + 2 * gap + c.height / 2
        val step = (cross + stop) / 2 / 20
        val car = row("Car")
        car.performTouchInput { down(Offset(28 * PX_PER_DP, center.y)) }
        repeat(20) {
            car.performTouchInput { moveBy(Offset(0f, step)) }
            waitForIdle()
        }
        assertEquals(1, haptics.felt.count { it == HapticFeedbackType.SegmentTick }, "one swap, never back and forth")
        assertEquals(listOf(long, "Car", "Bike"), onScreen("Car", long, "Bike"))
        car.performTouchInput { up() }
        waitUntilStored(listOf(long, "Car", "Bike"))
    }

    @Test fun aScreenReaderMovesAGoalUpOrDownAndDoneGoalsDontMove() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        goals("Wedding", "New car", "Kitchen", "Sofa", done = "Sofa")
        goalsScreen()
        waitFor("Sofa")
        fun actions(name: String) = row(name).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }
        assertEquals(listOf("Move down"), actions("Wedding"))
        assertEquals(listOf("Move up", "Move down"), actions("New car"))
        assertEquals(listOf("Move up"), actions("Kitchen"))
        assertEquals(emptyList(), actions("Sofa"))

        row("Wedding").performCustomAccessibilityActionWithLabel("Move down")
        waitUntilStored(listOf("New car", "Wedding", "Kitchen", "Sofa"))
        row("Kitchen").performCustomAccessibilityActionWithLabel("Move up")
        waitUntilStored(listOf("New car", "Kitchen", "Wedding", "Sofa"))
    }

    /** Two goals and a done one, with a long name, as the screenshots show them. */
    private fun planned() = goals("Wedding", "Kitchen renovation", "Sofa", done = "Sofa")

    @Test fun wordsStayWholeOnANarrowPhoneAtLargeTextAndInTheSheet() = runDesktopComposeUiTest((360 * PX_PER_DP).toInt(), (640 * PX_PER_DP).toInt()) {
        // With a monthly spending and money, so the goals show how much of each is covered, and a long name.
        runBlocking {
            ledger.seedPillars(today(), goals = true)
            ledger.saveGoal(Goal(name = "Kitchen renovation", amountCents = 6_000_00, due = today().yearMonth.plus(2, DateTimeUnit.YEAR)))
        }
        goalsScreen(fontScale = 2f)
        waitFor("${Money.format(7_450_00, true)} covered")
        // Each row in turn, as the list shows only those on screen.
        val list = onNode(hasScrollToIndexAction())
        var uncovered = false
        for (i in 0 until list.fetchSemanticsNode().config[SemanticsProperties.CollectionInfo].rowCount) {
            list.performScrollToIndex(i)
            waitForIdle()
            assertEquals(emptyList(), brokenWords(), "row $i")
            uncovered = uncovered || onAllNodesWithText("Not covered yet").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(uncovered, "the rows of goals not covered were checked too")
        list.performScrollToIndex(0)
        waitForIdle()
        row("Wedding").performClick()
        waitFor("Edit goal")
        assertEquals(emptyList(), brokenWords(), "the sheet")
    }

    @Test fun screenshots() {
        assumeTrue("only with -Pscreenshots", shots != null)
        for ((width, height) in listOf(411 to 914, 360 to 640)) for (dark in listOf(false, true)) for (scale in listOf(1f, 2f)) {
            val name = "$width-${if (dark) "dark" else "light"}-${(scale * 100).toInt()}"
            GoalsScreenTest().run {
                runDesktopComposeUiTest((width * PX_PER_DP).toInt(), (height * PX_PER_DP).toInt()) {
                    planned()
                    goalsScreen(scale, if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
                    waitFor("Kitchen renovation")
                    waitForIdle()
                    png("goals-$name")
                    onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Add a goal"))
                    onNodeWithText("Add a goal").performClick()
                    waitFor("New goal")
                    type("Name", "Kitchen")
                    type("Amount", "6000")
                    waitForIdle()
                    png("goals-new-$name")
                }
                shutdown()
            }
        }
    }

    @Test fun eachGoalShowsHowMuchOfItPlannedExpensesHoldOrThatItIsLongTerm() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        runBlocking {
            ledger.seedPillars(today(), goals = true)
            ledger.saveGoal(Goal(name = "House", amountCents = 50_000_00, due = today().yearMonth.plus(11, DateTimeUnit.YEAR)))
        }
        goalsScreen()
        waitFor("${Money.format(7_450_00, true)} covered")
        waitFor("Not covered yet")
        waitFor(LONG_TERM_GOAL)
        assertEquals(0, onAllNodesWithText("Covered once Tasca knows your monthly spending.").fetchSemanticsNodes().size)
    }

    @Test fun beforeLiquidityAndTheEmergencyFundHaveTargetsTheGoalsSayTheyWait() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        runBlocking {
            ledger.ensureSeeded()
            ledger.saveAccount(ledger.dao.accounts().first().copy(initialCents = 5_000_00))
        }
        goals("Wedding", "New car")
        goalsScreen()
        waitFor("Covered once Liquidity and the emergency fund have targets", substring = true)
        assertEquals(0, onAllNodesWithText("Not covered yet").fetchSemanticsNodes().size, "no goal is said to be uncovered meanwhile")
        assertEquals(0, onAllNodesWithText("Covered").fetchSemanticsNodes().size)
    }

    @Test fun aNewGoalOpensOnceAndNotAgainWhenTheScreenComesBack() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        var shown by mutableStateOf(true)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, 1f)) {
                TascaTheme(ThemeMode.LIGHT) {
                    // As Navigation keeps a screen's saved state while another one shows.
                    val saved = rememberSaveableStateHolder()
                    if (shown) saved.SaveableStateProvider("goals") { ShowAmounts { GoalsScreen(vm, adding = true) {} } }
                }
            }
        }
        waitFor("New goal")
        type("Name", "Wedding")
        type("Amount", "12000")
        onNodeWithText("Save").performClick()
        waitUntilStored(listOf("Wedding"))
        shown = false
        waitForIdle()
        shown = true
        waitFor("Wedding")
        waitForIdle()
        assertEquals(0, onAllNodesWithText("New goal").fetchSemanticsNodes().size, "the goal was added: no new one opens")
    }

    /**
     * Stops the view model's flows, then closes the database they read. Its lists keep listening a few seconds after the
     * screen goes, and one still querying a closed database would fail in whichever test runs next.
     */
    private fun shutdown() {
        vm.viewModelScope.cancel()
        ledger.close()
    }

    @kotlin.test.AfterTest fun close() = shutdown()
}
