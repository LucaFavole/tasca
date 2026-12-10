package app.tasca

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import app.tasca.data.CategoryKind
import app.tasca.data.Ledger
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.Money
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.screens.LONG_MONTH
import app.tasca.ui.screens.format
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.yearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Stats lists the categories of the month tapped in its chart, and a category opens its own history with that
 * month's transactions. PNGs, also at 200 % text, are written only with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class StatsExploreTest {
    private val now = today().yearMonth
    private val last = now.minus(1, DateTimeUnit.MONTH)

    // Made-up amounts. Bollette: 70,00 € two months ago and 50,00 € last month, so a usual month is 60 €.
    private fun ledger(): Ledger = inMemoryLedger().also { ledger ->
        runBlocking {
            ledger.ensureSeeded()
            val main = ledger.dao.accounts().first().id
            val expenses = ledger.dao.categories().filter { it.kind == CategoryKind.EXPENSE }.associate { it.name to it.id }
            fun spend(category: String, cents: Long, monthsAgo: Int, note: String) = Txn(
                kind = TxnKind.EXPENSE, amountCents = cents, accountId = main, categoryId = expenses.getValue(category), note = note,
                date = if (monthsAgo == 0) today() else now.minus(monthsAgo, DateTimeUnit.MONTH).firstDay,
            )
            ledger.dao.insertTxns(listOf(
                spend("Bollette", 7_000, 2, "Power"),
                spend("Bollette", 5_000, 1, "Water"),
                spend("Bollette", 3_000, 0, "Gas"),
                spend("Viaggi", 8_000, 0, "Train"),
            ))
        }
    }

    private fun ComposeUiTest.stats(fontScale: Float = 1f) {
        // Last month's recap would open over Home and its tabs: this test is about Stats.
        showApp(AppViewModel(ledger(), tempSettings()).apply { setMonthRecap(false) }, fontScale)
        waitFor("Expenses")
        openTab("Stats")
        waitFor("This month")
        reach("Spending in ${now.format(LONG_MONTH)}")
    }

    /** Scrolls the screen's list until [text] is on it: at large text the list keeps its lower cards off screen. */
    private fun ComposeUiTest.reach(text: String) {
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))
        waitForIdle()
    }

    private fun ComposeUiTest.tap(month: YearMonth) =
        onNode(hasContentDescription(month.format(LONG_MONTH))).performSemanticsAction(SemanticsActions.OnClick)

    private fun ComposeUiTest.count(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test fun aTappedMonthListsItsCategoriesAndACategoryOpensItsHistory() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        stats()
        assertEquals(1, count("Viaggi"))
        // Viaggi has no finished month, so only Bollette has a usual month.
        assertEquals(1, count("A usual month: "))
        waitFor("A usual month: ${Money.format(6_000, true)}")
        png("stats-explore")

        tap(last)
        waitFor("Spending in ${last.format(LONG_MONTH)}")
        assertEquals(0, count("Viaggi"))

        onNode(hasText("Bollette")).performSemanticsAction(SemanticsActions.OnClick)
        waitFor("Month by month")
        waitFor(Money.format(5_000))
        waitFor("A usual month: ${Money.format(6_000, true)} · ${Money.format(1_000, true)} less")
        assertEquals(1, count("Water"))
        assertEquals(0, count("Gas"))
        png("stats-explore-category")

        tap(now)
        waitFor("Gas", substring = true)
        assertEquals(0, count("Water"))
        // The month still running is not compared with a usual one.
        assertEquals(0, count(" less"))
    }

    @Test fun bothScreensAtTwiceTheTextSize() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        stats(fontScale = 2f)
        png("stats-explore-200")
        reach("Income and expenses")
        tap(last)
        reach("Spending in ${last.format(LONG_MONTH)}")
        reach("Bollette")
        png("stats-explore-categories-200")
        onNode(hasText("Bollette")).performSemanticsAction(SemanticsActions.OnClick)
        waitFor("Month by month")
        waitFor("Water", substring = true)
        png("stats-explore-category-200")
    }
}
