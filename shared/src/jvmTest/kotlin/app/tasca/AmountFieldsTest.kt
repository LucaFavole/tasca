package app.tasca

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewModelScope
import app.tasca.data.Account
import app.tasca.data.Budget
import app.tasca.data.CategoryKind
import app.tasca.data.Goal
import app.tasca.data.Holding
import app.tasca.data.TxnKind
import app.tasca.domain.Money
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.ShowAmounts
import app.tasca.ui.formatQuantity
import app.tasca.ui.screens.AccountsScreen
import app.tasca.ui.screens.EditHoldingScreen
import app.tasca.ui.screens.GoalsScreen
import app.tasca.ui.screens.PlanScreen
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The fields where an amount is typed by hand read it as the keypad and the pillars' settings do: "5.000" is
 * 5.000 €, not 5 €, "1.234,56" and "12,5" keep their cents, and what doesn't read as an amount says so and can't be
 * saved. Buy more shows the shares as read and its total before it buys, so that shares read otherwise than meant show.
 * A trade or a holding worth more than the largest amount Tasca reads is refused. Amounts are made up.
 */
@OptIn(ExperimentalTestApi::class)
class AmountFieldsTest {
    private val ledger = inMemoryLedger { _, _ -> error("offline") }.also { runBlocking { it.ensureSeeded() } }
    private val vm = AppViewModel(ledger, tempSettings())

    @AfterTest fun close() {
        vm.viewModelScope.cancel()
        ledger.close()
    }

