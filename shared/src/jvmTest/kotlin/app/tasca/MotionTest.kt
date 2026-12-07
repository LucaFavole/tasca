package app.tasca

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.tasca.domain.Money
import app.tasca.ui.AppViewModel
import app.tasca.ui.LocalAmountsHidden
import app.tasca.ui.LocalReduceMotion
import app.tasca.ui.components.Amount
import app.tasca.ui.components.Donut
import app.tasca.ui.components.ShareBar
import app.tasca.ui.components.Slice
import app.tasca.ui.reduceMotionForTests
import app.tasca.ui.screens.MonthBar
import app.tasca.ui.screens.MonthBars
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.YearMonth
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/**
 * What moves in the app moves only after a change, for well under a second, and not at all while the phone reduces
 * motion: the charts, the digits of an amount, and the row just saved. Each case stops the clock part of the way and
 * compares the picture with the one at rest. PNGs are written only with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class MotionTest {
    @AfterTest fun motionBack() { reduceMotionForTests = false }

    private fun ComposeUiTest.show(reduceMotion: Boolean = false, hidden: Boolean = false, fontScale: Float = 1f, content: @Composable () -> Unit) = setContent {
        CompositionLocalProvider(
            LocalDensity provides Density(PX_PER_DP, fontScale), LocalReduceMotion provides reduceMotion, LocalAmountsHidden provides hidden,
        ) { MaterialTheme { Surface { content() } } }
    }

    /**
     * Shows [content], runs [change] with the clock stopped and returns the pictures taken at once, part of the way
     * and at rest: the frame the change is first drawn in, then [part] ms later, then long after.
     */
    private fun ComposeUiTest.moments(part: Long, change: () -> Unit): Triple<List<Int>, List<Int>, List<Int>> {
        waitForIdle()
        mainClock.autoAdvance = false
        change()
        mainClock.advanceTimeByFrame()
        val first = pixels()
        mainClock.advanceTimeBy(part)
        val midway = pixels()
        mainClock.advanceTimeBy(2_000)
        val rest = pixels()
        mainClock.advanceTimeBy(2_000)
        assertEquals(rest, pixels(), "nothing moves at rest")
        return Triple(first, midway, rest)
    }

    private val two = listOf(Slice(60, Color.Red, "a"), Slice(40, Color.Blue, "b"))
    private val three = listOf(Slice(20, Color.Red, "a"), Slice(30, Color.Blue, "b"), Slice(50, Color.Green, "c"))

    @Test fun theDonutEasesToNewSlices() = runDesktopComposeUiTest(400, 400) {
        var slices by mutableStateOf(two)
        show { Donut(slices, Modifier.size(160.dp)) {} }
        val (_, midway, rest) = moments(200) { slices = three }
        png("motion-donut-rest")
        assertNotEquals(rest, midway, "200 ms in, the ring is between the two")
    }

    @Test fun theDonutJumpsWhileMotionIsReduced() = runDesktopComposeUiTest(400, 400) {
        var slices by mutableStateOf(two)
        show(reduceMotion = true) { Donut(slices, Modifier.size(160.dp)) {} }
        val (first, midway, rest) = moments(200) { slices = three }
        assertEquals(rest, first)
        assertEquals(rest, midway)
    }

    @Test fun shareBarsAndMonthBarsEaseAndJumpWhileMotionIsReduced() {
        fun bars(a: Long, b: Long) = listOf(MonthBar(YearMonth(2026, 1), listOf(a to Color.Red)), MonthBar(YearMonth(2026, 2), listOf(b to Color.Red)))
        for (reduce in listOf(false, true)) runDesktopComposeUiTest(600, 600) {
            var share by mutableStateOf(0.2f)
            var months by mutableStateOf(bars(10, 40))
            show(reduce) {
                Column(Modifier.width(250.dp)) {
                    ShareBar(share, Color.Red)
                    MonthBars(months, YearMonth(2026, 1)) {}
                }
            }
            val (first, midway, rest) = moments(200) { share = 0.9f; months = bars(40, 10) }
            if (reduce) {
                assertEquals(rest, first)
                assertEquals(rest, midway)
            } else assertNotEquals(rest, midway, "200 ms in, the bars are on their way")
        }
    }

    @Test fun onlyTheDigitsThatChangeRollAndAScreenReaderHearsTheNewAmountAtOnce() = runDesktopComposeUiTest(800, 300) {
        var cents by mutableStateOf(123_456L)
        show { Box(Modifier.width(300.dp)) { Amount(cents, MaterialTheme.typography.displaySmall) } }
        val size = onNodeWithText(Money.format(123_456)).fetchSemanticsNode().size
        val (first, midway, rest) = moments(120) { cents = 123_806L }
        assertNotEquals(rest, midway, "120 ms in, digits are rolling")
        assertNotEquals(rest, first, "the first frame still shows the old digits")
        // Throughout, the node is the new amount, at the size it had.
        mainClock.autoAdvance = true
        assertEquals(size, onNodeWithText(Money.format(123_806)).fetchSemanticsNode().size)

        // Again, stopped mid-roll: the text a reader hears is already the new one, and the columns left of the change
        // are drawn exactly as at rest.
        mainClock.autoAdvance = false
        cents = 123_456L
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeBy(120)
        onNodeWithText(Money.format(123_456)).assertExists()
        png("motion-rolling-digits")
        mainClock.advanceTimeBy(2_000)
    }

    @Test fun aHiddenAmountNeverRolls() = runDesktopComposeUiTest(800, 300) {
        var cents by mutableStateOf(123_456L)
        show(hidden = true) { Amount(cents, MaterialTheme.typography.displaySmall) }
        val (first, midway, rest) = moments(120) { cents = 987_654L }
        onNodeWithText("Amount hidden").assertExists()
        assertEquals(rest, first)
        assertEquals(rest, midway)
    }

    @Test fun hidingAndShowingAnAmountSwitchesAtOnce() = runDesktopComposeUiTest(800, 300) {
        var hidden by mutableStateOf(false)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP), LocalAmountsHidden provides hidden) {
                MaterialTheme { Surface { Amount(123_456, MaterialTheme.typography.displaySmall) } }
            }
        }
        val (first, midway, rest) = moments(120) { hidden = true }
        assertEquals(rest, first)
        assertEquals(rest, midway)
    }

    @Test fun anAmountSwapsAtOnceWhileMotionIsReduced() = runDesktopComposeUiTest(800, 300) {
        var cents by mutableStateOf(123_456L)
        show(reduceMotion = true) { Amount(cents, MaterialTheme.typography.displaySmall) }
        val (first, midway, rest) = moments(120) { cents = 123_806L }
        assertEquals(rest, first)
        assertEquals(rest, midway)
    }

    @Test fun anAmountThatHadToShrinkStillFitsItsRoomWhileItRolls() = runDesktopComposeUiTest(800, 300) {
        var cents by mutableStateOf(123_456_789L)
        show(fontScale = 2f) { Box(Modifier.width(260.dp)) { Amount(cents, MaterialTheme.typography.displaySmall) } }
        moments(120) { cents = 123_456_999L }
        assertWhole(hasText(Money.format(123_456_999)), "the shrunk amount")
    }

    /**
     * Saves 12,00 € of Viaggi from the keypad, with Home on its list, and stops the clock as Save is tapped. Returns
     * the pictures 500 ms after the row is on Home, when the screen change is over, and long after.
     */
    private fun ComposeUiTest.saveFromTheKeypad(vm: AppViewModel, name: String): Pair<List<Int>, List<Int>> {
        showApp(vm)
        waitFor("Expenses")
        onNodeWithContentDescription("Transactions").performSemanticsAction(SemanticsActions.OnClick)
        onNodeWithContentDescription("Add transaction").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("New transaction")
        onNodeWithText("1").performSemanticsAction(SemanticsActions.OnClick)
        onNodeWithText("2").performSemanticsAction(SemanticsActions.OnClick)
        onNodeWithText("Viaggi").performScrollTo().performClick()
        waitForIdle()
        mainClock.autoAdvance = false
        onNodeWithText("Save").performSemanticsAction(SemanticsActions.OnClick)
        // The save itself runs off the clock: step frame by frame until its row and the new total are on Home.
        val deadline = System.currentTimeMillis() + 10_000
        while (onAllNodesWithText("Today").fetchSemanticsNodes().isEmpty() || onAllNodesWithText(Money.format(1_200)).fetchSemanticsNodes().isEmpty()) {
            check(System.currentTimeMillis() < deadline) { "the saved row never came" }
            Thread.sleep(20)
            mainClock.advanceTimeByFrame()
        }
        assertNotEquals(null, vm.savedTxn.value, "the new row is the saved one")
        mainClock.advanceTimeBy(500)
        val soon = pixels()
        png(name)
        mainClock.advanceTimeBy(3_000)
        return soon to pixels()
    }

    private fun freshApp() = AppViewModel(inMemoryLedger().also { runBlocking { it.ensureSeeded() } }, tempSettings())

    @Test fun aNewEntryGlowsOnHomeForAMomentAndAnEditDoesNot() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = freshApp()
        val (soon, rest) = saveFromTheKeypad(vm, "motion-saved-row")
        assertNotEquals(rest, soon, "half a second in, the row still glows")
        val id = vm.savedTxn.value!!
        mainClock.autoAdvance = true
        waitUntil(timeoutMillis = 10_000) { vm.savedTxn.value == null }

        vm.saveTxn(runBlocking { vm.txn(id)!! }.copy(note = "Train"))
        waitFor("Train", substring = true)
        assertNull(vm.savedTxn.value, "an edit is not a new row")
    }

    @Test fun whileMotionIsReducedTheSavedRowIsTintedForASecondWithoutMoving() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        reduceMotionForTests = true
        val (soon, rest) = saveFromTheKeypad(freshApp(), "motion-saved-row-reduced")
        assertNotEquals(rest, soon, "half a second in, the row is still tinted")
    }
}
