package app.tasca

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import app.tasca.ui.AppViewModel
import app.tasca.ui.INVESTMENTS_ROUTE
import app.tasca.ui.TascaUi
import app.tasca.ui.reduceMotionForTests
import kotlinx.coroutines.runBlocking
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The selected tab's pill slides to a newly picked tab, and that tab's screen comes in from the side its tab is on.
 * Any other screen only fades in, as before, and nothing slides while the phone reduces motion. Each case stops the
 * clock part of the way. PNGs are written only with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class TabSlideTest {
    @AfterTest fun motionBack() { reduceMotionForTests = false }

    private fun app() = AppViewModel(inMemoryLedger().also { runBlocking { it.ensureSeeded() } }, tempSettings())

    private fun ComposeUiTest.start() {
        showApp(app())
        waitFor("Expenses")
        waitForIdle()
    }

    /** The bar's own area: from the first tab to the last. The screens behind the bar don't show through it. */
    private fun ComposeUiTest.bar(): List<Int> {
        val tabs = onAllNodes(isBarTab).fetchSemanticsNodes().map { it.boundsInRoot }
        val area = tabs.reduce { a, b -> Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
        val image = onAllNodes(isRoot()).onLast().captureToImage().toAwtImage()
        val width = area.width.roundToInt()
        return image.getRGB(area.left.roundToInt(), area.top.roundToInt(), width, area.height.roundToInt(), null, 0, width).toList()
    }

    /** Navigation starts a screen off the test's clock: steps frame by frame, half a second of the clock at most, until [text] is there. */
    private fun ComposeUiTest.stepUntilShown(text: String) {
        repeat(30) {
            if (onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()) return
            Thread.sleep(30)
            mainClock.advanceTimeByFrame()
        }
        assertTrue(onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty(), "$text never came")
    }

    private fun ComposeUiTest.left(text: String) = onNodeWithText(text).fetchSemanticsNode().boundsInRoot.left

    @Test fun thePillSlidesToThePickedTab() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        start()
        val onHome = bar()
        mainClock.autoAdvance = false
        openTab("Stats")
        stepUntilShown("This month")
        mainClock.advanceTimeBy(80)
        val partWay = bar()
        png("tab-slide-part-way")
        mainClock.advanceTimeBy(2_000)
        val onStats = bar()
        assertNotEquals(onStats, partWay, "part of the way, the pill is not on Stats yet")
        assertNotEquals(onHome, onStats)
        mainClock.advanceTimeBy(2_000)
        assertEquals(onStats, bar(), "nothing moves at rest")

        // The same bar as when the app is simply shown on Stats and left alone.
        mainClock.autoAdvance = true
        openTab("Home")
        waitFor("Expenses")
        waitForIdle()
        assertEquals(onHome, bar(), "back on Home the bar is as it was")
    }

    @Test fun aTabsScreenComesInFromItsTabsSide() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        start()
        mainClock.autoAdvance = false
        openTab("Stats")
        stepUntilShown("This month")
        val entering = left("This month")
        mainClock.advanceTimeBy(2_000)
        val resting = left("This month")
        assertTrue(entering > resting, "Stats is right of Home, so it comes from the right: $entering against $resting")

        val home = "Expenses"
        openTab("Home")
        stepUntilShown(home)
        val back = left(home)
        mainClock.advanceTimeBy(2_000)
        assertTrue(back < left(home), "Home is left of Stats, so it comes from the left")
    }

    @Test fun aScreenThatIsNotATabOnlyFadesIn() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        start()
        mainClock.autoAdvance = false
        onNodeWithContentDescription("Settings").performSemanticsAction(SemanticsActions.OnClick)
        stepUntilShown("Default accounts")
        val entering = left("Default accounts")
        mainClock.advanceTimeBy(2_000)
        assertEquals(left("Default accounts"), entering)
    }

    @Test fun nothingSlidesWhileMotionIsReduced() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        reduceMotionForTests = true
        start()
        mainClock.autoAdvance = false
        openTab("Stats")
        stepUntilShown("This month")
        mainClock.advanceTimeByFrame()
        val atOnce = bar()
        val entering = left("This month")
        mainClock.advanceTimeBy(2_000)
        assertEquals(bar(), atOnce, "the pill is on Stats at once")
        assertEquals(left("This month"), entering, "and its screen is in place at once")
    }

    private fun ComposeUiTest.selected(tab: String) =
        onAllNodes(hasText(tab) and isTab).fetchSemanticsNodes().any { it.config.getOrNull(SemanticsProperties.Selected) == true }

    @Test fun aLinkToATabLandsThereAtOnceWithoutASlide() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP)) { TascaUi(app(), NoPlatform, mutableStateOf(INVESTMENTS_ROUTE)) }
        }
        // The link is followed off the test's clock: steps frame by frame until its tab is the selected one.
        repeat(120) {
            if (selected("Investments")) return@repeat
            Thread.sleep(30)
            mainClock.advanceTimeByFrame()
        }
        assertTrue(selected("Investments"), "the link never landed")
        mainClock.advanceTimeByFrame()
        val landing = bar()
        mainClock.advanceTimeBy(2_000)
        assertEquals(bar(), landing, "the pill is on Investments from the frame the tab is selected in")

        // A tap after the link slides again.
        openTab("Home")
        stepUntilShown("Expenses")
        mainClock.advanceTimeBy(80)
        val partWay = bar()
        mainClock.advanceTimeBy(2_000)
        assertNotEquals(bar(), partWay, "the next tap slides the pill as usual")
    }
}
