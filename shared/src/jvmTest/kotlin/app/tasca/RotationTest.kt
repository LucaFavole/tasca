package app.tasca

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotMutableState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewModelScope
import app.tasca.data.Account
import app.tasca.data.Budget
import app.tasca.data.CategoryKind
import app.tasca.data.Holding
import app.tasca.domain.Money
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.ShowAmounts
import app.tasca.ui.screens.AccountsScreen
import app.tasca.ui.screens.CategoriesScreen
import app.tasca.ui.screens.EditHoldingScreen
import app.tasca.ui.screens.EditRecurringScreen
import app.tasca.ui.screens.EditTxnScreen
import app.tasca.ui.screens.GoalsScreen
import app.tasca.ui.screens.PlanScreen
import app.tasca.ui.screens.SettingsScreen
import app.tasca.ui.screens.relativeDay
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
 * Rotating an Android phone, or Android closing the app in the background, builds the screen again from what it saved:
 * a dialog or sheet open on an account, a goal, a category, the currency, a budget or a trade is still open, and a
 * regular payment keeps its form, with what was typed and picked in it. Made-up data.
 */
@OptIn(ExperimentalTestApi::class)
class RotationTest {
    private val ledger = inMemoryLedger { _, _ -> error("offline") }.also { runBlocking { it.ensureSeeded() } }
    private val vm = AppViewModel(ledger, tempSettings())

    /** A view model made during a test, to be closed with the test's own. */
    private var fresh: AppViewModel? = null

    @AfterTest fun close() {
        vm.viewModelScope.cancel()
        fresh?.viewModelScope?.cancel()
        ledger.close()
    }

