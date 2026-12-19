package app.tasca

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import app.tasca.data.Account
import app.tasca.data.Budget
import app.tasca.data.CategoryKind
import app.tasca.data.Holding
import app.tasca.data.Ledger
import app.tasca.data.Quote
import app.tasca.data.Recurring
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.Frequency
import app.tasca.domain.Money
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.HomeView
import app.tasca.ui.MASK
import app.tasca.ui.StatsPage
import app.tasca.ui.TascaUi
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Hide amounts: with it on, no screen shows or reads aloud what you have or earn (the Net worth, the Total, the balances
 * on Accounts, the month's expenses and income, investments, numbers of shares), while the default expense account's
 * balance on Home and on Accounts, single transactions, budgets and regular payments still show; the eye brings everything back; and the choice is kept.
 *
 * A screen added later is covered only once it is visited here.
 */
@OptIn(ExperimentalTestApi::class)
class PrivacyModeTest {
    private val opening = 1_234_567L
    private val card = 55_500L
    private val coffee = 4_321L
    private val lunch = 1_150L
    private val pay = 765_432L
    private val gift = 12_300L
    private val rent = 81_900L
    private val budget = 15_500L
    private val shares = 37.0
    private val paid = 222_200L
    private val price = 71.5
    private val worth = 264_550L

    private var coffeeId = 0L
    private var mainId = 0L
    private var cardId = 0L

    /** Main's balance, and the Total with the card. */
    private val mainBalance = opening - coffee - lunch + pay + gift
    private val total = mainBalance + card

    private fun ledger(): Ledger = inMemoryLedger { _, _ -> error("offline") }.also { ledger ->
        runBlocking {
            ledger.ensureSeeded()
            val main = ledger.dao.accounts().first()
            mainId = main.id
            cardId = ledger.saveAccount(Account(name = "Card", color = 0, initialCents = card))
            ledger.dao.upsertAccount(main.copy(initialCents = opening))
            val categories = ledger.dao.categories()
            val expense = categories.first { it.kind == CategoryKind.EXPENSE }.id
            val income = categories.first { it.kind == CategoryKind.INCOME }.id
            coffeeId = ledger.dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = coffee, date = today(), accountId = main.id, categoryId = expense, note = "cornetto"))
            // Two of each, so that the month's expenses and income are no single transaction's amount.
            ledger.dao.upsertTxn(Txn(kind = TxnKind.INCOME, amountCents = pay, date = today(), accountId = main.id, categoryId = income))
            ledger.dao.upsertTxn(Txn(kind = TxnKind.INCOME, amountCents = gift, date = today(), accountId = main.id, categoryId = income))
            ledger.dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = lunch, date = today(), accountId = main.id, categoryId = expense))
            ledger.dao.upsertBudget(Budget(expense, budget))
            ledger.dao.upsertRecurring(
                Recurring(
                    name = "Rent", kind = TxnKind.EXPENSE, amountCents = rent, accountId = main.id, categoryId = expense,
                    frequency = Frequency.MONTHLY, startDate = today().plus(10, DateTimeUnit.DAY),
                ),
            )
            ledger.dao.upsertHolding(Holding(accountId = main.id, symbol = "WORLD.MI", name = "World ETF", quantity = shares, investedCents = paid))
            ledger.dao.upsertQuotes(listOf(Quote("WORLD.MI", price, null, "EUR", 1.0, 0)))
        }
    }

    /** Every text and description on screen, as a screen reader meets them one by one. */
    private fun ComposeUiTest.words(): List<String> =
        onAllNodes(SemanticsMatcher("any node") { true }, useUnmergedTree = true).fetchSemanticsNodes().flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                listOfNotNull(node.config.getOrNull(SemanticsProperties.EditableText)?.text)
        }

    private val anAmount = Regex("""\d[\d.]*(,\d{1,2})?[  ]€""")

    /** Nothing on [screen] is an amount or the seeded number of shares, and what is drawn for a hidden one is never read. */
    private fun ComposeUiTest.assertNoAmounts(screen: String) {
        waitForIdle()
        val words = words()
        assertTrue(words.isNotEmpty(), "$screen is empty")
        for (word in words) {
            assertTrue(anAmount.find(word) == null, "$screen shows an amount: $word")
            assertTrue(MASK !in word, "$screen reads the asterisks aloud: $word")
            assertTrue("37 ×" !in word, "$screen shows the number of shares: $word")
        }
    }

    /** [screen] shows each of [shown] and none of [hidden], all amounts in cents. */
    private fun ComposeUiTest.assertShows(screen: String, shown: List<Long>, hidden: List<Long>) {
        waitForIdle()
        val words = words()
        for (cents in shown) assertTrue(words.any { Money.format(cents) in it }, "$screen hides ${Money.format(cents)}")
        for (cents in hidden) for (form in listOf(Money.format(cents), Money.format(cents, compact = true))) {
            assertTrue(words.none { form in it }, "$screen shows $form")
        }
        for (word in words) assertTrue(MASK !in word, "$screen reads the asterisks aloud: $word")
    }

    /** Taps on the UI thread, where Navigation can start a screen. */
    private fun ComposeUiTest.tap(description: String) = onNode(hasContentDescription(description)).performSemanticsAction(SemanticsActions.OnClick)

    @Test fun noScreenShowsOrReadsAnAmountWhileTheyAreHidden() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(), tempSettings())
        showApp(vm)
        waitFor(Money.format(total))
        assertTrue(words().any { anAmount.containsMatchIn(it) }, "the check finds amounts while they show")

        vm.setAmountsHidden(true)
        waitFor("Amount hidden")
        png("privacy-home")
        assertShows("Home", shown = emptyList(), hidden = listOf(total, coffee + lunch, pay + gift))
        // Main is the default expense account, the only figure of what you have that shows.
        vm.selectedAccount.value = mainId
        waitFor(Money.format(mainBalance))
        png("privacy-home-main")
        assertShows("Home with Main picked", shown = listOf(mainBalance), hidden = listOf(total, coffee + lunch, pay + gift))
        vm.selectedAccount.value = cardId
        waitFor("Card")
        assertShows("Home with the card picked", shown = emptyList(), hidden = listOf(card, total))
        vm.selectedAccount.value = null
        vm.homeView.value = HomeView.TRANSACTIONS
        waitFor("cornetto", substring = true)
        png("privacy-home-transactions")
        assertShows("Home's transactions", shown = listOf(coffee, lunch, pay, gift), hidden = listOf(total, coffee + lunch, pay + gift))

        openTab("Accounts")
        waitFor("Net worth")
        png("privacy-accounts")
        // Main's row shows its cash, not its investments; the card, the Net worth and its two parts are hidden.
        assertShows("Accounts", shown = listOf(mainBalance - paid), hidden = listOf(worth, card, total, total + worth - paid, total - paid))

        openTab("Investments")
        waitFor("Value now")
        waitFor("World ETF")
        png("privacy-investments")
        assertNoAmounts("Investments")
        vm.breakdownAsked.value = true
        waitForIdle()
        assertNoAmounts("Investments' breakdown")

        openTab("Home")
        waitFor("Amount hidden")
        tap("Plan")
        waitFor("Rent")
        png("privacy-plan")
        assertShows("Plan", shown = listOf(rent, budget), hidden = emptyList())

    }

    /** Stats always shows its figures, the month's spending among them, which Home hides. */
    @Test fun statsShowsItsFiguresWhileAmountsAreHidden() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(), tempSettings())
        vm.setAmountsHidden(true)
        showApp(vm)
        waitFor("Amount hidden")
        openTab("Stats")
        waitFor(Money.format(coffee + lunch))
        png("privacy-stats")
        waitForIdle()
        assertTrue(words().none { MASK in it || "hidden" in it }, "Stats hides or masks a figure")
    }

    /**
     * Unlike the rest of Stats, the Pillars page hides its amounts: shares only, also in a pillar's shortfall, where
     * each one counts, and what fills the emergency fund, which takes part of an account.
     */
    @Test fun thePillarsPageShowsSharesOnly() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        // The plan's worked example with Savings at 6.000 €: the emergency fund is short.
        val ledger = inMemoryLedger { _, _ -> error("offline") }.also { runBlocking { it.seedPillars(today(), 6_000_00) } }
        val vm = AppViewModel(ledger, tempSettings())
        vm.setPillars(true)
        vm.setStatsPage(StatsPage.PILLARS)
        vm.setAmountsHidden(true)
        showApp(vm)
        waitFor("Amount hidden")
        openTab("Stats")
        waitFor("Your money in pillars")
        val list = onNode(hasScrollToIndexAction())
        for (i in 0 until list.fetchSemanticsNode().config[SemanticsProperties.CollectionInfo].rowCount) {
            list.performScrollToIndex(i)
            assertNoAmounts("Stats' Pillars page, row $i")
        }
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Where each one counts"))
        onNode(hasText("Where each one counts") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        waitFor("Account · Liquidity, Emergency fund", substring = true)
        assertNoAmounts("Where each one counts")
        // The summary, Liquidity, then the emergency fund.
        list.performScrollToIndex(2)
        waitForIdle()
        onNode(hasText("Emergency fund") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        waitFor("What fills it")
        assertNoAmounts("What fills the emergency fund")
    }

    /** Before there are targets all the cash is idle, and where it is shows shares only. */
    @Test fun thePillarsPageWithoutTargetsShowsSharesOnly() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(), tempSettings())
        vm.setPillars(true)
        vm.setStatsPage(StatsPage.PILLARS)
        vm.setAmountsHidden(true)
        showApp(vm)
        waitFor("Amount hidden")
        openTab("Stats")
        waitFor("Your money in pillars")
        png("privacy-pillars")
        assertNoAmounts("Stats' Pillars page")
        // All the cash is idle: there aren't 3 complete months of expenses to set the targets.
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Idle cash"))
        onNode(hasText("Idle cash") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        waitFor("What fills it")
        assertNoAmounts("Where idle cash is")
    }

    /** Home, Accounts and Investments with amounts shown and hidden, light and dark: pictures only. */
    @Test fun pictures() {
        if (shots == null) return
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) for (hidden in listOf(false, true)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = AppViewModel(ledger(), tempSettings())
            vm.setTheme(mode)
            vm.setAmountsHidden(hidden)
            val name = "${if (hidden) "hidden" else "shown"}-${mode.name.lowercase()}"
            showApp(vm)
            waitFor("Expenses")
            waitForIdle()
            png("home-$name")
            vm.homeView.value = HomeView.TRANSACTIONS
            waitFor("cornetto", substring = true)
            png("home-transactions-$name")
            openTab("Accounts")
            waitFor("Net worth")
            png("accounts-$name")
            openTab("Investments")
            waitFor("World ETF")
            png("investments-$name")
        }
    }

    @Test fun theEyeShowsTheAmountsAgain() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(), tempSettings())
        showApp(vm)
        waitFor(Money.format(total))
        for (tab in listOf("Home", "Accounts", "Investments")) {
            openTab(tab)
            waitForIdle()
            tap("Hide amounts")
            waitUntil(timeoutMillis = 10_000) { vm.amountsHidden.value }
            when (tab) {
                "Home" -> assertShows(tab, shown = emptyList(), hidden = listOf(total, coffee + lunch, pay + gift))
                "Accounts" -> assertShows(tab, shown = listOf(mainBalance - paid), hidden = listOf(card, total))
                else -> assertNoAmounts(tab)
            }
            tap("Hide amounts")
            waitUntil(timeoutMillis = 10_000) { !vm.amountsHidden.value }
        }
        openTab("Home")
        waitFor(Money.format(total))
    }

    @Test fun aTransactionOpenedToBeChangedShowsItsAmount() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(), tempSettings())
        val route = mutableStateOf<String?>(null)
        setContent { CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, 1f)) { TascaUi(vm, NoPlatform, route) } }
        vm.setAmountsHidden(true)
        waitFor("Amount hidden")
        route.value = "txn?id=$coffeeId"
        waitFor(Money.format(coffee))
    }

    @Test fun theChoiceIsKeptForTheNextStart() {
        val ledger = ledger()
        val settings = tempSettings()
        AppViewModel(ledger, settings).setAmountsHidden(true)
        val deadline = System.currentTimeMillis() + 10_000
        while (!runBlocking { settings.current() }.hideAmounts && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals(true, AppViewModel(ledger, settings).amountsHidden.value)
    }
}
