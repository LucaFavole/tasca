package app.tasca

import app.tasca.ui.BreakdownChart
import android.Manifest
import android.app.Application
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.assertIsDisplayed
import app.tasca.data.NetWorth
import app.tasca.data.NetWorthPoint
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import androidx.compose.ui.test.hasContentDescription
import app.tasca.data.CategoryKind
import app.tasca.ui.Settings
import app.tasca.ui.VoiceFailure
import app.tasca.ui.get
import kotlinx.datetime.yearMonth
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.tasca.data.Account
import app.tasca.data.Fund
import app.tasca.data.FundProfile
import app.tasca.data.Holding
import app.tasca.data.Ledger
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.data.TypedDetails
import app.tasca.data.get
import app.tasca.domain.AssetClass
import app.tasca.domain.Money
import app.tasca.domain.Period
import app.tasca.domain.PeriodKind
import app.tasca.domain.Sector
import app.tasca.domain.today
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

// The ledger and the settings are one per process, so each class runs in its own JVM (forkEvery = 1) with fresh data.
// The waits are long because the first screen of a cold Robolectric JVM can take over 10 s on a busy machine.

/** The tabs and Settings show, every tab reaches Settings, Home reaches Plan, and the reminder asks for notifications once at launch. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class TabsAndSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun tabsSettingsAndTheLaunchPrompt() {
        compose.onNodeWithText("Accounts").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Main"), 30_000)
        for (next in listOf("Stats", "Investments", "Home")) {
            compose.onNodeWithContentDescription("Settings").performClick()
            compose.onNodeWithText("Export to Excel").assertExists()
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNodeWithText(next).performClick()
        }
        compose.onNodeWithContentDescription("Plan").performClick()
        compose.onNodeWithText("Regular payments").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Daily reminder"))
        compose.onNodeWithText("Daily reminder").assertExists()
        // The list is lazy, and scrolling down to the reminder can leave the Excel rows uncomposed above it.
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Import from Excel"))
        compose.onNodeWithText("Import from Excel").assertExists()
        compose.onNodeWithText("Export to Excel").assertExists()
        val asked = shadowOf(compose.activity).lastRequestedPermission?.requestedPermissions?.toList()
        assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), asked)
    }
}

/** The keypad's draft survives the activity being recreated, as on rotation, and saving lands on Home. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class KeypadDraftTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun keypadKeepsItsDraftAcrossRecreationAndSaves() {
        compose.onNodeWithContentDescription("Add transaction").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Caffè"), 30_000)
        compose.onNodeWithText("New transaction").assertExists()
        compose.onNodeWithText("1").performClick()
        compose.onNodeWithText("2").performClick()
        compose.onNodeWithText(Money.format(1200)).assertExists()

        compose.activityRule.scenario.recreate()
        compose.waitUntilAtLeastOneExists(hasText("Caffè"), 30_000)
        compose.onNodeWithText("New transaction").assertExists()
        compose.onNodeWithText(Money.format(1200)).assertExists()

        compose.onNodeWithText("Caffè").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.waitUntilDoesNotExist(hasText("New transaction"), 30_000)
        compose.waitUntilAtLeastOneExists(hasText("Caffè"), 30_000)
    }
}

/** A widget's + button, or the reminder's "Add expense" action, opens the keypad, also on a cold start. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class QuickAddLinkTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun keypadLinkOpensTheKeypad() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        ActivityScenario.launch<MainActivity>(shadowOf(QuickAdd.KEYPAD.pending(app)).savedIntent).use {
            compose.waitUntilAtLeastOneExists(hasText("New transaction"), 30_000)
        }
    }
}

/** A row of the recent activity widget opens its transaction, also on a cold start. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class RecentTxnLinkTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun recentRowOpensItsTransaction() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val id = runBlocking {
            val ledger = Ledger.get(app)
            ledger.ensureSeeded()
            val main = ledger.dao.accounts().single().id
            val coffee = ledger.dao.categories().first { it.name == "Caffè" }.id
            ledger.dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = 1_234, date = today(), accountId = main, categoryId = coffee))
        }
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_TXN, id)).use {
            compose.waitUntilAtLeastOneExists(hasText("Edit transaction"), 30_000)
            compose.onNodeWithText(Money.format(1_234)).assertExists()
        }
    }
}

/** On Home, swiping a transaction left deletes it, with Undo in the snackbar. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class HomeSwipeTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun swipeLeftDeletesWithUndo() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        runBlocking {
            val ledger = Ledger.get(app)
            ledger.ensureSeeded()
            val main = ledger.dao.accounts().single().id
            val coffee = ledger.dao.categories().first { it.name == "Caffè" }.id
            ledger.dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = 850, date = today(), accountId = main, categoryId = coffee, note = "Pizza"))
        }
        val month = Period.of(PeriodKind.MONTH)
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitUntilAtLeastOneExists(hasText(month.label()), 30_000)
            compose.onNodeWithContentDescription("Transactions").performClick()
            compose.waitUntilAtLeastOneExists(hasText("Pizza", substring = true), 30_000)

            compose.onNodeWithText("Pizza", substring = true).performTouchInput { swipeLeft() }
            compose.waitUntilAtLeastOneExists(hasText("Undo"), 30_000)
            compose.waitUntilDoesNotExist(hasText("Pizza", substring = true), 30_000)
            compose.onNodeWithText("Undo").performClick()
            compose.waitUntilAtLeastOneExists(hasText("Pizza", substring = true), 30_000)
        }
    }
}

/** Back on Home closes the search, then undoes the narrowest filter, and only then leaves the app. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class HomeBackTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test fun backStepsOutOfSearchAndFiltersBeforeLeaving() {
        compose.waitUntilAtLeastOneExists(hasText("Expenses"), 30_000)
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNodeWithText("Search notes, categories, accounts").assertExists()
        back()
        compose.onNodeWithText("Search notes, categories, accounts").assertDoesNotExist()
        compose.onNodeWithContentDescription("Transactions").assertIsSelected()

        compose.onNodeWithText("Income").performClick()
        compose.onNodeWithText("Income").assertIsSelected()
        back()
        compose.onNodeWithText("Income").assertIsNotSelected()
        compose.onNodeWithContentDescription("Transactions").assertIsSelected()
        back()
        compose.onNodeWithContentDescription("Categories").assertIsSelected()
        assertFalse(compose.activity.isFinishing)
        back()
        assertTrue("with nothing narrowed, Back leaves", compose.activity.isFinishing)
    }
}

/** An account deleted while in debt stays listed under Accounts until its balance is paid from another account. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class SettleDeletedAccountTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun aDebtLeftByADeletedAccountIsPaidFromMain() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        runBlocking {
            val ledger = Ledger.get(app)
            ledger.ensureSeeded()
            val trip = ledger.saveAccount(Account(name = "Viaggio", color = 0))
            val travel = ledger.dao.categories().first { it.name == "Viaggi" }.id
            ledger.dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = 45_000, date = today(), accountId = trip, categoryId = travel))
            ledger.deleteAccount(trip)
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitUntilAtLeastOneExists(hasText("Accounts"), 30_000)
            compose.onNodeWithText("Accounts").performClick()
            compose.waitUntilAtLeastOneExists(hasText("Deleted, still counted in the Total"), 30_000)
            compose.onNodeWithText("Viaggio").performClick()
            compose.onNodeWithText("Pay it from another account").assertIsSelected()
            compose.onNodeWithText("Main goes down by ${Money.format(45_000)}. The Total doesn't change.").assertExists()
            compose.onNodeWithText("Settle").performClick()
            compose.waitUntilDoesNotExist(hasText("Viaggio"), 30_000)
            compose.onNodeWithText("Deleted, still counted in the Total").assertDoesNotExist()
            compose.onAllNodesWithText(Money.format(-45_000)).assertCountEquals(2)
        }
    }
}

/** New entries start on Main, income on Risparmi, until an account is picked by hand; Settings changes the defaults. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class DefaultAccountTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun ComposeTestRule.openKeypad() {
        onNodeWithContentDescription("Add transaction").performClick()
        waitUntilAtLeastOneExists(hasText("New transaction"), 30_000)
        waitUntilAtLeastOneExists(hasText("Risparmi"), 30_000)
    }

    @Test fun newEntriesStartOnTheDefaultAccountOfTheirKind() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        runBlocking {
            val ledger = Ledger.get(app)
            ledger.ensureSeeded()
            ledger.saveAccount(Account(name = "Carta", color = 0))
            ledger.saveAccount(Account(name = "Risparmi", color = 0))
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.openKeypad()
            compose.onNodeWithText("Main").assertIsSelected()
            compose.onNodeWithText("Income").performClick()
            compose.onNodeWithText("Risparmi").assertIsSelected()
            compose.onNodeWithText("Expense").performClick()
            compose.onNodeWithText("Main").assertIsSelected()
            compose.onNodeWithText("Carta").performClick()
            compose.onNodeWithText("Income").performClick()
            compose.onNodeWithText("Carta").assertIsSelected()

            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithContentDescription("Settings").performClick()
            compose.onNodeWithText("Default accounts").assertExists()
            compose.onNodeWithText("Risparmi").assertExists()
            compose.onNodeWithText("Expenses").performClick()
            compose.onNodeWithText("New expenses go to").assertExists()
            compose.onNodeWithText("Carta").performClick()
            compose.onNodeWithText("Carta").assertExists()
            compose.onNodeWithText("Main").assertDoesNotExist()

            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.openKeypad()
            compose.onNodeWithText("Carta").assertIsSelected()
        }
    }
}

/** Made-up holdings in Main: a stock ETF with Yahoo's TER, and a bond ETF without one. */
private fun seedInvestments(app: Application) = runBlocking {
    val ledger = Ledger.get(app)
    ledger.ensureSeeded()
    val main = ledger.dao.accounts().single().id
    ledger.dao.upsertHolding(Holding(1, main, "TASCA-WORLD.TEST", "World ETF", 10.0, 600_000))
    ledger.dao.upsertHolding(Holding(2, main, "TASCA-BOND.TEST", "Bond ETF", 5.0, 400_000))
    val now = System.currentTimeMillis()
    ledger.dao.upsertFund(Fund(
        "TASCA-WORLD.TEST",
        FundProfile(type = "ETF", assets = mapOf(AssetClass.STOCKS to 1.0), sectors = mapOf(Sector.TECHNOLOGY to 1.0), yahooTerPct = 0.2, fetchedAt = now),
    ))
    ledger.dao.upsertFund(Fund("TASCA-BOND.TEST", FundProfile(type = "ETF", assets = mapOf(AssetClass.BONDS to 1.0), fetchedAt = now)))
}

