package app.tasca

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.tasca.data.CategoryKind
import app.tasca.data.Ledger
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.Fall
import app.tasca.domain.Money
import app.tasca.domain.Period
import app.tasca.domain.PeriodKind
import app.tasca.domain.Recap
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.LocalReduceMotion
import app.tasca.ui.MASK
import app.tasca.ui.Settings
import app.tasca.ui.screens.RecapCard
import app.tasca.ui.screens.recapWords
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Home's month recap card, on data relative to today: what each state says, where it sits, what a tap, Close and the
 * rent choice in Settings do, that Hide amounts leaves no amount on it, that its words stay whole at 200 % text, and that
 * a good month's confetti plays once and never while the phone reduces motion. All amounts are made up. PNGs are
 * written only with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class RecapTest {
    private val now = today().yearMonth
    private val last = now.minus(1, DateTimeUnit.MONTH)

    /** What last month holds. Before it, six usual months (two for [SHORT], none for [FIRST]) with 300 € counted and the rent. */
    private enum class Last { GOOD, USUAL, MORE, THIN, SHORT, NONE, FIRST }

    private fun ledger(variant: Last): Ledger = inMemoryLedger().also { ledger ->
        runBlocking {
            ledger.ensureSeeded()
            val main = ledger.dao.accounts().first().id
            val ids = ledger.dao.categories().filter { it.kind == CategoryKind.EXPENSE }.associate { it.name to it.id }
            ledger.dao.insertTxns(
                (1..monthsBefore(variant)).flatMap { usual(last.minus(it, DateTimeUnit.MONTH), main, ids) } + when (variant) {
                    Last.GOOD -> spend(last, main, ids, "Alimentari", 5_000, 4) + spend(last, main, ids, "Svago", 1_000, 4) + spend(last, main, ids, "Casa", 70_000, 1)
                    Last.USUAL -> usual(last, main, ids) + spend(last, main, ids, "Casa", 70_000, 1)
                    Last.MORE -> spend(last, main, ids, "Alimentari", 5_000, 4) + spend(last, main, ids, "Svago", 6_000, 4) + spend(last, main, ids, "Casa", 70_000, 1)
                    Last.THIN -> spend(last, main, ids, "Alimentari", 5_000, 2)
                    Last.SHORT, Last.FIRST -> usual(last, main, ids)
                    Last.NONE -> emptyList()
                },
            )
        }
    }

    private fun monthsBefore(variant: Last) = when (variant) {
        Last.SHORT -> 2
        Last.FIRST -> 0
        else -> 6
    }

    /** [times] expenses of [cents] in [category], on the first days of [month]. */
    private fun spend(month: YearMonth, account: Long, ids: Map<String, Long>, category: String, cents: Long, times: Int) = (1..times).map { day ->
        Txn(kind = TxnKind.EXPENSE, amountCents = cents, date = month.firstDay.plus(day - 1, DateTimeUnit.DAY), accountId = account, categoryId = ids.getValue(category))
    }

    /** Alimentari 4 × 50 €, Svago 4 × 25 € and the rent, Casa 700 €. */
    private fun usual(month: YearMonth, account: Long, ids: Map<String, Long>) =
        spend(month, account, ids, "Alimentari", 5_000, 4) + spend(month, account, ids, "Svago", 2_500, 4) + spend(month, account, ids, "Casa", 70_000, 1)

    /** What the card says about last month in each variant that has a card. */
    private fun expected(variant: Last): Recap = when (variant) {
        Last.GOOD -> Recap.Good(last, listOf("Alimentari"), "Casa", null, pct = 20, fell = Fall("Svago", 6_000), usualOf = 6)
        Last.USUAL -> Recap.Usual(last, listOf("Alimentari"), "Casa", null, usualOf = 6)
        Last.MORE -> Recap.More(last, listOf("Svago", "Alimentari"), "Casa", null, usualOf = 6)
        Last.THIN -> Recap.NoVerdict(last, listOf("Alimentari"), "Casa", null, Recap.Why.THIN_MONTH)
        Last.SHORT -> Recap.NoVerdict(last, listOf("Alimentari", "Svago"), "Casa", null, Recap.Why.SHORT_HISTORY)
        Last.NONE, Last.FIRST -> error("$variant has no card")
    }

    private fun ComposeUiTest.count(text: String, substring: Boolean = false) =
        onAllNodesWithText(text, substring, useUnmergedTree = true).fetchSemanticsNodes().size

    /** The card's words are on screen. */
    private fun ComposeUiTest.assertShows(recap: Recap, hidden: Boolean = false) {
        val words = recapWords(recap, hidden)
        waitFor(words.title)
        for (text in listOf(words.body, words.caption)) assertEquals(1, count(text), "the card says \"$text\"")
    }

    /** Taps on the UI thread, where Navigation can start a screen. */
    private fun ComposeUiTest.tap(description: String) = onNode(hasContentDescription(description)).performSemanticsAction(SemanticsActions.OnClick)

    /** Home shows no card, for a while after it has loaded. */
    private fun ComposeUiTest.assertNoCard() {
        waitFor("Expenses")
        repeat(10) {
            Thread.sleep(50)
            waitForIdle()
            assertEquals(0, count(" is done", substring = true), "a card shows")
        }
    }

    @Test fun eachStateShowsItsWords() {
        for (variant in listOf(Last.GOOD, Last.USUAL, Last.MORE, Last.THIN, Last.SHORT)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = AppViewModel(ledger(variant), tempSettings())
            showApp(vm)
            val recap = expected(variant)
            assertShows(recap)
            assertEquals(recap, vm.recap.value)
            // At the top, above the period row, without scrolling.
            val card = onNodeWithText(recapWords(recap, false).title, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val period = onNodeWithText(Period.of(PeriodKind.MONTH).label(), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue(card.top >= 0 && card.top < period.top, "$variant: the card is not above the period row")
        }
    }

    @Test fun noCardForAnEmptyOrFirstMonth() {
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = AppViewModel(ledger(Last.NONE), tempSettings())
            showApp(vm)
            waitFor("Expenses")
            // On the 1st of last month the month before it, with five usual months before it, had a card. Set after
            // Home has resumed, which sets the day to today.
            vm.newDay(last.firstDay)
            waitFor(recapWords(Recap.Usual(last.minus(1, DateTimeUnit.MONTH), listOf("Alimentari"), "Casa", null, 5), false).title)
            vm.newDay(today())
            waitUntil(timeoutMillis = 10_000) { count(" is done", substring = true) == 0 }
            assertNoCard()
        }
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            showApp(AppViewModel(ledger(Last.FIRST), tempSettings()))
            assertNoCard()
        }
    }

    @Test fun rentIsLeftOutAndCanBeChanged() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(Last.USUAL), tempSettings())
        showApp(vm)
        assertShows(expected(Last.USUAL))
        assertTrue(count("Counted: all expenses except rent (Casa).", substring = true) == 1)

        tap("Settings")
        waitFor("Default accounts")
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Recap on the 1st"))
        onNodeWithText("Rent").performClick()
        waitFor("The recap leaves this category out, so a month isn't judged by when the rent was paid.")
        // The last choice, below the categories.
        onNode(hasText("None") and hasClickAction()).performScrollTo().performClick()
        waitFor("None: rent counts too")
        tap("Back")

        // Two rents of 700 € now count: 1.700 € against a usual 1.000 €.
        assertShows(Recap.More(last, listOf("Casa", "Alimentari"), null, null, usualOf = 6))
        assertEquals(1, count("Counted: all your expenses. A usual month is the middle of 6 recent months."))
    }

    @Test fun aTapShowsTheMonthsCategoriesAndBackReturns() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(Last.GOOD), tempSettings())
        showApp(vm)
        val title = recapWords(expected(Last.GOOD), false).title
        waitFor(title)
        onNode(hasText(title) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        waitFor(Period.of(PeriodKind.MONTH, last.firstDay).label())
        waitUntil(timeoutMillis = 10_000) { count(title) == 0 }
        // Last month's categories, Alimentari's 200 € among them.
        waitFor(Money.format(20_000))

        vm.homeBack()
        waitFor(Period.of(PeriodKind.MONTH).label())
        waitFor(title)
    }

    /** The usual ledger, with this month logged as a usual month too, so that next month has a card about it. */
    private fun ledgerWithThisMonth(): Ledger = ledger(Last.USUAL).also { ledger ->
        runBlocking {
            val main = ledger.dao.accounts().first().id
            val ids = ledger.dao.categories().filter { it.kind == CategoryKind.EXPENSE }.associate { it.name to it.id }
            ledger.dao.insertTxns(usual(now, main, ids))
        }
    }

    private val next = now.plus(1, DateTimeUnit.MONTH)
    private val thisMonthsCard = Recap.Usual(now, listOf("Alimentari"), "Casa", null, usualOf = 6)

    @Test fun onANewMonthHomeMovesToItWithTheCardAboutTheMonthJustEnded() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledgerWithThisMonth(), tempSettings())
        showApp(vm)
        assertShows(expected(Last.USUAL))

        // As Home comes back on the 1st of next month.
        vm.newDay(next.firstDay)
        assertShows(thisMonthsCard)
        assertEquals(Period.of(PeriodKind.MONTH, next.firstDay), vm.homePeriod.value)
        waitFor(Period.of(PeriodKind.MONTH, next.firstDay).label())

        val title = recapWords(thisMonthsCard, false).title
        onNode(hasText(title) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        waitFor(Period.of(PeriodKind.MONTH, now.firstDay).label())
        waitUntil(timeoutMillis = 10_000) { count(title) == 0 }
        vm.homeBack()
        waitFor(Period.of(PeriodKind.MONTH, next.firstDay).label())
        waitFor(title)
    }

    @Test fun aPeriodPickedByHandStaysWhenTheMonthChanges() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledgerWithThisMonth(), tempSettings())
        showApp(vm)
        assertShows(expected(Last.USUAL))
        val lastYear = Period.of(PeriodKind.YEAR, today().minus(1, DateTimeUnit.YEAR))
        vm.setHomePeriod(lastYear)
        waitFor(lastYear.label())

        vm.newDay(next.firstDay)
        waitForIdle()
        assertEquals(lastYear, vm.homePeriod.value)
        assertEquals(0, count(" is done", substring = true), "Home looks at another period, so no card")
        // Back goes to the new month, with its card.
        vm.homeBack()
        waitFor(Period.of(PeriodKind.MONTH, next.firstDay).label())
        assertShows(thisMonthsCard)

        // A search widened to all time from Home's month ends on the month that replaced it.
        vm.homeQuery.value = "Alimentari"
        vm.searchAllTime()
        val after = next.plus(1, DateTimeUnit.MONTH)
        vm.newDay(after.firstDay)
        assertEquals(Period.of(PeriodKind.ALL), vm.homePeriod.value)
        vm.clearHomeSearch()
        assertEquals(Period.of(PeriodKind.MONTH, after.firstDay), vm.homePeriod.value)
    }

    @Test fun closeLastsForTheMonth() {
        val ledger = ledger(Last.USUAL)
        val settings = tempSettings()
        val title = recapWords(expected(Last.USUAL), false).title
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            showApp(AppViewModel(ledger, settings))
            waitFor(title)
            tap("Close recap")
            waitUntil(timeoutMillis = 10_000) { count(title) == 0 }
        }
        val deadline = System.currentTimeMillis() + 10_000
        while (runBlocking { settings.current() }.recapClosed != last && System.currentTimeMillis() < deadline) Thread.sleep(20)

        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = AppViewModel(ledger, settings)
            showApp(vm)
            assertNoCard()

            // A month later, with this month's expenses logged, this month's card shows.
            runBlocking {
                val main = ledger.dao.accounts().first().id
                val ids = ledger.dao.categories().filter { it.kind == CategoryKind.EXPENSE }.associate { it.name to it.id }
                ledger.dao.insertTxns(usual(now, main, ids))
            }
            vm.newDay(now.plus(1, DateTimeUnit.MONTH).firstDay)
            val next = recapWords(Recap.Usual(now, listOf("Alimentari"), "Casa", null, usualOf = 6), false)
            waitFor(next.title)
            assertEquals(1, count(next.body))

            vm.setMonthRecap(false)
            waitUntil(timeoutMillis = 10_000) { count(next.title) == 0 }
        }
    }

    @Test fun hiddenAmountsShowOnlyPercentsAndNames() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(Last.GOOD), tempSettings())
        vm.setAmountsHidden(true)
        showApp(vm)
        assertShows(expected(Last.GOOD), hidden = true)
        assertEquals(1, count("You spent 20% less than in a usual month. Svago went down the most."))
        waitForIdle()
        val anAmount = Regex("""\d[\d.]*(,\d{1,2})?[  ]€""")
        val words = onAllNodes(SemanticsMatcher("any node") { true }, useUnmergedTree = true).fetchSemanticsNodes().flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        }
        for (word in words) {
            assertTrue(anAmount.find(word) == null, "Home shows an amount: $word")
            assertFalse(MASK in word, "Home reads the asterisks aloud: $word")
        }
    }

    @Test fun theCardKeepsItsWordsWholeAtTwiceTheTextSize() {
        for (variant in listOf(Last.GOOD, Last.MORE, Last.SHORT)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            showApp(AppViewModel(ledger(variant), tempSettings()), fontScale = 2f)
            assertShows(expected(variant))
            waitForIdle()
            assertEquals(emptyList(), brokenWords(), "Home with the $variant card at 200 %")
        }
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            showApp(AppViewModel(ledger(Last.USUAL), tempSettings()), fontScale = 2f)
            waitFor("Expenses")
            tap("Settings")
            waitFor("Default accounts")
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Rent"))
            waitForIdle()
            assertEquals(emptyList(), brokenWords(), "Settings › Month recap at 200 %")
            onNodeWithText("Rent").performClick()
            waitFor("The recap leaves this category out, so a month isn't judged by when the rent was paid.")
            assertEquals(emptyList(), brokenWords(), "the rent dialog at 200 %")
        }
    }

    /** The card alone in a 379 dp column, as Home lays it out, shown when [shown] turns true. */
    private fun ComposeUiTest.bareCard(recap: Recap, celebrate: () -> Boolean, reduceMotion: Boolean, shown: () -> Boolean) = setContent {
        CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, 1f)) {
            TascaTheme(ThemeMode.LIGHT) {
                CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                    Box(Modifier.width(411.dp).padding(16.dp)) { if (shown()) RecapCard(recap, celebrate, {}, {}) }
                }
            }
        }
    }

    /** The card's pictures the frame it first shows, 600 ms later and at rest; nothing moves at rest. */
    private fun ComposeUiTest.moments(recap: Recap, celebrate: () -> Boolean, reduceMotion: Boolean = false, name: String? = null): Triple<List<Int>, List<Int>, List<Int>> {
        var shown by mutableStateOf(false)
        bareCard(recap, celebrate, reduceMotion) { shown }
        waitForIdle()
        mainClock.autoAdvance = false
        shown = true
        mainClock.advanceTimeByFrame()
        val first = pixels()
        mainClock.advanceTimeBy(600)
        val midway = pixels()
        if (name != null) png(name)
        mainClock.advanceTimeBy(2_000)
        val rest = pixels()
        mainClock.advanceTimeBy(2_000)
        assertEquals(rest, pixels(), "nothing moves at rest")
        return Triple(first, midway, rest)
    }

    @Test fun confettiPlaysOnceAndNotWithReduceMotion() {
        val good = expected(Last.GOOD)
        runDesktopComposeUiTest(900, 500) {
            val (_, midway, rest) = moments(good, celebrate = { true }, name = "recap-confetti-midway")
            assertNotEquals(rest, midway, "600 ms in, the confetti falls")
        }
        runDesktopComposeUiTest(900, 500) {
            val (first, midway, rest) = moments(good, celebrate = { false })
            assertEquals(rest, first, "a month already celebrated throws no confetti")
            assertEquals(rest, midway, "a month already celebrated throws no confetti")
        }
        runDesktopComposeUiTest(900, 500) {
            var asked = 0
            val (first, midway, rest) = moments(good, celebrate = { asked++; true }, reduceMotion = true)
            assertEquals(rest, first, "no confetti while the phone reduces motion")
            assertEquals(rest, midway, "no confetti while the phone reduces motion")
            assertEquals(1, asked, "with reduced motion the moment is spent too")
        }
        runDesktopComposeUiTest(900, 500) {
            var asked = 0
            val (first, midway, rest) = moments(expected(Last.USUAL), celebrate = { asked++; true })
            assertEquals(rest, midway, "a usual month throws no confetti")
            assertEquals(rest, first)
            assertEquals(0, asked, "a usual month is not celebrated")
        }
    }

    @Test fun celebrateIsTrueOnceAcrossRestarts() {
        val ledger = ledger(Last.GOOD)
        val settings = tempSettings()
        val vm = AppViewModel(ledger, settings)
        assertTrue(vm.celebrate(last))
        assertFalse(vm.celebrate(last))
        val deadline = System.currentTimeMillis() + 10_000
        while (runBlocking { settings.current() }.recapCelebrated != last && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertFalse(AppViewModel(ledger, settings).celebrate(last), "after a restart")
        assertTrue(AppViewModel(ledger, settings).celebrate(now), "another month")
    }

    /** Every card state, light and dark, at 100 % and 200 % text, and with Hide amounts on; then Settings › Month recap and its dialog. */
    @Test fun pictures() {
        if (shots == null) return
        for (variant in listOf(Last.GOOD, Last.USUAL, Last.MORE, Last.THIN, Last.SHORT)) for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            for (scale in listOf(1f, 2f)) for (hidden in listOf(false, true)) {
                if (hidden && (scale != 1f || variant != Last.GOOD)) continue
                runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
                    val vm = AppViewModel(ledger(variant), tempSettings())
                    vm.setTheme(mode)
                    vm.setAmountsHidden(hidden)
                    showApp(vm, scale)
                    assertShows(expected(variant), hidden)
                    waitForIdle()
                    val name = "recap-${variant.name.lowercase()}-${mode.name.lowercase()}-${(scale * 100).toInt()}"
                    png(if (hidden) "$name-hidden" else name)
                }
            }
        }
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) for (scale in listOf(1f, 2f)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val name = "${mode.name.lowercase()}-${(scale * 100).toInt()}"
            val vm = AppViewModel(ledger(Last.USUAL), tempSettings())
            vm.setTheme(mode)
            showApp(vm, scale)
            waitFor("Expenses")
            tap("Settings")
            waitFor("Default accounts")
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Rent"))
            waitForIdle()
            png("settings-month-recap-$name")
            // Not a click, which would leave the pointer hovering over a row of the dialog.
            onNodeWithText("Rent").performSemanticsAction(SemanticsActions.OnClick)
            waitFor("The recap leaves this category out, so a month isn't judged by when the rent was paid.")
            png("settings-rent-dialog-$name")
        }
    }
}
