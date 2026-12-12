package app.tasca

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import app.tasca.data.CategoryKind
import app.tasca.data.Ledger
import app.tasca.data.NetWorth
import app.tasca.data.NetWorthPoint
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.StatsPage
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Stats in pages: Spending, with the account picker and the months, and Net worth, with the chart alone. A tap on the
 * segmented control at the top changes page, and Stats opens on the page last shown. PNGs of both pages at two widths,
 * light and dark, at 100 % and 200 % text, are written only with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class StatsPagesTest {
    private val today = today()

    /** Six months of made-up pay and spending in three categories, on the 1st of each month, and a year of net worth points. */
    private fun ledger(): Ledger = inMemoryLedger().also { ledger ->
        runBlocking {
            ledger.ensureSeeded()
            val main = ledger.dao.accounts().first().id
            val categories = ledger.dao.categories()
            val pay = categories.first { it.kind == CategoryKind.INCOME }.id
            val spending = categories.filter { it.kind == CategoryKind.EXPENSE }.take(3).map { it.id }
            ledger.dao.insertTxns((0..5).flatMap { m ->
                val date = today.minus(m, DateTimeUnit.MONTH).let { LocalDate(it.year, it.month, 1) }
                listOf(Txn(kind = TxnKind.INCOME, amountCents = 210_000, date = date, accountId = main, categoryId = pay)) +
                    spending.mapIndexed { i, c ->
                        Txn(kind = TxnKind.EXPENSE, amountCents = 65_000L - i * 22_000L + m * 3_000L, date = date, accountId = main, categoryId = c)
                    }
            })
            ledger.dao.insertPoints((0 until 400).map { i ->
                NetWorthPoint(today.minus(399 - i, DateTimeUnit.DAY), NetWorth(1_500_000L + i * 2_000L, 2_500_000L + (i / 30) * 40_000L, i * 400L))
            })
        }
    }

    private fun page(label: String) = hasText(label) and isTab

    private fun ComposeUiTest.count(text: String) = onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun ComposeUiTest.stats(vm: AppViewModel, fontScale: Float = 1f, haptics: RecordedHaptics? = null) {
        showApp(vm, fontScale, haptics)
        waitFor("Expenses")
        openTab("Stats")
    }

    @Test fun aTapChangesPageAndTheMonthsAndAccountsStayOnSpending() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val ledger = ledger()
        val haptics = RecordedHaptics()
        val vm = AppViewModel(ledger, tempSettings())
        stats(vm, haptics = haptics)
        waitFor("This month")
        onNode(page("Spending")).assertIsSelected()
        onNode(page("Net worth")).assertIsNotSelected()
        for (label in listOf("Total", "3M", "6M", "1Y", "Custom")) waitFor(label)
        assertEquals(1, onAllNodesWithContentDescription("Settings").fetchSemanticsNodes().size, "one Settings, beside the pages")

        // An account picked on Spending: the chart still shows them all, and says nothing about it.
        vm.selectedAccount.value = runBlocking { ledger.dao.accounts().first().id }
        haptics.felt.clear()
        openTab("Net worth")
        waitFor("Gain or loss")
        onNode(page("Net worth")).assertIsSelected()
        onNode(page("Spending")).assertIsNotSelected()
        assertEquals(listOf(HapticFeedbackType.SegmentTick), haptics.felt, "one tick for the new page")
        for (gone in listOf("This month", "Total", "3M", "6M", "Custom", "Net worth, all accounts")) assertEquals(0, count(gone), gone)
        assertEquals(1, count("1Y"), "the chart's own range")
        assertEquals(1, onAllNodesWithContentDescription("Settings").fetchSemanticsNodes().size, "Settings on every page")

        openTab("Net worth")
        waitForIdle()
        assertEquals(1, haptics.felt.size, "the page already shown changes nothing")

        openTab("Spending")
        waitFor("This month")
        onNode(page("Spending")).assertIsSelected()
        assertEquals(0, count("Gain or loss"))
    }

    @Test fun statsOpensOnThePageLastShown() {
        val ledger = ledger()
        val settings = tempSettings()
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = AppViewModel(ledger, settings)
            assertEquals(StatsPage.SPENDING, vm.statsPage.value, "Spending until another page is picked")
            stats(vm)
            waitFor("This month")
            openTab("Net worth")
            waitFor("Gain or loss")
            openTab("Home")
            waitFor("Expenses")
            openTab("Stats")
            waitFor("Gain or loss")
            onNode(page("Net worth")).assertIsSelected()
            assertEquals(0, count("This month"))
        }
        runBlocking { withTimeout(5_000) { settings.prefs.first { it.statsPage == StatsPage.NET_WORTH } } }
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            stats(AppViewModel(ledger, settings))
            waitFor("Gain or loss")
            onNode(page("Net worth")).assertIsSelected()
        }
    }

    /** On a 360 dp phone at 200 % text, the pages' names shrink rather than break, and neither page breaks a word. */
    @Test fun bothPagesKeepTheirWordsWholeOnANarrowPhoneAtLargeText() = runDesktopComposeUiTest((360 * PX_PER_DP).toInt(), (640 * PX_PER_DP).toInt()) {
        stats(AppViewModel(ledger(), tempSettings()), fontScale = 2f)
        waitFor("This month")
        for (label in listOf("Spending", "Net worth")) assertWhole(hasText(label), "the $label page's name")
        assertEquals(emptyList(), brokenWords(), "Spending")
        openTab("Net worth")
        waitFor("Gain or loss")
        assertEquals(emptyList(), brokenWords(), "Net worth")
    }

    @Test fun screenshots() {
        assumeTrue("only with -Pscreenshots", shots != null)
        for ((width, height) in listOf(411 to 914, 360 to 640)) for (dark in listOf(false, true)) for (scale in listOf(1f, 2f)) {
            for (page in StatsPage.entries) runDesktopComposeUiTest((width * PX_PER_DP).toInt(), (height * PX_PER_DP).toInt()) {
                val vm = AppViewModel(ledger(), tempSettings())
                vm.setTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
                vm.setStatsPage(page)
                stats(vm, scale)
                waitFor(if (page == StatsPage.SPENDING) "This month" else "Gain or loss")
                waitForIdle()
                val name = page.name.lowercase().replace('_', '-')
                png("stats-$name-$width-${if (dark) "dark" else "light"}-${(scale * 100).toInt()}")
            }
        }
    }
}
