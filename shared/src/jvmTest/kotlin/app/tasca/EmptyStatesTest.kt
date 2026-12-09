package app.tasca

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import app.tasca.ui.ILLUSTRATION_SIZE
import app.tasca.ui.Illustration
import app.tasca.ui.LocalReduceMotion
import app.tasca.ui.components.EmptyHint
import app.tasca.ui.screens.nothingIn
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The drawings of empty screens: Home with nothing in its period or nothing that matches a search, Investments with
 * nothing held and Plan with nothing planned show a drawing, a sentence under it and their actions, which work. The
 * coin falls into place once as a drawing appears and is still after 600 ms; while the phone reduces motion it is in
 * place from the first frame. No word breaks up to 200 % text. PNGs are written only with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class EmptyStatesTest {
    /** Made up: a pizza a year ago, so that this month is empty and a search for it finds nothing in it. */
    private val note = "Pizza with friends"

    private fun app(): AppViewModel = AppViewModel(
        inMemoryLedger().also { ledger ->
            runBlocking {
                ledger.ensureSeeded()
                val main = ledger.dao.accounts().first()
                val food = ledger.dao.categories().first { it.kind == CategoryKind.EXPENSE }
                val yearAgo = today().minus(1, DateTimeUnit.YEAR)
                ledger.dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = 1_850, date = yearAgo, accountId = main.id, categoryId = food.id, note = note))
            }
        },
        tempSettings(),
    )

    private val month = Period.of(PeriodKind.MONTH)
    private val noExpenses = nothingIn(month, TxnKind.EXPENSE)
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
     * How much of the square just above [text], where its drawing is, differs from that square's corner, which every
     * drawing leaves empty: a share from 0 to 1.
     */
    private fun ComposeUiTest.drawnAbove(text: String): Float {
        val words = onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val image = onAllNodes(isRoot()).onLast().captureToImage().toAwtImage()
        val side = (ILLUSTRATION_SIZE.value * PX_PER_DP).toInt()
        // The drawing ends 12 dp above the sentence and is centred over it.
        val bottom = words.top.toInt() - (12 * PX_PER_DP).toInt()
        val left = words.center.x.toInt() - side / 2
        val corner = image.getRGB(left + 1, bottom - side + 1)
        var drawn = 0
        for (y in bottom - side until bottom) for (x in left until left + side) if (far(image.getRGB(x, y), corner)) drawn++
        return drawn.toFloat() / (side * side)
    }

    private fun far(a: Int, b: Int) = (0..16 step 8).any { abs((a shr it and 0xFF) - (b shr it and 0xFF)) > 24 }

    @Test fun anEmptyMonthShowsThePocketAndAddsAnExpense() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        showApp(app())
        waitFor(noExpenses)
        assertTrue(drawnAbove(noExpenses) > 0.05f, "the pocket is drawn above the sentence")
        tap("Add an expense")
        waitFor("New transaction")
        onNode(hasText("Expense") and isSelected).assertExists()
    }

    @Test fun withIncomeShownItAddsIncome() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        showApp(app())
        waitFor(noExpenses)
        tap("Income")
        waitFor(nothingIn(month, TxnKind.INCOME))
        tap("Add income")
        waitFor("New transaction")
        onNode(hasText("Income") and isSelected).assertExists()
    }

    @Test fun aSearchThatMatchesNothingOffersAllTime() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        showApp(app())
        waitFor(noExpenses)
        searchPizza()
        assertTrue(drawnAbove(noMatch) > 0.05f, "the magnifier is drawn above the sentence")
        tap("Search all time")
        waitFor("All time")
        waitFor(note, substring = true)
    }

    @Test fun investmentsAndPlanShowTheirDrawings() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT * 2) {
        showApp(app())
        waitFor(noExpenses)
        onNodeWithContentDescription("Plan").performSemanticsAction(SemanticsActions.OnClick)
        waitFor(budgetsHint)
        for (hint in listOf(paymentsHint, budgetsHint)) assertTrue(drawnAbove(hint) > 0.05f, "Plan draws above \"$hint\"")
        onNodeWithContentDescription("Back").performSemanticsAction(SemanticsActions.OnClick)
        waitFor(noExpenses)
        openTab("Investments")
        waitFor(investmentsHint)
        assertTrue(drawnAbove(investmentsHint) > 0.05f, "Investments draws above its sentence")
        tap("Add stock or ETF")
        // The new holding's screen, titled as the button, with a way back.
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithContentDescription("Back").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Add stock or ETF").assertExists()
    }

    @Test fun theSentenceSaysWhatIsMissingAndWhetherThePeriodIsOver() {
        val today = LocalDate(2026, 12, 9)
        val december = Period.of(PeriodKind.MONTH, today)
        assertTrue(nothingIn(december, TxnKind.EXPENSE, today).let { it.startsWith("No expenses in ") && it.endsWith(" yet") })
        assertEquals("No income this week yet", nothingIn(Period.of(PeriodKind.WEEK, today), TxnKind.INCOME, today))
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
            val (first, falling, landed) = appearing(illustration, reduceMotion = false)
            assertNotEquals(landed, first, "$illustration: the coin starts out of sight")
            assertNotEquals(landed, falling, "$illustration: 200 ms in, the coin is still falling")
            png("empty-coin-${illustration.name.lowercase()}")
        }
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
            assertTrue(drawnAbove(sentence) > 0.05f, "$at: the drawing is above the sentence, at its size")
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
