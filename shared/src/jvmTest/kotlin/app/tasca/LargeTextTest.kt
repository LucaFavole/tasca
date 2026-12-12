package app.tasca

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import app.tasca.data.Fund
import app.tasca.data.FundProfile
import app.tasca.data.Holding
import app.tasca.data.Ledger
import app.tasca.data.LookThrough
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.AssetClass
import app.tasca.domain.CapSize
import app.tasca.domain.Money
import app.tasca.domain.Sector
import app.tasca.domain.Spoken
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.screens.EMPTY
import app.tasca.ui.screens.relativeDay
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Investments, its Breakdown and Accounts on a 411 dp phone, from the usual text size up to 200 %: no word breaks
 * across two lines, no account name is cut short, and the Investments total stays whole. PNGs at 180 % and 200 % are
 * written only with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class LargeTextTest {
    private val prices = mapOf("WORLD.MI" to 98.76, "BOND.MI" to 101.23, "ACME.MI" to 23.45)

    // Made-up figures, large enough to crowd a line at large text. Main: 250.000 €, of which 200.000 € bought what is
    // now worth 1500 × 98,76 + 600 × 101,23 = 208.878 €. Savings: 12.500 €, of which 8.000 € bought 400 × 23,45 = 9.380 €.
    private val mainCash = Money.format(5_000_000)
    private val mainValue = Money.format(20_887_800)
    private val cash = "Cash " + Money.format(5_450_000)
    private val invested = "Investments " + Money.format(21_825_800)
    private val total = Money.format(21_825_800)

    private val scales = listOf(1f, 1.3f, 1.5f, 1.8f, 2f)

    private fun ledger(): Ledger = inMemoryLedger { url, _ ->
        val symbol = url.substringAfter("/chart/").substringBefore("?")
        body(chartJson(symbol, prices.getValue(symbol)))
    }.also { ledger ->
        runBlocking {
            ledger.ensureSeeded()
            val main = ledger.dao.accounts().first()
            ledger.dao.upsertAccount(main.copy(initialCents = 25_000_000))
            val savings = ledger.dao.upsertAccount(main.copy(id = 0, name = "Savings", code = "", initialCents = 1_250_000))
            // An income and an expense of the same amount this month give Stats figures to show and leave every balance as it is.
            for (kind in listOf(TxnKind.INCOME, TxnKind.EXPENSE)) {
                val category = ledger.dao.categories().first { it.kind.name == kind.name }
                ledger.dao.upsertTxn(Txn(kind = kind, amountCents = 480_050, date = today(), accountId = main.id, categoryId = category.id))
            }
            ledger.dao.upsertHolding(Holding(accountId = main.id, symbol = "WORLD.MI", name = "FTSE All-World ETF", quantity = 1500.0, investedCents = 14_000_000))
            ledger.dao.upsertHolding(Holding(accountId = main.id, symbol = "BOND.MI", name = "Euro Government Bond ETF", quantity = 600.0, investedCents = 6_000_000))
            ledger.dao.upsertHolding(Holding(accountId = savings, symbol = "ACME.MI", name = "Acme", quantity = 400.0, investedCents = 800_000))
            ledger.dao.upsertFund(Fund(
                "WORLD.MI",
                FundProfile(type = "ETF", fetchedAt = 1),
                LookThrough(
                    assets = mapOf(AssetClass.STOCKS to 1.0),
                    countries = mapOf("US" to 0.6, "DE" to 0.2, "JP" to 0.11, "CN" to 0.09),
                    sectors = mapOf(Sector.TECHNOLOGY to 0.3, Sector.FINANCIAL_SERVICES to 0.2, Sector.HEALTHCARE to 0.2, Sector.CONSUMER_CYCLICAL to 0.3),
                    sizes = mapOf(CapSize.LARGE to 0.85, CapSize.MID to 0.1, CapSize.SMALL to 0.05),
                    fetchedAt = 1,
                ),
            ))
            ledger.dao.upsertFund(Fund("BOND.MI", FundProfile(type = "ETF", fetchedAt = 1), LookThrough(assets = mapOf(AssetClass.BONDS to 1.0), fetchedAt = 1)))
            ledger.dao.upsertFund(Fund("ACME.MI", FundProfile(type = "EQUITY", sectors = mapOf(Sector.UTILITIES to 1.0), country = "Italy", fetchedAt = 1)))
        }
    }

    /** The whole app at [fontScale] on Investments, its prices fetched; Accounts shows them from then on. */
    private fun ComposeUiTest.investments(fontScale: Float) {
        showApp(AppViewModel(ledger(), tempSettings()), fontScale)
        waitFor("Expenses")
        openTab("Investments")
        waitFor(total)
    }

    /** The vertical middle of the text: the clickable "Investments …" counts its padding in its bounds, "Cash …" doesn't. */
    private fun ComposeUiTest.middle(text: String) = onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center.y

    /** Tall enough for every row of each screen at once, so that none is left uncomposed. */
    private val wholeScreen = 6400

    @Test fun noWordBreaksAndNoAccountNameIsCutShortAtAnyTextSize() {
        for (scale in scales) runDesktopComposeUiTest(PHONE_WIDTH, wholeScreen) {
            val at = "at ${(scale * 100).toInt()} %"
            investments(scale)
            waitFor("FTSE All-World ETF")
            val broken = brokenWords().map { "Investments $at: $it" }.toMutableList()
            onNodeWithText("Breakdown").performClick()
            waitFor("N. America")
            broken += brokenWords().map { "Breakdown $at: $it" }
            openTab("Accounts")
            waitFor("Net worth")
            broken += brokenWords().map { "Accounts $at: $it" }
            assertEquals(emptyList(), broken)
            for (name in listOf("Main", "Savings")) {
                assertFalse(onNodeWithText(name, useUnmergedTree = true).fetchSemanticsNode().textLayout().isLineEllipsized(0), "$name is cut short $at")
            }
        }
    }

    @Test fun investmentsKeepsItsTotalWhole() {
        for (scale in scales) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            investments(scale)
            assertWhole(hasText(total), "Investments' total at ${(scale * 100).toInt()} %")
        }
    }

    /**
     * Stats breaks no word on either page, and keeps its pages' names, its account picker and every range whole; at the
     * usual text size the picker and the ranges share one line.
     */
    @Test fun statsKeepsItsPagesAccountPickerAndRangesWhole() {
        for (scale in scales) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val at = "at ${(scale * 100).toInt()} %"
            investments(scale)
            openTab("Stats")
            waitFor("This month")
            assertEquals(emptyList(), brokenWords(), "Stats' Spending $at")
            for (label in listOf("Spending", "Net worth", "Total", "3M", "6M", "1Y", "Custom")) assertWhole(hasText(label), "Stats' $label $at")
            if (scale == 1f) assertEquals(middle("Total"), middle("Custom"), "Stats' top row")
            if (scale == 2f) png("stats-top-row-200")
            openTab("Net worth")
            // The card says when the chart starts, or shows the day Tasca may have recorded meanwhile.
            waitUntil(timeoutMillis = 10_000) { listOf(EMPTY, "Gain or loss").any { onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() } }
            assertEquals(emptyList(), brokenWords(), "Stats' Net worth $at")
        }
    }

    /** Settings' Vibration row breaks no word, whatever the text size. */
    @Test fun settingsKeepsItsVibrationRowWhole() {
        for (scale in scales) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            investments(scale)
            onNodeWithContentDescription("Settings").performSemanticsAction(SemanticsActions.OnClick)
            waitFor("Default accounts")
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Vibration"))
            waitForIdle()
            assertEquals(emptyList(), brokenWords(), "Settings at ${(scale * 100).toInt()} %")
            if (scale == 2f) png("settings-vibration-200")
            if (scale == 1f) png("settings-vibration")
        }
    }

    /**
     * A transaction's Expense, Income and Transfer buttons each keep their word whole, whatever the text size, on this
     * phone and on a 360 dp one. The selected button's word leaves room on its left for the check mark and stays inside
     * the button's own padding.
     */
    @Test fun theKindButtonsKeepTheirWordsWhole() {
        val kinds = listOf("Expense", "Income", "Transfer")
        for (width in listOf(PHONE_WIDTH, 720)) for (scale in scales) runDesktopComposeUiTest(width, PHONE_HEIGHT) {
            val at = "${width / 2} dp at ${(scale * 100).toInt()} %"
            showApp(AppViewModel(ledger(), tempSettings()), scale)
            waitFor("Expenses")
            onNodeWithContentDescription("Add transaction").performSemanticsAction(SemanticsActions.OnClick)
            waitFor("New transaction")
            for (selected in kinds) {
                onNodeWithText(selected).performSemanticsAction(SemanticsActions.OnClick)
                waitForIdle()
                for (kind in kinds) assertWhole(hasText(kind), "$kind with $selected selected, $at")
                val button = onNode(hasText(selected) and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)).fetchSemanticsNode().boundsInRoot
                val word = onNodeWithText(selected, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                // In px at 2 px a dp: the 18 dp check mark on the left, and Material's 12 dp padding on each side.
                assertTrue(word.left - button.left >= 2 * (12 + 18), "$selected leaves no room for its check mark, $at")
                assertTrue(button.right - word.right >= 2 * 12, "$selected runs into its button's edge, $at")
            }
            if (width == PHONE_WIDTH && scale == 2f) png("kind-buttons-200")
        }
    }

    /**
     * A new transaction's date chips each keep their word, or the date picked, on one line whatever the text size, on
     * this phone and on a 360 × 640 dp one: a chip that doesn't fit beside the others moves to the next line. At the
     * usual text size the three share one line.
     */
    @Test fun theDateChipsKeepTheirWordsWhole() {
        val picked = today().minus(20, DateTimeUnit.DAY)
        for ((width, height) in phones) for (scale in scales) for (custom in listOf(false, true)) runDesktopComposeUiTest(width, height) {
            val vm = emptyApp()
            // A spoken entry is a way to open a new transaction on a day that is neither today nor yesterday.
            if (custom) vm.spoken = Spoken(null, TxnKind.EXPENSE, null, "", picked)
            newEntry(vm, scale)
            val last = if (custom) relativeDay(picked) else "Pick…"
            assertChipsWhole(listOf("Today", "Yesterday", last), width, scale, "date-chips-${if (custom) "date" else "pick"}")
        }
    }

    /**
     * The chips that say how often a new transaction or regular payment repeats each keep their word on one line
     * whatever the text size, on this phone and on a 360 × 640 dp one: a chip that doesn't fit beside the others moves
     * to the next line. At the usual text size they share one line.
     */
    @Test fun theRepeatChipsKeepTheirWordsWhole() {
        for ((width, height) in phones) for (scale in scales) for (regular in listOf(false, true)) runDesktopComposeUiTest(width, height) {
            newEntry(emptyApp(), scale, regular)
            val labels = listOf(if (regular) "Daily" else "Never", "Weekly", "Monthly", "Yearly")
            assertChipsWhole(labels, width, scale, "repeat-chips-${if (regular) "regular" else "transaction"}")
        }
    }

    /** This phone and a 360 × 640 dp one, in px. */
    private val phones = listOf(PHONE_WIDTH to PHONE_HEIGHT, 720 to 1280)

    private fun emptyApp() = AppViewModel(inMemoryLedger().also { runBlocking { it.ensureSeeded() } }, tempSettings())

    /** The whole app at [fontScale] on a new transaction, or on a new regular payment when [regular]. */
    private fun ComposeUiTest.newEntry(vm: AppViewModel, fontScale: Float, regular: Boolean = false) {
        showApp(vm, fontScale)
        waitFor("Expenses")
        if (regular) {
            onNodeWithContentDescription("Plan").performSemanticsAction(SemanticsActions.OnClick)
            waitFor("Regular payments")
            onAllNodesWithText("Add").onFirst().performSemanticsAction(SemanticsActions.OnClick)
            waitFor("New regular payment")
        } else {
            onNodeWithContentDescription("Add transaction").performSemanticsAction(SemanticsActions.OnClick)
            waitFor("New transaction")
        }
    }

    /**
     * The row of chips [labels] is scrolled into view, since a row below the fold has no bounds to compare, and each
     * chip keeps its word on one line; at the usual text size they share one line. PNGs of the row at 100 % and 200 %
     * are named after [picture] and the phone.
     */
    private fun ComposeUiTest.assertChipsWhole(labels: List<String>, width: Int, scale: Float, picture: String) {
        val at = "${width / 2} dp at ${(scale * 100).toInt()} %"
        onNodeWithText(labels.last()).performScrollTo()
        for (label in labels) assertWhole(hasText(label), "The chip $label, $at")
        if (scale == 1f) assertEquals(middle(labels.first()), middle(labels.last()), "the chips' line, $at")
        if (scale == 1f || scale == 2f) png("$picture-${width / 2}dp-${(scale * 100).toInt()}")
    }

    /** At the usual text size each pair of figures stays side by side, as it always was. */
    @Test fun atTheUsualTextSizeEachPairOfFiguresStaysOnOneLine() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        investments(1f)
        assertEquals(middle("cash $mainCash"), middle(mainValue), "Main's line on Investments")
        openTab("Accounts")
        waitFor("Net worth")
        assertEquals(middle(cash), middle(invested), "the Accounts header")
        assertEquals(middle(mainCash), middle(mainValue), "Main's row on Accounts")
    }

    @Test fun pictures() {
        if (shots == null) return
        for (scale in listOf(1.8f, 2f)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val at = (scale * 100).toInt()
            investments(scale)
            png("large-text-$at-investments")
            onNodeWithText("Breakdown").performClick()
            waitForIdle()
            png("large-text-$at-breakdown")
            openTab("Accounts")
            waitFor("Net worth")
            png("large-text-$at-accounts")
        }
    }
}