@OptIn(ExperimentalTestApi::class)
private fun ComposeTestRule.openInvestments() {
    waitUntilAtLeastOneExists(hasText("Investments"), 30_000)
    onNodeWithText("Investments").performClick()
    waitUntilAtLeastOneExists(hasText("Breakdown"), 30_000)
}

/** Investments switches to Breakdown, the dashboard, whose Needs attention rows open the holding. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class InvestmentBreakdownTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun breakdownShowsTheDashboardAndOpensAFundMissingItsTer() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        seedInvestments(app)
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.openInvestments()
            compose.onNodeWithText("Holdings").assertIsSelected()
            compose.waitUntilAtLeastOneExists(hasText("World ETF"), 30_000)

            compose.onNodeWithText("Breakdown").performClick()
            compose.onNodeWithText("Breakdown").assertIsSelected()
            compose.waitUntilAtLeastOneExists(hasText("Needs attention"), 30_000)
            compose.onNodeWithText("Add the ISIN of:").assertExists()

            // Scrolled just into view, the last row sits under the snackbar saying Yahoo can't be reached, so its click is invoked.
            compose.onNodeWithText("Bond ETF").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntilAtLeastOneExists(hasText("Fund details"), 30_000)
        }
    }
}

/** Accounts shows each account's cash beside what its investments are worth, under the two together. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class AccountsCashAndInvestmentsTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun accountsSplitsCashFromInvestmentsAndOpensTheInvestmentsTab() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        seedInvestments(app)
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitUntilAtLeastOneExists(hasText("Accounts"), 30_000)
            compose.onNodeWithText("Accounts").performClick()
            compose.waitUntilAtLeastOneExists(hasText("Net worth"), 30_000)
            // No price is fetched in a test, so the 10,000.00 paid is also what the holdings are worth.
            for (figure in listOf("Investments ", "Cash ")) {
                val text = compose.onNodeWithText(figure, substring = true).fetchSemanticsNode().config[SemanticsProperties.Text].single().text
                assertEquals("1000000", text.filter { it.isDigit() })
            }

            compose.onNodeWithText("Investments ", substring = true).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Value now"), 30_000)
            compose.onNodeWithText("World ETF").assertExists()
        }
    }
}

/** Tapping a breakdown widget opens Investments on Breakdown, also on a cold start. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class BreakdownWidgetLinkTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun widgetOpensInvestmentsOnBreakdownWithItsDonutLarge() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        seedInvestments(app)
        ActivityScenario.launch<MainActivity>(shadowOf(BreakdownWidget.opening(app, BreakdownChart.SECTORS)).savedIntent).use {
            compose.waitUntilAtLeastOneExists(hasText("Needs attention"), 30_000)
            compose.onNodeWithText("Breakdown").assertIsSelected()
            compose.waitUntil(30_000) { compose.onAllNodesWithText("Sectors").fetchSemanticsNodes().size == 2 }
        }
    }
}

/** Tapping the net worth widget opens Stats on its Net worth page, also on a cold start. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class NetWorthWidgetLinkTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun widgetOpensStatsOnTheNetWorthPage() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        runBlocking {
            val ledger = Ledger.get(app)
            ledger.ensureSeeded()
            val today = today()
            ledger.dao.insertPoints((0 until 30).map { NetWorthPoint(today.minus(29 - it, DateTimeUnit.DAY), NetWorth(100_000L + it * 1_000, 0, 0)) })
        }
        ActivityScenario.launch<MainActivity>(shadowOf(NetWorthWidget.opening(app)).savedIntent).use {
            compose.waitUntilAtLeastOneExists(hasText("Gain or loss") and isSelectable(), 30_000)
            compose.onNodeWithText("Stats").assertIsSelected()
            compose.onNode(hasText("Net worth") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).assertIsSelected()
            compose.onNodeWithText("This month").assertDoesNotExist()
            compose.onNode(hasText("10Y") and isSelectable()).assertIsDisplayed()
            compose.onNode(hasText("Gain or loss") and isSelectable()).assertIsDisplayed()
        }
    }
}

/**
 * With the investment breakdown off in the code, a widget's link only opens the app, and Stats, Investments and a
 * holding show none of it.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class InvestmentBreakdownOffTest {
    @get:Rule val compose = createEmptyComposeRule()

    @After fun turnBackOn() {
        Features.investmentBreakdown = true
    }

    @Test fun offTheWidgetLinkOpensHomeAndNoScreenShowsTheBreakdown() {
        Features.investmentBreakdown = false
        val app = ApplicationProvider.getApplicationContext<Application>()
        seedInvestments(app)
        ActivityScenario.launch<MainActivity>(shadowOf(BreakdownWidget.opening(app, BreakdownChart.SECTORS)).savedIntent).use {
            compose.waitUntilAtLeastOneExists(hasText("Expenses"), 30_000)
            compose.onNodeWithText("Home").assertIsSelected()

            compose.onNodeWithText("Stats").performClick()
            compose.waitUntilAtLeastOneExists(hasText("3M"), 30_000)
            compose.onNodeWithContentDescription("Settings").assertExists()

            compose.onNodeWithText("Investments").performClick()
            compose.waitUntilAtLeastOneExists(hasText("Bond ETF"), 30_000)
            compose.onNodeWithText("Holdings").assertDoesNotExist()
            compose.onNodeWithText("Breakdown").assertDoesNotExist()

            compose.onNodeWithText("Bond ETF").performClick()
            compose.waitUntilAtLeastOneExists(hasText("Buy more"), 30_000)
            compose.onNodeWithText("Fund details").assertDoesNotExist()
        }
    }
}

/** The holding's Save also stores the ISIN and TER typed for its fund, keeping the fetched data. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class FundDetailsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun type(label: String, text: String) =
        compose.onNode(hasText(label) and hasSetTextAction()).performScrollTo().performTextInput(text)

    @Test fun saveStoresTheTypedIsinAndTer() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        seedInvestments(app)
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.openInvestments()
            compose.waitUntilAtLeastOneExists(hasText("Bond ETF"), 30_000)
            compose.onNodeWithText("Bond ETF").performClick()
            compose.waitUntilAtLeastOneExists(hasText("Fund details"), 30_000)

            type("ISIN", "IE00BK5BQT80")
            type("TER", "0,1")
            // The snackbar saying Yahoo can't be reached may cover the button, so its click is invoked rather than tapped.
            compose.onNodeWithText("Save").performSemanticsAction(SemanticsActions.OnClick)
            val fund = { runBlocking { Ledger.get(app).dao.fund("TASCA-BOND.TEST") }!! }
            compose.waitUntil(timeoutMillis = 30_000) { fund().typed.isin != null }
            val saved = fund()
            assertEquals(TypedDetails(0.1, "IE00BK5BQT80"), saved.typed)
            assertEquals(mapOf(AssetClass.BONDS to 1.0), saved.yahoo.assets)
        }
    }
}

/** What was typed on a holding's edit screen survives the activity being recreated, as on rotation, and Save stores it. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class EditHoldingRecreateTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun field(label: String) = compose.onNode(hasText(label) and hasSetTextAction())

    @Test fun typedFieldsSurviveRecreation() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        seedInvestments(app)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.openInvestments()
            compose.waitUntilAtLeastOneExists(hasText("Bond ETF"), 30_000)
            compose.onNodeWithText("Bond ETF").performClick()
            compose.waitUntilAtLeastOneExists(hasText("Fund details"), 30_000)
            compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("6")
            field("ISIN").performScrollTo().performTextInput("IE00BK5BQT80")
            field("TER").performScrollTo().performTextInput("0,1")

            scenario.recreate()
            compose.waitUntilAtLeastOneExists(hasText("Fund details"), 30_000)
            compose.onAllNodes(hasSetTextAction())[0].assertTextContains("6")
            // 5 shares for 4.000 €: the price left alone follows the shares.
            field("666,67").assertExists()
            field("ISIN").assertTextContains("IE00BK5BQT80")
            field("TER").assertTextContains("0,1")

            // The snackbar saying Yahoo can't be reached may cover the button, so its click is invoked rather than tapped.
            compose.onNodeWithText("Save").performSemanticsAction(SemanticsActions.OnClick)
            val ledger = Ledger.get(app)
            compose.waitUntil(timeoutMillis = 30_000) { runBlocking { ledger.dao.fund("TASCA-BOND.TEST") }?.typed?.isin != null }
            assertEquals(TypedDetails(0.1, "IE00BK5BQT80"), runBlocking { ledger.dao.fund("TASCA-BOND.TEST") }!!.typed)
            compose.waitUntil(timeoutMillis = 30_000) { runBlocking { ledger.dao.holding(2) }?.quantity == 6.0 }
            assertEquals(400_000L, runBlocking { ledger.dao.holding(2) }!!.investedCents)
        }
    }
}

/** On the 1st the month recap opens over Home, and Back closes it for good, as the X does. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class RecapBackTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun backClosesTheRecapAndMarksTheMonthSeen() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val last = seedLastMonth(app)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.waitUntilAtLeastOneExists(hasContentDescription("Close recap"), 30_000)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.waitUntil(30_000) { compose.onAllNodes(hasContentDescription("Close recap")).fetchSemanticsNodes().isEmpty() }
            compose.waitUntilAtLeastOneExists(hasText("Expenses"), 30_000)
            compose.waitUntil(30_000) { runBlocking { Settings.get(app).current() }.recapClosed == last }
            scenario.onActivity { assertFalse("Back closed the recap, not the app", it.isFinishing) }
        }
    }
}

/** Two months back, so that last month isn't the first one, and last month's expenses: last month has a recap. */
private fun seedLastMonth(app: Application): kotlinx.datetime.YearMonth {
    val last = today().yearMonth.minus(1, DateTimeUnit.MONTH)
    runBlocking {
        val ledger = Ledger.get(app)
        ledger.ensureSeeded()
        val main = ledger.dao.accounts().single().id
        val food = ledger.dao.categories().first { it.kind == CategoryKind.EXPENSE && it.name == "Alimentari" }.id
        ledger.dao.insertTxns(
            listOf(last.minus(1, DateTimeUnit.MONTH), last, last).map { m ->
                Txn(kind = TxnKind.EXPENSE, amountCents = 5_000, date = m.firstDay, accountId = main, categoryId = food)
            },
        )
    }
    return last
}

