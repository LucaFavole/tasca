package app.tasca

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.percentOffset
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import app.tasca.data.CategoryKind
import app.tasca.data.Ledger
import app.tasca.data.NetWorth
import app.tasca.data.NetWorthPoint
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.Fall
import app.tasca.domain.MonthReview
import app.tasca.domain.Period
import app.tasca.domain.PeriodKind
import app.tasca.domain.Recap
import app.tasca.domain.RecapPage
import app.tasca.domain.monthName
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.LocalReduceMotion
import app.tasca.ui.MASK
import app.tasca.ui.Settings
import app.tasca.ui.TascaUi
import app.tasca.ui.reduceMotionForTests
import app.tasca.ui.screens.RecapScreen
import app.tasca.ui.screens.verdictWords
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The full-screen month recap, on data relative to today: when it opens by itself, the ways to close it and that it
 * stays closed, reopening it from Settings, its pages and the ones left out, moving between them, Hide amounts, 200 %
 * text, the confetti and Reduce Motion. Back is tested on Android, where it is a key. All amounts are made up. PNGs
 * are written only with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class RecapTest {
    @AfterTest fun motionBack() { reduceMotionForTests = false }

    private val now = today().yearMonth
    private val last = now.minus(1, DateTimeUnit.MONTH)
    private val lastName = monthName(last.month).replaceFirstChar(Char::uppercase)

    /** What last month holds. Before it, six usual months (two for [SHORT], none for [FIRST]) with 300 € counted and the rent. */
    private enum class Last { GOOD, USUAL, MORE, THIN, SHORT, NONE, FIRST }

    /** The month [variant], with pay in it and the month before when [income], and net worth points over it when [points]. */
    private fun ledger(variant: Last, income: Boolean = false, points: Boolean = false): Ledger = inMemoryLedger().also { ledger ->
        runBlocking {
            ledger.ensureSeeded()
            val main = ledger.dao.accounts().first().id
            val categories = ledger.dao.categories()
            val ids = categories.filter { it.kind == CategoryKind.EXPENSE }.associate { it.name to it.id }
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
            if (income) {
                val pay = categories.first { it.kind == CategoryKind.INCOME }.id
                ledger.dao.insertTxns(listOf(last, last.minus(1, DateTimeUnit.MONTH)).map { m ->
                    Txn(kind = TxnKind.INCOME, amountCents = 250_000, date = m.firstDay.plus(26, DateTimeUnit.DAY), accountId = main, categoryId = pay)
                })
            }
            if (points) {
                val before = last.firstDay.minus(1, DateTimeUnit.DAY)
                ledger.dao.insertPoints(
                    listOf(NetWorthPoint(before, NetWorth(1_800_000, 2_400_000, 300_000))) +
                        (0 until last.numberOfDays step 3).map { d ->
                            NetWorthPoint(last.firstDay.plus(d, DateTimeUnit.DAY), NetWorth(1_800_000L + d * 3_000L, 2_400_000L, 300_000L + d * 2_000L))
                        },
                )
            }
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

    /** The verdict on last month in each variant that has one. */
    private fun expected(variant: Last): Recap = when (variant) {
        Last.GOOD -> Recap.Good(last, listOf("Alimentari"), "Casa", null, pct = 20, fell = Fall("Svago", 6_000), usualOf = 6)
        Last.USUAL -> Recap.Usual(last, listOf("Alimentari"), "Casa", null, usualOf = 6)
        Last.MORE -> Recap.More(last, listOf("Svago", "Alimentari"), "Casa", null, usualOf = 6)
        Last.THIN -> Recap.NoVerdict(last, listOf("Alimentari"), "Casa", null, Recap.Why.THIN_MONTH)
        Last.SHORT -> Recap.NoVerdict(last, listOf("Alimentari", "Svago"), "Casa", null, Recap.Why.SHORT_HISTORY)
        Last.NONE, Last.FIRST -> error("$variant has no recap")
    }

    private fun ComposeUiTest.count(text: String, substring: Boolean = false) =
        onAllNodesWithText(text, substring, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun ComposeUiTest.open() = onAllNodes(hasContentDescription("Close recap")).fetchSemanticsNodes().isNotEmpty()

    /** The recap is open on its first page, with [recap]'s words. */
    private fun ComposeUiTest.assertOpens(recap: Recap, hidden: Boolean = false) {
        val words = verdictWords(recap, hidden)
        waitFor(words.lead)
        assertTrue(open(), "the X shows")
        assertEquals(1, count("$lastName is done"))
        assertEquals(1, count(words.caption))
    }

    /** Home shows no recap, for a while after it has loaded. */
    private fun ComposeUiTest.assertNoRecap() {
        waitFor("Expenses")
        repeat(10) {
            Thread.sleep(50)
            waitForIdle()
            assertFalse(open(), "a recap shows")
        }
    }

    /** Taps on the UI thread, where Navigation can start a screen. */
    private fun ComposeUiTest.tap(description: String) = onNode(hasContentDescription(description)).performSemanticsAction(SemanticsActions.OnClick)

    /** What the progress bar says, such as "Page 2 of 4, Where it went". */
    private fun ComposeUiTest.progress(): String =
        onNode(hasContentDescription("Page ", substring = true)).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()

    /** The page on show, as the progress bar numbers it: "Page 2 of 4". */
    private fun ComposeUiTest.page(): String = progress().substringBefore(",")

    private fun ComposeUiTest.next() {
        onRoot().performTouchInput { swipeLeft() }
        waitForIdle()
    }

    /** Waits for [settings] to have stored [month] as seen. */
    private fun waitSeen(settings: Settings, month: YearMonth) {
        val deadline = System.currentTimeMillis() + 10_000
        while (runBlocking { settings.current() }.recapClosed != month && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals(month, runBlocking { settings.current() }.recapClosed)
    }

    @Test fun eachStateOpensByItselfWithItsWords() {
        for (variant in listOf(Last.GOOD, Last.USUAL, Last.MORE, Last.THIN, Last.SHORT)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = AppViewModel(ledger(variant), tempSettings(recap = true))
            showApp(vm)
            assertOpens(expected(variant))
            assertEquals(RecapPage.Verdict(expected(variant)), vm.lastRecap.value!!.pages.first())
        }
    }

    @Test fun noRecapForAnEmptyOrFirstMonth() {
        for (variant in listOf(Last.NONE, Last.FIRST)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = AppViewModel(ledger(variant), tempSettings(recap = true))
            showApp(vm)
            assertNoRecap()
            assertEquals(null, vm.lastRecap.value)
        }
    }

    /** Each way to close it leaves Home, marks the month as seen, and it doesn't open again, also after a restart. */
    @Test fun theXASwipeDownAndDoneEachCloseItForGood() {
        val ways: List<Pair<String, ComposeUiTest.() -> Unit>> = listOf(
            "the X" to { tap("Close recap") },
            "a swipe down" to { onRoot().performTouchInput { swipeDown(startY = height * 0.3f, endY = height * 0.9f) } },
            "Done" to {
                while (count("Done") == 0) next()
                onNodeWithText("Done").performSemanticsAction(SemanticsActions.OnClick)
            },
        )
        for ((way, close) in ways) {
            val ledger = ledger(Last.GOOD)
            val settings = tempSettings(recap = true)
            runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
                showApp(AppViewModel(ledger, settings))
                assertOpens(expected(Last.GOOD))
                close()
                waitUntil(timeoutMillis = 10_000) { !open() }
                assertNoRecap()
            }
            waitSeen(settings, last)
            runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
                showApp(AppViewModel(ledger, settings))
                assertNoRecap()
            }
            println("closed for good with $way")
        }
    }

    @Test fun aShortSwipeDownLeavesItOpen() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        showApp(AppViewModel(ledger(Last.GOOD), tempSettings(recap = true)))
        assertOpens(expected(Last.GOOD))
        onRoot().performTouchInput { swipeDown(startY = height * 0.4f, endY = height * 0.4f + 100f) }
        waitForIdle()
        assertTrue(open(), "a pull of 50 dp doesn't close it")
    }

    @Test fun settingsReopensItAndWithTheSwitchOffItWaitsThere() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(Last.USUAL), tempSettings(recap = true))
        vm.setMonthRecap(false)
        showApp(vm)
        assertNoRecap()
        tap("Settings")
        waitFor("Default accounts")
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Show last month's recap"))
        onNodeWithText("Show last month's recap").performSemanticsAction(SemanticsActions.OnClick)
        assertOpens(expected(Last.USUAL))
        tap("Close recap")
        waitFor("Show last month's recap")
        assertFalse(open())
    }

    @Test fun settingsSaysWhenThereIsNothingToShow() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        showApp(AppViewModel(ledger(Last.NONE), tempSettings(recap = true)))
        waitFor("Expenses")
        tap("Settings")
        waitFor("Default accounts")
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Nothing to show for last month."))
        assertEquals(0, onAllNodes(hasText("Show last month's recap") and hasClickAction()).fetchSemanticsNodes().size)
    }

    @Test fun rentIsLeftOutAndCanBeChanged() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(Last.USUAL), tempSettings(recap = true))
        showApp(vm)
        assertOpens(expected(Last.USUAL))
        tap("Close recap")
        waitFor("Expenses")
        tap("Settings")
        waitFor("Default accounts")
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Recap on the 1st"))
        onNodeWithText("Rent").performClick()
        waitFor("The recap leaves this category out, so a month isn't judged by when the rent was paid.")
        // The last choice, below the categories.
        onNode(hasText("None") and hasClickAction()).performScrollTo().performClick()
        waitFor("None: rent counts too")
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Show last month's recap"))
        onNodeWithText("Show last month's recap").performSemanticsAction(SemanticsActions.OnClick)
        // Two rents of 700 € now count: 1.700 € against a usual 1.000 €.
        assertOpens(Recap.More(last, listOf("Casa", "Alimentari"), null, null, usualOf = 6))
        assertEquals(1, count("Counted: all your expenses. A usual month is the middle of 6 recent months."))
    }

    @Test fun pagesWithoutDataAreLeftOut() {
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            // No pay and no net worth points: the verdict, where it went, the spending and the extras.
            showApp(AppViewModel(ledger(Last.GOOD), tempSettings(recap = true)))
            assertOpens(expected(Last.GOOD))
            assertEquals("Page 1 of 4", page())
            val titles = listOf("$lastName is done", "Where it went", "Earned, spent, saved", "Net worth", "Also in $lastName")
            val seen = mutableListOf(titles.first())
            repeat(3) {
                next()
                seen += titles.drop(1).first { count(it) > 0 }
            }
            assertEquals(listOf("$lastName is done", "Where it went", "Earned, spent, saved", "Also in $lastName"), seen)
            assertEquals("Page 4 of 4", page())
        }
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            showApp(AppViewModel(ledger(Last.GOOD, income = true, points = true), tempSettings(recap = true)))
            assertOpens(expected(Last.GOOD))
            assertEquals("Page 1 of 5", page())
        }
    }

    @Test fun tapsOnTheSidesAndSwipesMoveBetweenPages() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        showApp(AppViewModel(ledger(Last.GOOD, income = true, points = true), tempSettings(recap = true)))
        assertOpens(expected(Last.GOOD))
        fun tapAt(x: Float) {
            onRoot().performTouchInput { click(percentOffset(x, 0.5f)) }
            waitForIdle()
        }
        tapAt(0.9f)
        assertEquals("Page 2 of 5", page())
        tapAt(0.9f)
        assertEquals("Page 3 of 5", page())
        tapAt(0.1f)
        assertEquals("Page 2 of 5", page())
        tapAt(0.5f)
        assertEquals("Page 2 of 5", page(), "a tap in the middle third does nothing")
        next()
        assertEquals("Page 3 of 5", page())
    }

    @Test fun withReduceMotionATapChangesThePageAtOnce() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        reduceMotionForTests = true
        showApp(AppViewModel(ledger(Last.GOOD), tempSettings(recap = true)))
        assertOpens(expected(Last.GOOD))
        mainClock.autoAdvance = false
        onRoot().performTouchInput { click(percentOffset(0.9f, 0.5f)) }
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        assertEquals("Page 2 of 4", page(), "two frames after the tap, the next page is there")
        mainClock.autoAdvance = true
    }

    @Test fun onANewMonthTheRecapOfTheMonthJustEndedOpens() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val ledger = ledger(Last.USUAL)
        runBlocking {
            val main = ledger.dao.accounts().first().id
            val ids = ledger.dao.categories().filter { it.kind == CategoryKind.EXPENSE }.associate { it.name to it.id }
            ledger.dao.insertTxns(usual(now, main, ids))
        }
        val vm = AppViewModel(ledger, tempSettings(recap = true))
        showApp(vm)
        assertOpens(expected(Last.USUAL))
        tap("Close recap")
        waitFor("Expenses")

        // As Home comes back on the 1st of next month.
        val next = now.plus(1, DateTimeUnit.MONTH)
        vm.newDay(next.firstDay)
        waitFor(verdictWords(Recap.Usual(now, listOf("Alimentari"), "Casa", null, usualOf = 6), false).lead)
        assertEquals(1, count("${monthName(now.month).replaceFirstChar(Char::uppercase)} is done"))
        assertEquals(Period.of(PeriodKind.MONTH, next.firstDay), vm.homePeriod.value)
    }

    /** A link at launch opens its screen, and the recap stays away, also back on Home, until the app comes back on its own. */
    @Test fun aLinkHoldsTheRecapUntilTheAppComesBackOnItsOwn() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(Last.GOOD), tempSettings(recap = true))
        val link = mutableStateOf<String?>("txn")
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP)) { TascaUi(vm, NoPlatform, link) }
        }
        waitFor("New transaction")
        repeat(10) {
            Thread.sleep(50)
            waitForIdle()
            assertFalse(open(), "the recap covers the keypad")
        }
        tap("Back")
        // Back on Home after the entry, it still doesn't open: that's not what the app was opened for.
        assertNoRecap()
        assertTrue(vm.recapHeld.value)
        // As the phone does when the app comes back from the background with nothing else asked for.
        vm.releaseRecap()
        assertOpens(expected(Last.GOOD))
    }

    /** iPhone's "Type an expense" and voice entry hold the recap while they cover Home, as a link does. */
    @Test fun aQuickAddOverHomeHoldsTheRecap() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(Last.GOOD), tempSettings(recap = true))
        vm.holdRecap()
        showApp(vm)
        assertNoRecap()
        vm.releaseRecap()
        assertOpens(expected(Last.GOOD))
    }

    /**
     * A screen test that fills the five weeks up to today, run on the 2nd of a month, finds Home as it left it: the
     * test settings start with the recap off. With it on, the same data would bring the recap up over Home.
     */
    @Test fun inTheFirstDaysOfAMonthScreenTestsFindHomeUncovered() {
        val second = now.firstDay.plus(1, DateTimeUnit.DAY)
        val ledger = inMemoryLedger().also { ledger ->
            runBlocking {
                ledger.ensureSeeded()
                val main = ledger.dao.accounts().first().id
                val food = ledger.dao.categories().first { it.kind == CategoryKind.EXPENSE && it.name == "Alimentari" }.id
                ledger.dao.insertTxns((0 until 35).map { d -> Txn(kind = TxnKind.EXPENSE, amountCents = 1_000, date = second.minus(d, DateTimeUnit.DAY), accountId = main, categoryId = food) })
            }
        }
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = AppViewModel(ledger, tempSettings())
            showApp(vm)
            waitFor("Expenses")
            vm.newDay(second)
            assertNoRecap()
            openTab("Stats")
            waitFor("This month")
        }
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            // The control: with the recap on, it covers Home.
            val vm = AppViewModel(ledger, tempSettings(recap = true))
            showApp(vm)
            vm.newDay(second)
            waitUntil(timeoutMillis = 10_000) { open() }
        }
    }

    /** A screen reader hears each page's number and title as it changes, and can go to the next and previous page. */
    @Test fun aScreenReaderHearsThePageAndCanMoveBetweenPages() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        showApp(AppViewModel(ledger(Last.GOOD), tempSettings(recap = true)))
        assertOpens(expected(Last.GOOD))
        assertEquals("Page 1 of 4, $lastName is done", progress())
        val bar = onNode(hasContentDescription("Page ", substring = true)).fetchSemanticsNode()
        assertEquals(LiveRegionMode.Polite, bar.config[SemanticsProperties.LiveRegion])
        fun action(label: String) {
            val pager = onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
            val actions = pager.fetchSemanticsNode().config[SemanticsActions.CustomActions]
            runOnUiThread { actions.single { it.label == label }.action() }
            waitForIdle()
        }
        val labels = { onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label } }
        assertEquals(listOf("Next page"), labels(), "no previous page on the first")
        action("Next page")
        assertEquals("Page 2 of 4, Where it went", progress())
        assertEquals(listOf("Next page", "Previous page"), labels())
        action("Previous page")
        assertEquals("Page 1 of 4, $lastName is done", progress())
    }

    @Test fun hiddenAmountsShowNoAmountOnAnyPage() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(Last.GOOD, income = true, points = true), tempSettings(recap = true))
        vm.setAmountsHidden(true)
        showApp(vm)
        assertOpens(expected(Last.GOOD), hidden = true)
        val anAmount = Regex("""\d[\d.]*(,\d{1,2})?[  ]€""")
        repeat(5) { i ->
            if (i > 0) next()
            val words = onAllNodes(SemanticsMatcher("any node") { true }, useUnmergedTree = true).fetchSemanticsNodes().flatMap { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            }
            for (word in words) {
                assertTrue(anAmount.find(word) == null, "page ${i + 1} shows an amount: $word")
                assertFalse(MASK in word, "page ${i + 1} masks an amount: $word")
            }
        }
    }

    @Test fun everyPageKeepsItsWordsWholeAtTwiceTheTextSize() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        showApp(AppViewModel(ledger(Last.GOOD, income = true, points = true), tempSettings(recap = true)), fontScale = 2f)
        waitFor(verdictWords(expected(Last.GOOD), false).lead)
        repeat(5) { i ->
            if (i > 0) next()
            assertEquals(emptyList(), brokenWords(), "page ${i + 1} at 200 %")
        }
    }

    /** A made-up good month with a cover only, shown when [shown] turns true. */
    private fun ComposeUiTest.bareRecap(celebrate: () -> Boolean, reduceMotion: Boolean, shown: () -> Boolean) = setContent {
        CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, 1f)) {
            TascaTheme(ThemeMode.LIGHT) {
                CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                    if (shown()) RecapScreen(MonthReview(last, listOf(RecapPage.Verdict(expected(Last.GOOD)))), celebrate, onClose = {})
                }
            }
        }
    }

    /** The recap's pictures the frame it first shows, 600 ms later and at rest; nothing moves at rest. */
    private fun ComposeUiTest.moments(celebrate: () -> Boolean, reduceMotion: Boolean = false, name: String? = null): Triple<List<Int>, List<Int>, List<Int>> {
        var shown by mutableStateOf(false)
        bareRecap(celebrate, reduceMotion) { shown }
        waitForIdle()
        mainClock.autoAdvance = false
        shown = true
        mainClock.advanceTimeByFrame()
        val first = pixels()
        mainClock.advanceTimeBy(600)
        val midway = pixels()
        if (name != null) png(name)
        mainClock.advanceTimeBy(2_500)
        val rest = pixels()
        mainClock.advanceTimeBy(2_000)
        assertEquals(rest, pixels(), "nothing moves at rest")
        return Triple(first, midway, rest)
    }

    @Test fun confettiPlaysOnceAndNotWithReduceMotion() {
        runDesktopComposeUiTest(600, 900) {
            val (_, midway, rest) = moments(celebrate = { true }, name = "recap-confetti-midway")
            assertNotEquals(rest, midway, "600 ms in, the confetti falls")
        }
        runDesktopComposeUiTest(600, 900) {
            val (first, midway, rest) = moments(celebrate = { false })
            assertEquals(rest, first, "a month already celebrated throws no confetti")
            assertEquals(rest, midway, "a month already celebrated throws no confetti")
        }
        runDesktopComposeUiTest(600, 900) {
            var asked = 0
            val (first, midway, rest) = moments(celebrate = { asked++; true }, reduceMotion = true)
            assertEquals(rest, first, "no confetti while the phone reduces motion")
            assertEquals(rest, midway, "no confetti while the phone reduces motion")
            assertEquals(1, asked, "with reduced motion the moment is spent too")
        }
    }

    @Test fun celebrateIsTrueOnceAcrossRestarts() {
        val ledger = ledger(Last.GOOD)
        val settings = tempSettings(recap = true)
        val vm = AppViewModel(ledger, settings)
        assertTrue(vm.celebrate(last))
        assertFalse(vm.celebrate(last))
        val deadline = System.currentTimeMillis() + 10_000
        while (runBlocking { settings.current() }.recapCelebrated != last && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertFalse(AppViewModel(ledger, settings).celebrate(last), "after a restart")
        assertTrue(AppViewModel(ledger, settings).celebrate(now), "another month")
    }

    /** A page's picture: its theme, Hide amounts, text size and phone width in dp. */
    private data class Shot(val mode: ThemeMode, val hidden: Boolean = false, val scale: Float = 1f, val width: Int = 411)

    /** Every page, light and dark, with Hide amounts on, at 200 % and on a 360 dp phone; each other verdict's cover; then Settings › Month recap. */
    @Test fun pictures() {
        if (shots == null) return
        for ((mode, hidden, scale, width) in listOf(
            Shot(ThemeMode.LIGHT), Shot(ThemeMode.DARK), Shot(ThemeMode.LIGHT, hidden = true), Shot(ThemeMode.DARK, hidden = true),
            Shot(ThemeMode.LIGHT, scale = 2f), Shot(ThemeMode.LIGHT, width = 360),
        )) runDesktopComposeUiTest((width * PX_PER_DP).toInt(), (width * 914 / 411 * PX_PER_DP).toInt()) {
            val vm = AppViewModel(ledger(Last.GOOD, income = true, points = true), tempSettings(recap = true))
            vm.setTheme(mode)
            vm.setAmountsHidden(hidden)
            showApp(vm, scale)
            waitFor(verdictWords(expected(Last.GOOD), hidden).lead)
            // Past the confetti.
            mainClock.advanceTimeBy(3_000)
            val variant = listOfNotNull(mode.name.lowercase(), "hidden".takeIf { hidden }, "200".takeIf { scale != 1f }, "360".takeIf { width == 360 }).joinToString("-")
            repeat(5) { i ->
                if (i > 0) next()
                png("recap-page-${i + 1}-$variant")
            }
        }
        for (variant in listOf(Last.USUAL, Last.MORE, Last.THIN, Last.SHORT)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            showApp(AppViewModel(ledger(variant), tempSettings(recap = true)))
            waitFor(verdictWords(expected(variant), false).lead)
            png("recap-cover-${variant.name.lowercase()}")
        }
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = AppViewModel(ledger(Last.USUAL), tempSettings(recap = true))
            vm.setTheme(mode)
            vm.setMonthRecap(false)
            showApp(vm)
            waitFor("Expenses")
            tap("Settings")
            waitFor("Default accounts")
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Show last month's recap"))
            waitForIdle()
            png("settings-month-recap-${mode.name.lowercase()}")
        }
    }
}
