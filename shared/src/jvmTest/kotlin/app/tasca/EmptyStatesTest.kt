package app.tasca

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import app.tasca.data.CategoryKind
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.Period
import app.tasca.domain.PeriodKind
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.GLASS
import app.tasca.ui.HomeView
import app.tasca.ui.ILLUSTRATION_SIZE
import app.tasca.ui.Illustration
import app.tasca.ui.LocalReduceMotion
import app.tasca.ui.coinDropped
import app.tasca.ui.components.EmptyHint
import app.tasca.ui.screens.nothingIn
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.ThemeMode
import app.tasca.ui.theme.look
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.math.abs
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The drawings of empty screens: Home with nothing in its period or nothing that matches a search, Investments with
 * nothing held and Plan with nothing planned show a drawing, a sentence under it and their actions, which work. The
 * coin falls into place in the first drawing after the app starts and is still after 600 ms; later drawings, and every
 * one while the phone reduces motion, have it in place from the first frame. "Search all time" gives the period back
 * when the search ends. No word breaks up to 200 % text. PNGs are written only with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class EmptyStatesTest {
    /** Each test starts as the app does after a launch, with no coin dropped yet. */
    @BeforeTest fun freshLaunch() { coinDropped = false }

    /** Made up: a pizza a year ago, so that this month is empty and a search for it finds nothing in it. */
    private val note = "Pizza with friends"

    /** The pizza's day. */
    private val yearAgo = today().minus(1, DateTimeUnit.YEAR)

    /** The pizza's category. */
    private var food = 0L

    /** A new app in Violet, light, with only the pizza in it. */
    private fun app(): AppViewModel = AppViewModel(
        inMemoryLedger().also { ledger ->
            runBlocking {
                ledger.ensureSeeded()
                val main = ledger.dao.accounts().first()
                food = ledger.dao.categories().first { it.kind == CategoryKind.EXPENSE }.id
                ledger.dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = 1_850, date = yearAgo, accountId = main.id, categoryId = food, note = note))
            }
        },
        tempSettings(),
    ).also {
        it.setColors(ColorTheme.VIOLET)
        it.setTheme(ThemeMode.LIGHT)
    }

    private val month = Period.of(PeriodKind.MONTH)
    private val noExpenses = "No expenses this month yet"
    private val noMatch = "No transactions match “pizza”"
    private val investmentsHint = "Add what you own in each account: search by ISIN, ticker or name, then enter how many shares and what you paid in total."
    private val paymentsHint = "Rent, salary, subscriptions… add them once and they're recorded on each due date."
    private val budgetsHint = "Set a monthly limit on a category to see here how much of it you've spent."

    private val isSelected = SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)

    private fun ComposeUiTest.tap(text: String) = onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)

    /** Home with its search open on "pizza", which matches nothing this month. */
    private fun ComposeUiTest.searchPizza() {
        onNodeWithContentDescription("Search").performSemanticsAction(SemanticsActions.OnClick)
        onNode(hasSetTextAction()).performTextInput("pizza")
        waitFor(noMatch)
    }

    /**
     * The colours of the coin's rings in Violet, light: the theme's secondary, or the same seen through the glass of the
     * magnifier or the jar. Nothing else on these screens has them but the add button at the foot, far from the drawings.
     */
    private val coinColors = ColorTheme.VIOLET.look(false, null).scheme(false).let { light ->
        listOf(light.secondary, lerp(light.secondary, light.primaryContainer, GLASS)).map { it.toArgb() }
    }

    /** [coinNowAbove] once the coin has landed. */
    private fun ComposeUiTest.coinAbove(text: String): Float {
        mainClock.advanceTimeBy(1_000)
        return coinNowAbove(text)
    }

    /**
     * How much of the square just above [text], where its drawing is, shows the coin's rings: a share from 0 to 1.
     * Without the drawing the square would hold what is above the sentence, none of it coin.
     */
    private fun ComposeUiTest.coinNowAbove(text: String): Float {
        val words = onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val image = onAllNodes(isRoot()).onLast().captureToImage().toAwtImage()
        val side = (ILLUSTRATION_SIZE.value * PX_PER_DP).toInt()
        // The drawing ends 12 dp above the sentence and is centred over it.
        val bottom = words.top.toInt() - (12 * PX_PER_DP).toInt()
        val left = words.center.x.toInt() - side / 2
        var coin = 0
        for (y in maxOf(bottom - side, 0) until bottom) for (x in left until left + side) {
            if (coinColors.any { near(image.getRGB(x, y), it) }) coin++
        }
        return coin.toFloat() / (side * side)
    }

    private fun near(a: Int, b: Int) = (0..16 step 8).all { abs((a shr it and 0xFF) - (b shr it and 0xFF)) <= 24 }

    /** A share of the drawing's square that only the coin's rings reach: about 1 to 2 % in each drawing. */
    private val coinShare = 0.005f

    @Test fun anEmptyMonthShowsThePocketAndAddsAnExpense() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        showApp(app())
        waitFor(noExpenses)
        assertTrue(coinAbove(noExpenses) > coinShare, "the pocket's coin is drawn above the sentence")
        tap("Add an expense")
        waitFor("New transaction")
        onNode(hasText("Expense") and isSelected).assertExists()
    }

    @Test fun withIncomeShownItAddsIncome() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        showApp(app())
        waitFor(noExpenses)
        tap("Income")
        waitFor("No income this month yet")
        tap("Add income")
        waitFor("New transaction")
        onNode(hasText("Income") and isSelected).assertExists()
    }

    @Test fun aSearchThatMatchesNothingOffersAllTimeUntilItIsClosed() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        showApp(app())
        waitFor(noExpenses)
        searchPizza()
        assertTrue(coinAbove(noMatch) > coinShare, "the magnifier's coin is drawn above the sentence")
        tap("Search all time")
        waitFor("All time")
        waitFor(note, substring = true)
        onNodeWithContentDescription("Search").performSemanticsAction(SemanticsActions.OnClick)
        waitFor(month.label())
        waitFor("Nothing this month yet")
        assertEquals(0, onAllNodesWithText("All time").fetchSemanticsNodes().size, "the period is this month again")
    }

    @Test fun clearingASearchOverAllTimeGivesThePeriodBack() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        showApp(app())
        waitFor(noExpenses)
        searchPizza()
        tap("Search all time")
        waitFor(note, substring = true)
        onNodeWithContentDescription("Clear").performSemanticsAction(SemanticsActions.OnClick)
        waitFor(month.label())
        waitFor("Nothing this month yet")
        onNode(hasSetTextAction()).assertExists()
    }

    @Test fun aPeriodPickedDuringASearchOverAllTimeStaysWhenTheSearchCloses() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        showApp(app())
        waitFor(noExpenses)
        searchPizza()
        tap("Search all time")
        waitFor(note, substring = true)
        tap("All time")
        tap("Year")
        val year = Period.of(PeriodKind.YEAR).label()
        waitFor(year)
        onNodeWithContentDescription("Search").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("Nothing in $year yet")
        onNodeWithText(year).assertExists()
        assertEquals(0, onAllNodesWithText(month.label()).fetchSemanticsNodes().size, "the month did not come back")
    }

    @Test fun aCategoryWithNothingInThePeriodShowsTheMagnifierAndSearchesAllTime() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = app()
        showApp(vm)
        waitFor(noExpenses)
        // As a tap on a category of the donut leaves it, without a search.
        vm.homeCategory.value = food
        vm.homeView.value = HomeView.TRANSACTIONS
        waitFor("No transactions match")
        assertTrue(coinAbove("No transactions match") > coinShare, "the magnifier's coin is drawn above the sentence")
        tap("Search all time")
        waitFor("All time")
        waitFor(note, substring = true)
    }

    @Test fun overAllTimeASearchThatMatchesNothingOffersNoOtherPeriod() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = app()
        showApp(vm)
        waitFor(noExpenses)
        vm.homePeriod.value = Period.of(PeriodKind.ALL)
        waitFor("All time")
        onNodeWithContentDescription("Search").performSemanticsAction(SemanticsActions.OnClick)
        onNode(hasSetTextAction()).performTextInput("sushi")
        waitFor("No transactions match “sushi”")
        assertTrue(coinAbove("No transactions match “sushi”") > coinShare, "the magnifier's coin is drawn above the sentence")
        assertEquals(0, onAllNodesWithText("Search all time").fetchSemanticsNodes().size)
    }

    /**
     * No list behind an empty state is known before the database first answers, so no screen can show its drawing on
     * the empty list a list starts as; each becomes known once a screen watches it. ([KnownTest] covers the rest.)
     */
    @Test fun noEmptyStateListIsKnownBeforeTheDatabaseAnswers() = runBlocking {
        val vm = app()
        val lists = listOf(
            vm.homeTotalsKnown to vm.homeTotals, vm.homeRowsKnown to vm.homeRows, vm.holdingsKnown to vm.holdings,
            vm.recurringKnown to vm.recurring, vm.budgetsKnown to vm.budgets, vm.pillarsKnown to vm.pillars,
        )
        for ((known, _) in lists) assertFalse(known.state.value, "known before any screen watches it")
        for ((known, list) in lists) {
            val screen = launch { list.collect {} }
            withTimeout(10_000) { known.state.first { it } }
            screen.cancel()
        }
    }

    @Test fun investmentsAndPlanShowTheirDrawings() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT * 2) {
        showApp(app())
        waitFor(noExpenses)
        onNodeWithContentDescription("Plan").performSemanticsAction(SemanticsActions.OnClick)
        waitFor(budgetsHint)
        for (hint in listOf(paymentsHint, budgetsHint)) assertTrue(coinAbove(hint) > coinShare, "Plan draws a coin above \"$hint\"")
        onNodeWithContentDescription("Back").performSemanticsAction(SemanticsActions.OnClick)
        waitFor(noExpenses)
        openTab("Investments")
        waitFor(investmentsHint)
        assertTrue(coinAbove(investmentsHint) > coinShare, "Investments draws a coin above its sentence")
        tap("Add stock or ETF")
        // The new holding's screen, titled as the button, with a way back.
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithContentDescription("Back").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Add stock or ETF").assertExists()
    }

    @Test fun theSentenceSaysWhatIsMissingAndWhetherThePeriodIsOver() {
        val today = LocalDate(2026, 12, 9)
        assertEquals("No expenses this month yet", nothingIn(Period.of(PeriodKind.MONTH, today), TxnKind.EXPENSE, today))
        // An earlier month of this year by its name alone.
        val march = Period.of(PeriodKind.MONTH, LocalDate(2026, 3, 1))
        assertEquals("No income in ${march.label().removeSuffix(" 2026")}", nothingIn(march, TxnKind.INCOME, today))
        assertEquals("No income this week yet", nothingIn(Period.of(PeriodKind.WEEK, today), TxnKind.INCOME, today))
        assertEquals("Nothing in 2026 yet", nothingIn(Period.of(PeriodKind.YEAR, today), null, today))
        assertEquals("Nothing in 2024", nothingIn(Period.of(PeriodKind.YEAR, LocalDate(2024, 5, 1)), null, today))
        assertEquals("Nothing yet", nothingIn(Period.of(PeriodKind.ALL), null, today))
        assertEquals("No expenses in ${Period.of(PeriodKind.MONTH, LocalDate(2025, 3, 1)).label()}", nothingIn(Period.of(PeriodKind.MONTH, LocalDate(2025, 3, 1)), TxnKind.EXPENSE, today))
    }

    private fun ComposeUiTest.show(reduceMotion: Boolean, content: @Composable () -> Unit) = setContent {
        CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP), LocalReduceMotion provides reduceMotion) {
            MaterialTheme { Surface { content() } }
        }
    }

    /**
     * Shows [illustration]'s empty hint with the clock stopped and returns the pictures of its first frame, 200 ms in and
     * 700 ms in; checks that from 700 ms on nothing moves.
     */
    private fun ComposeUiTest.appearing(illustration: Illustration, reduceMotion: Boolean): Triple<List<Int>, List<Int>, List<Int>> {
        var shown by mutableStateOf(false)
        show(reduceMotion) { if (shown) EmptyHint("Nothing here yet", illustration) }
        waitForIdle()
        mainClock.autoAdvance = false
        shown = true
        mainClock.advanceTimeByFrame()
        val first = pixels()
        mainClock.advanceTimeBy(200)
        val falling = pixels()
        if (!reduceMotion) png("empty-coin-${illustration.name.lowercase()}-200ms")
        mainClock.advanceTimeBy(500)
        val landed = pixels()
        mainClock.advanceTimeBy(2_000)
        assertEquals(landed, pixels(), "$illustration: from 700 ms on, nothing moves")
        return Triple(first, falling, landed)
    }

    @Test fun theCoinFallsIntoPlaceOnceAsTheDrawingAppears() {
        for (illustration in Illustration.entries) runDesktopComposeUiTest(400, 500) {
            // Each drawing as the first after a launch.
            coinDropped = false
            val (first, falling, landed) = appearing(illustration, reduceMotion = false)
            assertNotEquals(landed, first, "$illustration: the coin starts out of sight")
            assertNotEquals(landed, falling, "$illustration: 200 ms in, the coin is still falling")
            png("empty-coin-${illustration.name.lowercase()}")
        }
    }

    /** With the clock stopped, steps a frame at a time until [text] is on screen: the database answers off the clock. */
    private fun ComposeUiTest.stepUntil(text: String) {
        val deadline = System.currentTimeMillis() + 10_000
        while (onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) {
            check(System.currentTimeMillis() < deadline) { "\"$text\" never came" }
            Thread.sleep(20)
            mainClock.advanceTimeByFrame()
        }
    }

    @Test fun theCoinDropsOnlyInTheFirstDrawingAfterTheAppStarts() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = app()
        showApp(vm)
        waitFor(noExpenses)
        mainClock.advanceTimeBy(1_000)
        // Home goes to the pizza's month, then back to this month as the arrows would: the coin in the frame it is back.
        fun backToThisMonth(newLaunch: Boolean = false): Float {
            vm.setHomePeriod(Period.of(PeriodKind.MONTH, yearAgo))
            // Until the drawing is gone. Its sentence names the pizza's month in the next frame, but the drawing stays
            // until the database answers for that month: back to this month before then, the same drawing would stay,
            // its coin in place.
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("No expenses", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
            // The app starts anew only now, with no drawing left whose start could still mark the coin as dropped.
            if (newLaunch) coinDropped = false
            mainClock.autoAdvance = false
            vm.setHomePeriod(month)
            stepUntil(noExpenses)
            val coin = coinNowAbove(noExpenses)
            mainClock.autoAdvance = true
            return coin
        }
        assertTrue(backToThisMonth() > coinShare, "the second drawing shows its coin in place from its first frame")
        assertTrue(backToThisMonth(newLaunch = true) < coinShare, "after a new launch, the first drawing's coin starts out of sight")
    }

    @Test fun whileMotionIsReducedTheCoinIsInPlaceFromTheFirstFrame() {
        for (illustration in Illustration.entries) runDesktopComposeUiTest(400, 500) {
            val (first, falling, landed) = appearing(illustration, reduceMotion = true)
            assertEquals(landed, first, "$illustration: the first frame")
            assertEquals(landed, falling, "$illustration: 200 ms in")
        }
    }

    /** The four empty screens, each opened on a fresh app; [check] runs on each with its sentence. */
    private fun emptyScreens(fontScale: Float, height: Int = PHONE_HEIGHT, theme: ThemeMode = ThemeMode.LIGHT, check: ComposeUiTest.(screen: String) -> Unit) {
        for (screen in listOf("home", "search", "investments", "plan")) runDesktopComposeUiTest(PHONE_WIDTH, height) {
            val vm = app().also { it.setTheme(theme) }
            showApp(vm, fontScale)
            waitFor(noExpenses)
            when (screen) {
                "search" -> searchPizza()
                "investments" -> { openTab("Investments"); waitFor(investmentsHint) }
                "plan" -> { onNodeWithContentDescription("Plan").performSemanticsAction(SemanticsActions.OnClick); waitFor(paymentsHint) }
            }
            // Past the coin's fall, so that the pictures show it in place.
            mainClock.advanceTimeBy(1_000)
            check(screen)
        }
    }

    @Test fun noWordBreaksUpTo200PercentAndTheSentenceStaysUnderItsDrawing() {
        for (scale in listOf(1f, 1.5f, 2f)) emptyScreens(scale, height = PHONE_HEIGHT * 2) { screen ->
            val at = "$screen at ${(scale * 100).toInt()} %"
            assertEquals(emptyList(), brokenWords(), at)
            val sentence = when (screen) {
                "home" -> noExpenses
                "search" -> noMatch
                "investments" -> investmentsHint
                else -> paymentsHint
            }
            assertTrue(coinAbove(sentence) > coinShare, "$at: the drawing is above the sentence, at its size")
        }
    }

    @Test fun pictures() {
        if (shots == null) return
        for (theme in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) for (scale in listOf(1f, 2f)) emptyScreens(scale, theme = theme) { screen ->
            png("empty-$screen-${theme.name.lowercase()}-${(scale * 100).toInt()}")
        }
        // The app icon's own colours, on Home.
        for (theme in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            showApp(app().also { it.setTheme(theme); it.setColors(ColorTheme.TASCA) })
            waitFor(noExpenses)
            mainClock.advanceTimeBy(1_000)
            png("empty-home-tasca-${theme.name.lowercase()}")
        }
    }
}
