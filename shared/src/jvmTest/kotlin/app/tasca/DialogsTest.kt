package app.tasca

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewModelScope
import app.tasca.data.Account
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import app.tasca.data.Holding
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.ShowAmounts
import app.tasca.ui.screens.AccountsScreen
import app.tasca.ui.screens.CategoriesScreen
import app.tasca.ui.screens.EditHoldingScreen
import app.tasca.ui.screens.EditTxnScreen
import app.tasca.ui.screens.SettingsScreen
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Dialogs that say why they can't do something, instead of closing on it or offering a button that does nothing, and
 * that scroll to everything they hold at the largest text. Made-up data.
 */
@OptIn(ExperimentalTestApi::class)
class DialogsTest {
    private val ledger = inMemoryLedger { _, _ -> error("offline") }.also { runBlocking { it.ensureSeeded() } }
    private val vm = AppViewModel(ledger, tempSettings())

    @AfterTest fun close() {
        vm.viewModelScope.cancel()
        ledger.close()
    }

    private fun ComposeUiTest.show(fontScale: Float = 1f, content: @Composable () -> Unit) = setContent {
        CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, fontScale)) {
            TascaTheme(ThemeMode.LIGHT) { Surface { ShowAmounts { content() } } }
        }
    }

    /** A chip in a dialog, not the tile or row of the same name behind it. */
    private fun chip(name: String) = hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)

    private fun expense(): Long = runBlocking { ledger.dao.categories().first { it.kind == CategoryKind.EXPENSE }.id }

    /** One transaction in [categoryId], of [kind]. */
    private fun record(categoryId: Long, kind: TxnKind = TxnKind.EXPENSE) = runBlocking {
        ledger.dao.upsertTxn(Txn(kind = kind, amountCents = 1_250, date = today(), accountId = ledger.dao.accounts().first().id, categoryId = categoryId))
    }

    /** Opens [name]'s Edit category dialog and from there its Delete dialog. */
    private fun ComposeUiTest.deleteCategory(name: String) {
        waitFor(name)
        onNode(hasClickAction() and hasText(name)).performClick()
        waitFor("Edit category")
        // At the largest text the dialog scrolls to it, below the colours and icons.
        onNodeWithText("Delete category").performScrollTo().performClick()
        waitFor("Delete $name?")
    }

    @Test fun aTakenCategoryNameIsSaidAndTheDialogStaysOpen() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val (first, second) = runBlocking { ledger.dao.categories().filter { it.kind == CategoryKind.EXPENSE }.take(2) }
        show { CategoriesScreen(vm) {} }
        waitFor(first.name)
        onNode(hasClickAction() and hasText(first.name)).performClick()
        waitFor("Edit category")
        val name = hasSetTextAction() and hasText("Name")
        onNode(name).performTextReplacement(" ${second.name.uppercase()} ")
        waitFor("A category called ${second.name.uppercase()} already exists")
        onNodeWithText("Save").assertIsNotEnabled()

        onNode(name).performTextReplacement("Made-up")
        onNodeWithText("Save").assertIsEnabled().performClick()
        waitUntil(timeoutMillis = 5_000) { runBlocking { ledger.dao.categories().any { it.id == first.id && it.name == "Made-up" } } }
    }

    @Test fun deletingTheOnlyCategoryOfItsKindSaysWhyItCant() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val income = runBlocking { ledger.dao.categories().filter { it.kind == CategoryKind.INCOME } }
        runBlocking { income.drop(1).forEach { ledger.deleteCategory(it.id, null) } }
        val last = income.first()
        record(last.id, TxnKind.INCOME)
        show { CategoriesScreen(vm) {} }
        waitFor("Income")
        onNodeWithText("Income").performClick()
        deleteCategory(last.name)
        waitFor("Add another category first: its transaction needs one to move to.")
        onNodeWithText("Delete").assertIsNotEnabled()
    }

    @Test fun aCategoryWithOneTransactionSaysSoInTheSingular() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val doomed = expense()
        record(doomed)
        show { CategoriesScreen(vm) {} }
        deleteCategory(runBlocking { ledger.dao.categories().first { it.id == doomed }.name })
        waitFor("1 transaction uses it. Move it to:")
    }

    @Test fun atTheLargestTextTheDeleteDialogScrollsToEveryCategory() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        runBlocking { (1..30).forEach { ledger.dao.upsertCategory(Defaults.category("Made-up %02d".format(it), CategoryKind.EXPENSE, 100 + it)) } }
        val doomed = expense()
        record(doomed)
        val lastOther = runBlocking { ledger.dao.categories().last { it.kind == CategoryKind.EXPENSE && it.id != doomed }.name }
        show(fontScale = 2f) { CategoriesScreen(vm) {} }
        deleteCategory(runBlocking { ledger.dao.categories().first { it.id == doomed }.name })
        onNode(chip(lastOther)).performScrollTo().assertIsDisplayed().performClick()
        onNodeWithText("Delete").assertIsEnabled()
        png("delete-category-largest-text")
    }

    @Test fun atTheLargestTextDefaultAccountsScrollsToEveryAccount() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val last = runBlocking { (1..25).map { ledger.saveAccount(Account(name = "Account %02d".format(it), color = 0)) }.last() }
        show(fontScale = 2f) { SettingsScreen(vm, NoPlatform, {}, {}, {}, onPillars = {}) }
        val expenses = hasText("Expenses") and hasClickAction()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasScrollToNodeAction()).performScrollToNode(expenses)
        onNode(expenses).performClick()
        waitFor("New expenses go to")
        onNodeWithText("Account 25").performScrollTo().assertIsDisplayed().performClick()
        waitUntil(timeoutMillis = 5_000) { vm.defaultAccount(TxnKind.EXPENSE) == last }
    }

    @Test fun theOnlyAccountHoldingInvestmentsSaysWhyItCantBeDeleted() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val alone = inMemoryLedger { _, _ -> error("offline") }
        val broker = runBlocking {
            alone.saveAccount(Account(name = "Broker", color = 0)).also {
                alone.dao.upsertHolding(Holding(accountId = it, symbol = "WORLD.MI", name = "World ETF", quantity = 10.0, investedCents = 100_000))
            }
        }
        val vm = AppViewModel(alone, tempSettings())
        try {
            show { AccountsScreen(vm, PaddingValues(), {}, {}, {}, {}) }
            waitFor("Broker")
            onNode(hasClickAction() and hasText("Broker")).performClick()
            waitFor("Delete account")
            onNodeWithText("Delete account").performClick()
            waitFor("It holds investments, and there's no other account to move them to. Add an account first, or delete its investments.")
            png("close-account-investments-only")
            onAllNodesWithText("Delete").assertCountEquals(0)
            onAllNodesWithText("Cancel").assertCountEquals(0)
            onNodeWithText("OK").performClick()
            waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Delete Broker?").fetchSemanticsNodes().isEmpty() }
            assertFalse(runBlocking { alone.dao.accounts().single { it.id == broker }.deleted }, "the account is still there")
        } finally {
            vm.viewModelScope.cancel()
            alone.close()
        }
    }

    @Test fun aNewCategoryFromTheKeypadRefusesATakenName() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val taken = runBlocking { ledger.dao.categories().first { it.kind == CategoryKind.EXPENSE }.name }
        show { EditTxnScreen(vm, NoPlatform, null) {} }
        waitFor("New transaction")
        onNode(hasClickAction() and hasText("New")).performScrollTo().performClick()
        waitFor("New category")
        onNode(hasSetTextAction() and hasText("Name")).performTextInput(" ${taken.lowercase()}")
        waitFor("A category called ${taken.lowercase()} already exists")
        onNodeWithText("Create").assertIsNotEnabled()
        onNode(hasSetTextAction() and hasText("Name")).performTextReplacement("Made-up")
        onNodeWithText("Create").assertIsEnabled()
    }

    @Test fun atTheLargestTextASaleScrollsToWhyItWasRefused() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val broker = runBlocking { ledger.saveAccount(Account(name = "Broker", color = 0, initialCents = 10_000_00)) }
        val holding = runBlocking {
            ledger.dao.upsertHolding(Holding(accountId = broker, symbol = "VWCE.DE", name = "All-World", quantity = 10.0, investedCents = 1_000_00))
            ledger.dao.holdings().single().id
        }
        show(fontScale = 2f) { EditHoldingScreen(vm, holding) {} }
        waitFor("Sell")
        onNode(hasClickAction() and hasText("Sell")).performScrollTo().performClick()
        waitFor("Tax on gain %")
        fun field(label: String) = onNode(hasSetTextAction() and hasText(label) and hasAnyAncestor(isDialog())).getUnclippedBoundsInRoot()
        assertTrue(field("Tax on gain %").top >= field("Fee").bottom, "the tax rate goes under the fee, with the room for its label")
        onNode(hasClickAction() and hasText("Sell") and hasAnyAncestor(isDialog())).performClick()
        onNodeWithText("Enter the shares").performScrollTo().assertIsDisplayed()
        png("sell-largest-text")
    }

    @Test fun aBalanceLeftAsItIsCorrectsNothingWhenAPaymentIsRecordedMeanwhile() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val main = runBlocking { ledger.dao.accounts().first() }
        fun stored() = runBlocking { ledger.dao.accounts().first { it.id == main.id } }
        show { AccountsScreen(vm, PaddingValues(), {}, {}, {}, {}) }
        waitFor(main.name)
        onNode(hasClickAction() and hasText(main.name)).performClick()
        waitFor("Current balance")
        val before = vm.balances.value.first { it.id == main.id }.balanceCents
        // As a regular payment recorded when the app comes back, with the dialog still open.
        record(expense())
        waitUntil(timeoutMillis = 5_000) { vm.balances.value.first { it.id == main.id }.balanceCents == before - 1_250 }
        onNode(hasSetTextAction() and hasText("Name")).performTextReplacement("Everyday")
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { stored().name == "Everyday" }
        assertEquals(main.initialCents, stored().initialCents, "the payment still counts")
    }
}