    private fun ComposeUiTest.show(content: @Composable () -> Unit) = setContent {
        CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, 1f)) {
            TascaTheme(ThemeMode.LIGHT) { Surface { ShowAmounts { content() } } }
        }
    }

    private fun ComposeUiTest.type(label: String, text: String) = onNode(hasSetTextAction() and hasText(label)).performTextReplacement(text)

    /** For a dialog's field whose label the screen behind it shares, as Shares on a holding. */
    private fun ComposeUiTest.typeInDialog(label: String, text: String) =
        onNode(hasSetTextAction() and hasText(label) and hasAnyAncestor(isDialog())).performTextReplacement(text)

    private fun ComposeUiTest.waitStored(what: String, check: suspend () -> Boolean) =
        waitUntil(conditionDescription = what, timeoutMillis = 5_000) { runBlocking { check() } }

    private fun account(name: String): Account? = runBlocking { ledger.dao.accounts().firstOrNull { it.name == name } }

    private fun ComposeUiTest.noError(text: String) = onAllNodesWithText(text).assertCountEquals(0)

    @Test fun anAccountsBalanceReadsThousandsCentsAndBelowZero() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        show { AccountsScreen(vm, PaddingValues(), {}, {}, {}, {}) }
        waitFor("Account")
        onNode(hasClickAction() and hasText("Account")).performClick()
        waitFor("New account")
        type("Name", "Card")
        type("Starting balance", "5.000")
        onNodeWithText("Save").performClick()
        waitStored("5.000 €") { account("Card")?.initialCents == 500_000L }

        val typed = listOf(
            "0" to 0L, "-1.234,56" to -123_456L, "12,5" to 1_250L, "1000" to 100_000L, "1,234.56" to 123_456L,
            "+5" to 500L, "5 000" to 500_000L, "\u20AC 50" to 5_000L, "1.234,56\u00A0\u20AC" to 123_456L,
        )
        for ((text, cents) in typed) {
            waitFor("Card")
            onNode(hasClickAction() and hasText("Card")).performClick()
            waitFor("Current balance")
            type("Current balance", text)
            onNodeWithText("Save").performClick()
            waitStored(text) { account("Card")?.initialCents == cents }
        }

        onNode(hasClickAction() and hasText("Card")).performClick()
        waitFor("Current balance")
        val error = "Write an amount, such as 1.234,56 or -50"
        for (partial in listOf("-", ",", "-1.")) {
            type("Current balance", partial)
            waitForIdle()
            noError(error)
            onNodeWithText("Save").assertIsEnabled()
        }
        for (bad in listOf("12,345", "1.234.56", "1.234,567", "123456789012345678", "-")) {
            type("Current balance", bad)
            onNodeWithText("Save").performClick()
            waitFor(error)
            onNodeWithText("Save").assertIsNotEnabled()
        }
        type("Current balance", "abc")
        waitFor(error)
        onNodeWithText("Save").assertIsNotEnabled()
        type("Current balance", "")
        onNodeWithText("Save").assertIsEnabled().performClick()
        waitForIdle()
        assertEquals(123_456L, account("Card")?.initialCents, "left empty, the balance stays as it was")
    }

    @Test fun theSignKeyPutsABalanceBelowZeroWithoutAMinusKey() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        show { AccountsScreen(vm, PaddingValues(), {}, {}, {}, {}) }
        waitFor("Account")
        onNode(hasClickAction() and hasText("Account")).performClick()
        waitFor("New account")
        type("Name", "Card")
        // The sign first, then the digits, as on an iPhone's keypad: they go after the sign.
        val starting = hasSetTextAction() and hasText("Starting balance")
        onNode(starting).performClick()
        onNodeWithContentDescription("Change the sign").assertHasClickAction().performClick()
        onNode(starting).performTextInput("50")
        onNodeWithText("Save").performClick()
        waitStored("-50") { account("Card")?.initialCents == -5_000L }

        // Flipped back, the digits stay.
        onNode(hasClickAction() and hasText("Card")).performClick()
        waitFor("Current balance")
        onNodeWithContentDescription("Change the sign").performClick()
        onNodeWithText("Save").performClick()
        waitStored("50") { account("Card")?.initialCents == 5_000L }
    }

    @Test fun savedUntouchedAnAmountStaysAsItWas() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val category = runBlocking { ledger.dao.categories().first { it.kind == CategoryKind.EXPENSE } }
        runBlocking {
            ledger.saveAccount(Account(name = "Card", color = 0, initialCents = -123_456))
            ledger.dao.upsertBudget(Budget(category.id, 123_456))
            ledger.saveGoal(Goal(name = "Car", amountCents = 1_234_560, due = today().yearMonth.plus(1, DateTimeUnit.YEAR)))
        }
        var page by mutableStateOf(0)
        show {
            when (page) {
                0 -> AccountsScreen(vm, PaddingValues(), {}, {}, {}, {})
                1 -> PlanScreen(vm, {}, {})
                else -> GoalsScreen(vm, adding = false) {}
            }
        }
        for ((i, row) in listOf("Card", category.name, "Car").withIndex()) {
            page = i
            waitFor(row)
            onNode(hasClickAction() and hasText(row)).performClick()
            waitFor("Save")
            onNodeWithText("Save").assertIsEnabled().performClick()
            waitForIdle()
        }
        assertEquals(-123_456L, account("Card")?.initialCents)
        assertEquals(123_456L, runBlocking { ledger.dao.budgets().single { it.categoryId == category.id }.monthlyCents })
        assertEquals(1_234_560L, runBlocking { ledger.dao.goals().single().amountCents })
    }

    @Test fun aBudgetReadsThousandsAndSavedEmptyGoes() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val category = runBlocking { ledger.dao.categories().first { it.kind == CategoryKind.EXPENSE } }
        runBlocking { ledger.dao.upsertBudget(Budget(category.id, 100_00)) }
        fun budget() = runBlocking { ledger.dao.budgets().firstOrNull { it.categoryId == category.id }?.monthlyCents }
        show { PlanScreen(vm, {}, {}) }

        for ((typed, cents) in listOf("1.200" to 120_000L, "1.234,56" to 123_456L, "12,5" to 1_250L, "1000" to 100_000L, "1.234,56 \u20AC" to 123_456L)) {
            waitFor(category.name)
            onNode(hasClickAction() and hasText(category.name)).performClick()
            waitFor("Monthly budget · ${category.name}")
            onNode(hasSetTextAction()).performTextReplacement(typed)
            onNodeWithText("Save").performClick()
            waitStored(typed) { budget() == cents }
        }

        onNode(hasClickAction() and hasText(category.name)).performClick()
        waitFor("Monthly budget · ${category.name}")
        val error = "Write an amount above zero, such as 1.200"
        onNode(hasSetTextAction()).performTextReplacement(",")
        waitForIdle()
        noError(error)
        for (bad in listOf("0", "12,345", "123456789012345678")) {
            onNode(hasSetTextAction()).performTextReplacement(bad)
            onNodeWithText("Save").performClick()
            waitFor(error)
            onNodeWithText("Save").assertIsNotEnabled()
        }
        onNode(hasSetTextAction()).performTextReplacement("-50")
        waitFor(error)
        onNodeWithText("Save").assertIsNotEnabled()
        assertEquals(123_456L, budget(), "nothing unreadable is saved")
        onNode(hasSetTextAction()).performTextReplacement("")
        onNodeWithText("Save").assertIsEnabled().performClick()
        waitStored("removed") { budget() == null }
    }

    @Test fun aGoalsAmountReadsThousands() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        show { GoalsScreen(vm, adding = true) {} }
        waitFor("New goal")
        type("Name", "Car")
        val error = "Write an amount above zero, such as 12.000"
        type("Amount", "")
        onNodeWithText("Save").assertIsNotEnabled()
        for (bad in listOf("0", "12,345", "123456789012345678")) {
            type("Amount", bad)
            waitForIdle()
            noError(error)
            onNodeWithText("Save").performClick()
            waitFor(error)
            onNodeWithText("Save").assertIsNotEnabled()
        }
        type("Amount", "-5")
        waitFor(error)
        assertEquals(emptyList(), runBlocking { ledger.dao.goals() }, "nothing unreadable is saved")
        type("Amount", "5.000")
        onNodeWithText("Save").assertIsEnabled().performClick()
        waitStored("5.000 €") { ledger.dao.goals().singleOrNull()?.amountCents == 500_000L }
    }

    @Test fun aTradesFeeReadsThousandsAndCentsAndBlankIsNone() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val broker = runBlocking { ledger.saveAccount(Account(name = "Broker", color = 0, initialCents = 10_000_00)) }
        val holding = runBlocking {
            ledger.dao.upsertHolding(Holding(accountId = broker, symbol = "VWCE.DE", name = "All-World", quantity = 10.0, investedCents = 1_000_00))
            ledger.dao.holdings().single().id
        }
        fun fees() = runBlocking { ledger.dao.allTxns().filter { it.kind == TxnKind.EXPENSE }.map { it.amountCents } }
        show { EditHoldingScreen(vm, holding) {} }

        for ((i, entry) in listOf("1.234,56" to 123_456L, "5.000" to 500_000L, "12,5" to 1_250L, "" to null).withIndex()) {
            val (typed, fee) = entry
            waitFor("Buy more")
            if (i == 0) png("holding-shares-label")
            onNodeWithText("Buy more").performClick()
            waitFor("Price per share")
            typeInDialog("Shares", "1")
            type("Price per share", "100")
            type("Fee", typed)
            val before = fees()
            onNode(hasClickAction() and hasText("Buy")).performClick()
            waitStored("bought") { ledger.dao.holdings().single().quantity == 10.0 + i + 1 }
            assertEquals(listOfNotNull(fee), fees() - before.toSet(), "the fee $typed")
        }

        onNodeWithText("Buy more").performClick()
        waitFor("Price per share")
        typeInDialog("Shares", "1")
        type("Price per share", "100")
        type("Fee", ",")
        waitForIdle()
        noError("An amount, or 0")
        for (bad in listOf("12,345", "123456789012345678")) {
            type("Fee", bad)
            onNode(hasClickAction() and hasText("Buy")).performClick()
            waitFor("An amount, or 0")
            onNode(hasClickAction() and hasText("Buy")).assertIsNotEnabled()
        }
        for (bad in listOf("abc", "-5")) {
            type("Fee", bad)
            waitFor("An amount, or 0")
            onNode(hasClickAction() and hasText("Buy")).assertIsNotEnabled()
        }
        assertEquals(10.0 + 4, runBlocking { ledger.dao.holdings().single().quantity }, "nothing bought with an unreadable fee")
    }

    @Test fun buyMoreShowsTheTotalBeforeItsBought() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val broker = runBlocking { ledger.saveAccount(Account(name = "Broker", color = 0, initialCents = 10_000_00)) }
        runBlocking { ledger.dao.upsertHolding(Holding(accountId = broker, symbol = "VWCE.DE", name = "All-World", quantity = 10.0, investedCents = 1_000_00)) }
        val holding = runBlocking { ledger.dao.holdings().single().id }
        fun ComposeUiTest.totals() = onAllNodes(hasText("Total ", substring = true) and hasAnyAncestor(isDialog()))
        fun line(shares: Double, cents: Long) = "${formatQuantity(shares)} shares · Total ${Money.format(cents)}"
        show { EditHoldingScreen(vm, holding) {} }
        waitFor("Buy more")
        onNodeWithText("Buy more").performClick()
        waitFor("Price per share")
        type("Price per share", "98,40")
        waitForIdle()
        totals().assertCountEquals(0)

        // The fee starts at 1 €.
        typeInDialog("Shares", "1")
        waitFor("1 share · Total ${Money.format(99_40)}")
        typeInDialog("Shares", "1,125")
        waitFor(line(1.125, 111_70))
        png("buy-total")
        // An English iPhone's number pad has only a dot: "1.125" is 1125 shares, as "1.200" is 1.200 €.
        typeInDialog("Shares", "1.125")
        waitFor(line(1125.0, 110_701_00))
        png("buy-total-dot")
        type("Fee", "abc")
        waitFor("An amount, or 0")
        totals().assertCountEquals(0)

        type("Fee", "1")
        typeInDialog("Shares", "1,125")
        waitFor(line(1.125, 111_70))
        onNode(hasClickAction() and hasText("Buy")).performClick()
        waitStored("bought") { ledger.dao.holdings().single().quantity == 11.125 }
        val cost = runBlocking { ledger.dao.holdings().single().investedCents } - 1_000_00
        val fee = runBlocking { ledger.dao.allTxns().single { it.kind == TxnKind.EXPENSE }.amountCents }
        assertEquals(111_70L, cost + fee, "the cash the buy took is the total it showed")
    }

    @Test fun aTradeWorthMoreThanTheLargestAmountIsRefused() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val broker = runBlocking { ledger.saveAccount(Account(name = "Broker", color = 0, initialCents = 10_000_00)) }
        runBlocking { ledger.dao.upsertHolding(Holding(accountId = broker, symbol = "VWCE.DE", name = "All-World", quantity = 10.0, investedCents = 1_000_00)) }
        val holding = runBlocking { ledger.dao.holdings().single().id }
        val over = "That's over ${Money.format(999_999_999_00, compact = true)}: check the shares and the"
        fun ComposeUiTest.confirm(name: String) = onNode(hasClickAction() and hasText(name) and hasAnyAncestor(isDialog()))
        show { EditHoldingScreen(vm, holding) {} }

        waitFor("Buy more")
        onNodeWithText("Buy more").performClick()
        waitFor("Price per share")
        type("Price per share", "1")
        typeInDialog("Shares", "100000000000000000")
        waitFor("$over price")
        onAllNodes(hasText("Total ", substring = true) and hasAnyAncestor(isDialog())).assertCountEquals(0)
        confirm("Buy").assertIsNotEnabled()
        png("buy-too-big")
        typeInDialog("Shares", "2")
        waitFor("2 shares · Total ${Money.format(3_00)}")
        noError("$over price")
        confirm("Buy").assertIsEnabled()
        onNodeWithText("Cancel").performClick()

        waitFor("Sell")
        onNodeWithText("Sell").performClick()
        waitFor("Price per share")
        typeInDialog("Shares", "10")
        type("Price per share", "100000000000000000")
        waitFor("$over price")
        onAllNodesWithText("you receive", substring = true).assertCountEquals(0)
        confirm("Sell").assertIsNotEnabled()
        png("sell-too-big")
        onNodeWithText("Cancel").performClick()

        // The holding's own numbers, corrected by hand.
        waitFor("Buy more")
        type("Shares", "100000000000000000")
        onNode(hasSetTextAction() and hasText("Average buy price", substring = true)).performTextReplacement("1")
        waitForIdle()
        onAllNodesWithText("Total paid", substring = true).assertCountEquals(0)
        onNodeWithText("Save").performClick()
        waitFor("$over average price")
        png("holding-too-big")
        assertEquals(10.0 to 1_000_00L, runBlocking { ledger.dao.holdings().single().let { it.quantity to it.investedCents } })
        assertEquals(emptyList(), runBlocking { ledger.dao.allTxns().filter { it.kind == TxnKind.EXPENSE } }, "no fee booked")
    }

    /** Buys that each fit can add up to more than the largest amount; the stored cost is kept, not refused. */
    @Test fun aHoldingThatCostMoreThanTheLargestAmountCanStillMove() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val broker = runBlocking { ledger.saveAccount(Account(name = "Broker", color = 0)) }
        runBlocking { ledger.dao.upsertHolding(Holding(accountId = broker, symbol = "VWCE.DE", name = "All-World", quantity = 20_000_000.0, investedCents = 2_000_000_000_00)) }
        val holding = runBlocking { ledger.dao.holdings().single().id }
        show { EditHoldingScreen(vm, holding) {} }
        waitFor("Total paid ${Money.format(2_000_000_000_00)}")
        onNodeWithText("Main").performClick()
        onNodeWithText("Save").performClick()
        waitStored("moved") { ledger.dao.holdings().single().accountId != broker }
        assertEquals(2_000_000_000_00L, runBlocking { ledger.dao.holdings().single().investedCents })
    }
}
