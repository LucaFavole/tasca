package app.tasca

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewModelScope
import app.tasca.data.Account
import app.tasca.data.Budget
import app.tasca.data.CategoryKind
import app.tasca.data.Holding
import app.tasca.data.TxnKind
import app.tasca.ui.AppViewModel
import app.tasca.ui.ShowAmounts
import app.tasca.ui.screens.AccountsScreen
import app.tasca.ui.screens.EditHoldingScreen
import app.tasca.ui.screens.GoalsScreen
import app.tasca.ui.screens.PlanScreen
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The fields where an amount is typed by hand read it as the keypad and the pillars' settings do: "5.000" is
 * 5.000 €, not 5 €, "1.234,56" and "12,5" keep their cents, and what doesn't read as an amount says so and can't be
 * saved. Amounts are made up.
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

    private fun ComposeUiTest.waitStored(what: String, check: suspend () -> Boolean) =
        waitUntil(conditionDescription = what, timeoutMillis = 5_000) { runBlocking { check() } }

    private fun account(name: String): Account? = runBlocking { ledger.dao.accounts().firstOrNull { it.name == name } }

    @Test fun anAccountsBalanceReadsThousandsCentsAndBelowZero() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        show { AccountsScreen(vm, PaddingValues(), {}, {}, {}, {}) }
        waitFor("Account")
        onNode(hasClickAction() and hasText("Account")).performClick()
        waitFor("New account")
        type("Name", "Card")
        type("Starting balance", "5.000")
        onNodeWithText("Save").performClick()
        waitStored("5.000 €") { account("Card")?.initialCents == 500_000L }

        for ((typed, cents) in listOf("-1.234,56" to -123_456L, "12,5" to 1_250L, "1000" to 100_000L, "0" to 0L)) {
            waitFor("Card")
            onNode(hasClickAction() and hasText("Card")).performClick()
            waitFor("Current balance")
            type("Current balance", typed)
            onNodeWithText("Save").performClick()
            waitStored(typed) { account("Card")?.initialCents == cents }
        }

        onNode(hasClickAction() and hasText("Card")).performClick()
        waitFor("Current balance")
        type("Current balance", "123456789012345678")
        waitFor("Write an amount, such as 1.234,56 or -50")
        onNodeWithText("Save").assertIsNotEnabled()
        type("Current balance", "abc")
        onNodeWithText("Save").assertIsNotEnabled()
        type("Current balance", "")
        onNodeWithText("Save").assertIsEnabled().performClick()
        waitForIdle()
        assertEquals(0L, account("Card")?.initialCents, "left empty, the balance stays as it was")
    }

    @Test fun aBudgetReadsThousandsAndSavedEmptyGoes() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val category = runBlocking { ledger.dao.categories().first { it.kind == CategoryKind.EXPENSE } }
        runBlocking { ledger.dao.upsertBudget(Budget(category.id, 100_00)) }
        fun budget() = runBlocking { ledger.dao.budgets().firstOrNull { it.categoryId == category.id }?.monthlyCents }
        show { PlanScreen(vm, {}, {}) }

        for ((typed, cents) in listOf("1.200" to 120_000L, "1.234,56" to 123_456L, "12,5" to 1_250L, "1000" to 100_000L)) {
            waitFor(category.name)
            onNode(hasClickAction() and hasText(category.name)).performClick()
            waitFor("Monthly budget · ${category.name}")
            onNode(hasSetTextAction()).performTextReplacement(typed)
            onNodeWithText("Save").performClick()
            waitStored(typed) { budget() == cents }
        }

        onNode(hasClickAction() and hasText(category.name)).performClick()
        waitFor("Monthly budget · ${category.name}")
        for (bad in listOf("0", "-50", "123456789012345678")) {
            onNode(hasSetTextAction()).performTextReplacement(bad)
            waitFor("Write an amount above zero, such as 1.200")
            onNodeWithText("Save").assertIsNotEnabled()
        }
        onNode(hasSetTextAction()).performTextReplacement("")
        onNodeWithText("Save").assertIsEnabled().performClick()
        waitStored("removed") { budget() == null }
    }

    @Test fun aGoalsAmountReadsThousands() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        show { GoalsScreen(vm, adding = true) {} }
        waitFor("New goal")
        type("Name", "Car")
        for (bad in listOf("0", "-5", "123456789012345678")) {
            type("Amount", bad)
            waitFor("Write an amount above zero, such as 12.000")
            onNodeWithText("Save").assertIsNotEnabled()
        }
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
            onNodeWithText("Buy more").performClick()
            waitFor("Price per share")
            type("Shares", "1")
            type("Price per share", "100")
            type("Fee", typed)
            val before = fees()
            onNode(hasClickAction() and hasText("Buy")).performClick()
            waitStored("bought") { ledger.dao.holdings().single().quantity == 10.0 + i + 1 }
            assertEquals(listOfNotNull(fee), fees() - before.toSet(), "the fee $typed")
        }

        onNodeWithText("Buy more").performClick()
        waitFor("Price per share")
        for (bad in listOf("abc", "-5", "123456789012345678")) {
            type("Fee", bad)
            waitFor("An amount, or 0")
            onNode(hasClickAction() and hasText("Buy")).assertIsNotEnabled()
        }
    }
}