/**
 * Opened from quick add's +, Tasca shows the keypad and, back on Home after it, no recap: that's not what it was opened
 * for. The recap opens once Tasca comes back from the background with nothing asked for. Quick add's voice entry on a
 * phone with no speech recognizer, or when the recognizer fails, opens the keypad with a line saying so.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class RecapHeldByQuickAddTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun theKeypadHoldsTheRecapUntilTascaComesBackOnItsOwn() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        seedLastMonth(app)
        ActivityScenario.launch<MainActivity>(shadowOf(QuickAdd.KEYPAD.pending(app)).savedIntent).use { scenario ->
            compose.waitUntilAtLeastOneExists(hasText("New transaction"), 30_000)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.waitUntilAtLeastOneExists(hasText("Expenses"), 30_000)
            repeat(20) {
                Thread.sleep(50)
                compose.waitForIdle()
                assertTrue("the recap opened beneath the keypad", compose.onAllNodes(hasContentDescription("Close recap")).fetchSemanticsNodes().isEmpty())
            }
            // To the background and back, as from the recent apps.
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            compose.waitUntilAtLeastOneExists(hasContentDescription("Close recap"), 30_000)
        }
    }

    @Test fun voiceEntryHoldsTheRecap() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        seedLastMonth(app)
        ActivityScenario.launch<MainActivity>(shadowOf(QuickAdd.VOICE.pending(app)).savedIntent).use {
            // Without a speech recognizer, as here, voice entry falls back to the keypad.
            compose.waitUntilAtLeastOneExists(hasText("New transaction") or hasText("Expenses"), 30_000)
            repeat(20) {
                Thread.sleep(50)
                compose.waitForIdle()
                assertTrue("the recap opened beneath voice entry", compose.onAllNodes(hasContentDescription("Close recap")).fetchSemanticsNodes().isEmpty())
            }
        }
    }

    @Test fun voiceWithNoSpeechRecognizerSaysSoOverTheKeypad() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        // Starting an activity that nothing on the phone handles then fails, as on a phone with no speech recognizer.
        shadowOf(app).checkActivities(true)
        ActivityScenario.launch<MainActivity>(shadowOf(QuickAdd.VOICE.pending(app)).savedIntent).use {
            compose.waitUntilAtLeastOneExists(hasText("New transaction"), 30_000)
            compose.waitUntilAtLeastOneExists(hasText(VoiceFailure.UNAVAILABLE.message), 30_000)
        }
    }

    @Test fun voiceWithARecognizerErrorSaysSoOverTheKeypad() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        ActivityScenario.launch<MainActivity>(shadowOf(QuickAdd.VOICE.pending(app)).savedIntent).use { scenario ->
            scenario.onActivity {
                val asked = shadowOf(it).nextStartedActivityForResult
                assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, asked.intent.action)
                // As when the recognizer has no network.
                shadowOf(it).receiveResult(asked.intent, RecognizerIntent.RESULT_NETWORK_ERROR, null)
            }
            compose.waitUntilAtLeastOneExists(hasText("New transaction"), 30_000)
            compose.waitUntilAtLeastOneExists(hasText(VoiceFailure.UNAVAILABLE.message), 30_000)
        }
    }
}
