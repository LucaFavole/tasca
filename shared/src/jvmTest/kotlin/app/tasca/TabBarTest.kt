package app.tasca

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import app.tasca.data.CategoryKind
import app.tasca.data.Holding
import app.tasca.data.Ledger
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.HomeView
import app.tasca.ui.TascaUi
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The tab bar floats on a pill clear of the screen's edges, every tab's label stays whole, and neither Home's add button
 * nor the end of a list is ever under it. The whole app is rendered on the desktop JVM, which has no system bars: the
 * Android tests check the bar against the phone's navigation bar. PNGs are written only with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class TabBarTest {
    private val dp = 2f
    // A 320 dp phone, in pixels at Density(2f) as for PHONE_WIDTH.
    private val narrowPhone = 640
    private val labels = listOf("Home", "Accounts", "Stats", "Investments")

    private fun ledger(): Ledger = inMemoryLedger { url, _ -> body(chartJson(url.substringAfter("/chart/").substringBefore("?"), 110.0)) }.also { ledger ->
        runBlocking {
            ledger.ensureSeeded()
            val main = ledger.dao.accounts().first().id
            val categories = ledger.dao.categories().filter { it.kind == CategoryKind.EXPENSE }
            // More transactions and holdings than one screen shows, so that both lists scroll behind the bar.
            repeat(30) { i ->
                val category = categories[i % categories.size]
                ledger.dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = 1_000L + i * 250, date = today(), accountId = main, categoryId = category.id, note = "Row ${i + 1}"))
            }
            repeat(10) { i ->
                ledger.dao.upsertHolding(Holding(accountId = main, symbol = "FUND${i + 1}.TEST", name = "Fund ${i + 1}", quantity = 10.0, investedCents = 100_000))
            }
        }
    }

    /** The whole app on Home, showing its transactions. */
    private fun ComposeUiTest.app(mode: ThemeMode = ThemeMode.LIGHT, fontScale: Float = 1f) {
        val vm = AppViewModel(ledger(), tempSettings()).apply {
            setTheme(mode)
            setColors(ColorTheme.VIOLET)
            homeView.value = HomeView.TRANSACTIONS
        }
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(dp, fontScale)) { TascaUi(vm, NoPlatform, mutableStateOf(null)) }
        }
        waitFor("Row ", substring = true)
    }

    private val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    private fun ComposeUiTest.tabs() = onAllNodes(isTab).fetchSemanticsNodes()

    /** Taps the tab: performClick taps from the test's thread, where Navigation can't start the tab's screen. */
    private fun ComposeUiTest.openTab(label: String) = onNode(hasText(label) and isTab).performSemanticsAction(SemanticsActions.OnClick)

    private fun ComposeUiTest.screen() = onAllNodes(isRoot()).fetchSemanticsNodes().first().boundsInRoot

    /** The screen's list: its tallest vertical scroller. */
    private fun ComposeUiTest.list() =
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).fetchSemanticsNodes().maxBy { it.size.height }

    private fun ComposeUiTest.scrollList(by: Float) {
        val id = list().id
        onNode(SemanticsMatcher("the screen's list") { it.id == id }).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, by) }
        waitForIdle()
    }

    private fun ComposeUiTest.listAtItsEnd(): SemanticsNode {
        scrollList(100_000f)
        val list = list()
        val range = list.config[SemanticsProperties.VerticalScrollAxisRange]
        assertEquals(range.maxValue(), range.value(), "the list didn't reach its end")
        return list
    }

    /** The bottom of the list's lowest row on screen; rows it keeps off screen, ready for reuse, are not placed. */
    private fun SemanticsNode.lowestRow() = children.filter { it.layoutInfo.isPlaced }.maxOf { it.boundsInRoot.bottom }

    @Test fun theTabsFloatClearOfTheScreensSidesAndFoot() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        app()
        val tabs = tabs()
        assertEquals(labels, tabs.map { it.config[SemanticsProperties.Text].single().text })
        val screen = screen()
        val margin = 16 * dp
        assertTrue(tabs.first().boundsInRoot.left >= screen.left + margin, "the tabs reach the left side")
        assertTrue(tabs.last().boundsInRoot.right <= screen.right - margin, "the tabs reach the right side")
        assertTrue(tabs.all { it.boundsInRoot.bottom <= screen.bottom - margin }, "the tabs reach the foot of the screen")
    }

    /** With Investments selected, as its label is the one that shrinks the most. */
    @Test fun everyLabelStaysWholeAndEveryTabAsTallAtLargeTextAndOnANarrowScreen() {
        for ((width, scale) in listOf(PHONE_WIDTH to 1f, PHONE_WIDTH to 2f, narrowPhone to 1f, narrowPhone to 2f)) runDesktopComposeUiTest(width, PHONE_HEIGHT) {
            app(fontScale = scale)
            openTab("Investments")
            waitFor("Value now")
            val where = "at ${width / dp} dp, text at ${(scale * 100).toInt()} %"
            for (label in labels) assertWhole(hasText(label) and hasAnyAncestor(isTab), "$label $where")
            val heights = tabs().map { it.size.height }
            assertEquals(1, heights.distinct().size, "the tabs are $heights px tall $where")
        }
    }

    @Test fun homesAddButtonAndTheEndOfEveryListStayAboveTheBar() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        app()
        val barTop = tabs().minOf { it.boundsInRoot.top }
        assertTrue(list().lowestRow() > barTop, "Home's rows stop at the bar instead of going on behind it")
        val add = onNodeWithContentDescription("Add transaction").fetchSemanticsNode().boundsInRoot
        assertTrue(add.bottom <= barTop, "the add button reaches ${add.bottom}, under the tabs' top at $barTop")
        listAtItsEnd().lowestRow().let { assertTrue(it <= barTop, "Home's last row reaches $it, under the tabs' top at $barTop") }

        openTab("Investments")
        waitFor("Value now")
        listAtItsEnd().lowestRow().let { assertTrue(it <= barTop, "Investments' last row reaches $it, under the tabs' top at $barTop") }
    }

    /**
     * Home, with rows behind the bar, and Investments scrolled down, both light and dark; Investments at 200 % text and
     * at 320 dp, where its label shrinks.
     */
    @Test fun picturesOfTheBar() {
        if (shots == null) return
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val name = mode.name.lowercase()
            app(mode)
            png("tab-bar-home-$name")
            openTab("Investments")
            waitFor("Value now")
            scrollList(300 * dp)
            png("tab-bar-investments-$name")
        }
        for ((width, name) in listOf(PHONE_WIDTH to "text-200", narrowPhone to "320dp")) runDesktopComposeUiTest(width, PHONE_HEIGHT) {
            app(fontScale = if (width == PHONE_WIDTH) 2f else 1f)
            openTab("Investments")
            waitFor("Value now")
            png("tab-bar-investments-$name")
        }
    }
}