    /** Shows [content] on a phone that can be turned with [Phone.turn]. */
    private fun ComposeUiTest.phone(content: @Composable () -> Unit) = Phone(this).also { phone ->
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, 1f)) {
                TascaTheme(ThemeMode.LIGHT) { Surface { ShowAmounts { phone.Screen(content) } } }
            }
        }
    }

    /**
     * Turns like an Android phone: the screen is built again from what it saved, and the view model stays. It keeps only
     * what Android can keep in a Bundle, so a value it couldn't save fails here too. Compose's StateRestorationTester
     * isn't implemented on the desktop.
     */
    private class Phone(private val test: ComposeUiTest) {
        private var saved: Map<String, List<Any?>>? = null
        private var registry: SaveableStateRegistry? = null
        private var shown by mutableStateOf(true)

        // Taken away and put back in the same place, so what was saved comes back under the keys it was saved with.
        @Composable fun Screen(content: @Composable () -> Unit) {
            if (shown) {
                val current = remember { SaveableStateRegistry(saved) { bundled(it) }.also { registry = it } }
                CompositionLocalProvider(LocalSaveableStateRegistry provides current) { content() }
            }
        }

        /** [meanwhile] runs while the screen is away, as when Android closes the app in the background. */
        fun turn(meanwhile: () -> Unit = {}) {
            test.runOnIdle { saved = registry!!.performSave(); shown = false }
            test.waitForIdle()
            test.runOnIdle { meanwhile(); shown = true }
            test.waitForIdle()
        }

        private fun bundled(value: Any?): Boolean = when (value) {
            null -> true
            is SnapshotMutableState<*> -> bundled(value.value)
            is List<*> -> value.all(::bundled)
            // Compose's own keys, such as a list item's without a key of its own, are Parcelable on Android.
            else -> value is java.io.Serializable || value::class.qualifiedName.orEmpty().startsWith("androidx.compose.")
        }
    }

    private fun ComposeUiTest.type(label: String, text: String) = onNode(hasSetTextAction() and hasText(label)).performTextReplacement(text)

    private fun ComposeUiTest.field(text: String) = onNode(hasSetTextAction() and hasText(text))

    @Test fun anAccountBeingEditedKeepsItsDialogAndWhatWasTyped() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val phone = phone { AccountsScreen(vm, PaddingValues(), {}, {}, {}, {}) }
        waitFor("Main")
        onNode(hasClickAction() and hasText("Main")).performClick()
        waitFor("Current balance")
        type("Name", "Everyday")
        type("Current balance", "1.234,5")

        phone.turn()
        waitFor("Current balance")
        field("Everyday").assertExists()
        field("1.234,5").assertExists()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { runBlocking { ledger.dao.accounts().any { it.name == "Everyday" } } }
    }

    @Test fun anAccountBeingDeletedKeepsItsDialogAndChoice() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        runBlocking {
            ledger.saveAccount(Account(name = "Card", color = 0, initialCents = 5_000))
            ledger.saveAccount(Account(name = "Savings", color = 0))
        }
        val phone = phone { AccountsScreen(vm, PaddingValues(), {}, {}, {}, {}) }
        waitFor("Card")
        onNode(hasClickAction() and hasText("Card")).performClick()
        waitFor("Delete account")
        onNodeWithText("Delete account").performClick()
        waitFor("Delete Card?")
        val merge = "Move all its transactions to another account"
        onNode(isSelectable() and hasText(merge)).performClick()
        onNode(isSelectable() and hasText("Savings")).performClick()

        phone.turn()
        waitFor("Delete Card?")
        onNode(isSelectable() and hasText(merge)).assertIsSelected()
        onNode(isSelectable() and hasText("Savings")).assertIsSelected()
    }

    @Test fun aGoalBeingAddedKeepsItsSheetAndWhatWasTypedAndPicked() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val phone = phone { GoalsScreen(vm) {} }
        waitFor("Add a goal")
        onNodeWithText("Add a goal").performClick()
        waitFor("New goal")
        type("Name", "Wedding")
        type("Amount", "12000")
        val inAYear = today().yearMonth.plus(1, DateTimeUnit.YEAR)
        onNode(hasClickAction() and hasText("${inAYear.year}")).performClick()
        waitFor("${inAYear.year + 2}")
        onNodeWithText("${inAYear.year + 2}").performClick()
        waitFor("${inAYear.year + 2}")

        phone.turn()
        waitFor("New goal")
        field("Wedding").assertExists()
        field("12000").assertExists()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { runBlocking { ledger.dao.goals().isNotEmpty() } }
        val saved = runBlocking { ledger.dao.goals().single() }
        assertEquals(Triple("Wedding", 1_200_000L, inAYear.plus(2, DateTimeUnit.YEAR)), Triple(saved.name, saved.amountCents, saved.due))
    }

    @Test fun aCategoryBeingEditedKeepsItsDialogAndWhatWasTyped() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val first = runBlocking { ledger.dao.categories().first { it.kind == CategoryKind.EXPENSE } }
        val phone = phone { CategoriesScreen(vm) {} }
        waitFor(first.name)
        onNode(hasClickAction() and hasText(first.name)).performClick()
        waitFor("Edit category")
        type("Name", "Made-up")

        phone.turn()
        waitFor("Edit category")
        field("Made-up").assertExists()
    }

    @Test fun aNewIncomeCategoryKeepsItsDialogKindAndName() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val phone = phone { CategoriesScreen(vm) {} }
        waitFor("Income")
        onNodeWithText("Income").performClick()
        onNodeWithContentDescription("Add category").performClick()
        waitFor("New category")
        type("Name", "Made-up")

        phone.turn()
        waitFor("New category")
        field("Made-up").assertExists()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { runBlocking { ledger.dao.categories().any { it.name == "Made-up" } } }
        assertEquals(CategoryKind.INCOME, runBlocking { ledger.dao.categories().single { it.name == "Made-up" }.kind })
    }

    @Test fun theCurrencyBeingTypedKeepsItsDialog() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val phone = phone { SettingsScreen(vm, NoPlatform, {}, {}, {}, onPillars = {}) }
        val currency = hasText("Currency") and hasClickAction()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasScrollToNodeAction()).performScrollToNode(currency)
        onNode(currency).performClick()
        waitFor("Only changes how amounts are shown.")
        onNode(hasSetTextAction()).performTextReplacement("CHF")

        phone.turn()
        waitFor("Only changes how amounts are shown.")
        field("CHF").assertExists()
    }

    @Test fun aNewCategoryFromTheKeypadKeepsItsDialogAndName() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val phone = phone { EditTxnScreen(vm, NoPlatform, null) {} }
        waitFor("New transaction")
        onNode(hasClickAction() and hasText("New")).performScrollTo().performClick()
        waitFor("New category")
        type("Name", "Gym")

        phone.turn()
        waitFor("New category")
        field("Gym").assertExists()
    }

    @Test fun aBudgetBeingTypedKeepsItsDialog() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val category = runBlocking { ledger.dao.categories().first { it.kind == CategoryKind.EXPENSE } }
        runBlocking { ledger.dao.upsertBudget(Budget(category.id, 100_00)) }
        val phone = phone { PlanScreen(vm, {}, {}) }
        waitFor(category.name)
        onNode(hasClickAction() and hasText(category.name)).performClick()
        waitFor("Monthly budget · ${category.name}")
        type("Amount", "250")

        phone.turn()
        waitFor("Monthly budget · ${category.name}")
        field("250").assertExists()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { runBlocking { ledger.dao.budgets().single().monthlyCents == 250_00L } }
    }

    @Test fun aRegularPaymentBeingTypedKeepsWhatWasTypedAndPicked() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val phone = phone { EditRecurringScreen(vm, null) {} }
        waitFor("New regular payment")
        type("Name", "Gym")
        listOf("4", "5").forEach { onNode(hasClickAction() and hasText(it)).performClick() }
        onNode(isSelectable() and hasText("Weekly")).performScrollTo().performClick()
        onNode(hasSetTextAction() and hasText("1")).performTextReplacement("2")
        onNode(hasClickAction() and hasText("On a date…")).performScrollTo().performClick()
        onNodeWithText("OK").performClick()
        val ends = relativeDay(today().plus(1, DateTimeUnit.YEAR))
        waitFor(ends)

        phone.turn()
        waitFor("New regular payment")
        field("Gym").assertExists()
        waitFor(Money.format(45_00))
        onNode(isSelectable() and hasText("Weekly")).assertIsSelected()
        field("2").assertExists()
        onNodeWithText(ends).assertExists()
    }

    @Test fun aSaleBeingTypedComesBackOnceItsHoldingHasLoaded() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val broker = runBlocking { ledger.saveAccount(Account(name = "Broker", color = 0, initialCents = 10_000_00)) }
        val holding = runBlocking {
            ledger.dao.upsertHolding(Holding(accountId = broker, symbol = "VWCE.DE", name = "All-World", quantity = 10.0, investedCents = 1_000_00))
            ledger.dao.holdings().single().id
        }
        var model by mutableStateOf(vm)
        val phone = phone { EditHoldingScreen(model, holding) {} }
        waitFor("Sell")
        onNode(hasClickAction() and hasText("Sell")).performClick()
        waitFor("Tax on gain %")
        onNode(hasSetTextAction() and hasText("Shares") and hasAnyAncestor(isDialog())).performTextReplacement("3")

        // Android closed the app in the background: a new view model, whose holdings load again.
        phone.turn { model = AppViewModel(ledger, tempSettings()).also { fresh = it } }
        waitFor("Tax on gain %")
        onNode(hasSetTextAction() and hasText("3") and hasAnyAncestor(isDialog())).assertExists()
    }
}
