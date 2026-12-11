package app.tasca

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.toSize
import app.tasca.data.TxnKind
import app.tasca.domain.Money
import app.tasca.ui.AppViewModel
import app.tasca.ui.reduceMotionForTests
import app.tasca.ui.screens.TxnDraft
import kotlinx.coroutines.runBlocking
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The amount being typed on the keypad, for a transaction and for a regular payment: it is never cut off, its cents
 * are smaller than its euros, it pops at each key and only then, and it shows while amounts are hidden elsewhere. The
 * keys hold their labels whole at any text size. PNGs at 100 % and 200 % text are written only with
 * -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class KeypadAmountTest {
    @AfterTest fun motionBack() { reduceMotionForTests = false }

    // A made-up amount long enough to need the whole line: eight nines.
    private val long = Money.format(9_999_999_900)

    private fun app(hidden: Boolean = false) = AppViewModel(inMemoryLedger().also { runBlocking { it.ensureSeeded() } }, tempSettings()).also {
        if (hidden) it.setAmountsHidden(true)
    }

    private fun ComposeUiTest.tap(text: String) = onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
    private fun ComposeUiTest.tapIcon(description: String) = onNodeWithContentDescription(description).performSemanticsAction(SemanticsActions.OnClick)

    private fun ComposeUiTest.openKeypad(vm: AppViewModel, fontScale: Float = 1f) {
        showApp(vm, fontScale)
        waitFor("Expenses")
        tapIcon("Add transaction")
        waitFor("New transaction")
    }

    private fun ComposeUiTest.openRegularPayment(vm: AppViewModel, fontScale: Float = 1f) {
        showApp(vm, fontScale)
        waitFor("Expenses")
        tapIcon("Plan")
        waitFor("Regular payments")
        onAllNodesWithText("Add").onFirst().performSemanticsAction(SemanticsActions.OnClick)
        waitFor("New regular payment")
    }

    private fun ComposeUiTest.typeEightNines() {
        repeat(8) { tap("9") }
        waitFor(long)
    }

    @Test fun aLongAmountIsNeverCutOffWhateverTheTextSize() {
        for (scale in listOf(1f, 1.3f, 1.5f, 1.8f, 2f)) {
            val at = (scale * 100).toInt()
            runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
                openKeypad(app(), scale)
                if (scale == 1f || scale == 2f) png("keypad-amount-empty-$at")
                typeEightNines()
                if (scale == 1f || scale == 2f) png("keypad-amount-long-$at")
                assertWhole(hasText(long), "a new transaction's amount at $at %")
            }
            runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
                openRegularPayment(app(), scale)
                typeEightNines()
                if (scale == 1f || scale == 2f) png("keypad-amount-regular-$at")
                assertWhole(hasText(long), "a regular payment's amount at $at %")
            }
        }
    }

    /**
     * Each key and Save hold their label whole, whatever the text size, on this phone and on a 360 × 640 dp one: at
     * large text they grow taller instead of cutting off the bottom of the label, and the keypad still fits on the
     * screen. At the usual size they keep their height.
     */
    @Test fun theKeysHoldTheirLabelsWholeAtAnyTextSize() {
        val labels = listOf("7", "8", "9", "÷", "4", "5", "6", "×", "1", "2", "3", "−", ",", "0", "+", "Save")
        for ((width, height) in listOf(PHONE_WIDTH to PHONE_HEIGHT, 720 to 1280)) for (scale in listOf(1f, 1.3f, 1.5f, 1.8f, 2f)) {
            runDesktopComposeUiTest(width, height) {
                val at = "${width / 2} dp at ${(scale * 100).toInt()} %"
                openKeypad(app(), scale)
                for (label in labels) assertWholeInItsKey(label, at)
                if (scale == 1f) {
                    // In px at 2 px a dp: 44 dp keys and a 48 dp Save, 6 dp apart.
                    assertEquals(2 * 44f, key("7").height, "a key's height, $at")
                    assertEquals(2 * (44f + 6), key("4").top - key("7").top, "from a row of keys to the next, $at")
                    assertEquals(2 * 48f, key("Save").height, "Save's height, $at")
                    assertEquals(2 * 6f, key("Save").top - key("0").bottom, "from the last keys to Save, $at")
                }
                if (scale == 1f || scale == 2f) png("keypad-keys-${width / 2}dp-${(scale * 100).toInt()}")
                // A transaction that repeats has a longer Save.
                tap("Monthly")
                waitFor("Save regular payment")
                assertWholeInItsKey("Save regular payment", at)
            }
        }
    }

    /** Where the key or button that shows [label] lies, even past the screen's edge. */
    private fun ComposeUiTest.key(label: String) = onNode(hasText(label) and hasClickAction()).fetchSemanticsNode().let { Rect(it.positionInRoot, it.size.toSize()) }

    /** [label] is drawn whole inside its key, and the key whole on the screen. */
    private fun ComposeUiTest.assertWholeInItsKey(label: String, at: String) {
        val text = onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
        val layout = text.textLayout()
        assertFalse(layout.didOverflowHeight, "the bottom of \"$label\" is cut off, $at")
        assertTrue(layout.multiParagraph.intrinsics.minIntrinsicWidth <= layout.size.width, "\"$label\" is cut at the side, $at")
        val drawn = Rect(text.positionInRoot, text.size.toSize())
        val key = key(label)
        assertTrue(drawn.left >= key.left && drawn.top >= key.top && drawn.right <= key.right && drawn.bottom <= key.bottom, "\"$label\" at $drawn leaves its key at $key, $at")
        val screen = onAllNodes(isRoot()).onLast().fetchSemanticsNode().size
        assertTrue(key.top >= 0 && key.bottom <= screen.height, "the key \"$label\" at $key leaves the ${screen.height} px screen, $at")
    }

    @Test fun theCentsAndTheCurrencySignAreSmallerThanTheEuros() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        openKeypad(app())
        tap("8")
        tap(",")
        tap("8")
        tap("8")
        val text = Money.format(888)
        waitFor(text)
        val layout = onNodeWithText(text).fetchSemanticsNode().textLayout()
        // The same digit, in figures of one width each: its width tells its size.
        val euros = layout.getBoundingBox(0).width
        val cents = layout.getBoundingBox(text.indexOf(',') + 1).width
        assertEquals(0.6f, cents / euros, 0.05f, "the cents' size beside the euros'")
        assertEquals(1, layout.lineCount)
        png("keypad-amount-cents")
    }

    /** The picture of the amount [text] alone, with a margin for what a pop adds around it. */
    private fun ComposeUiTest.amountPixels(text: String): List<Int> {
        val box = onNodeWithText(text).fetchSemanticsNode().boundsInRoot
        val image = onAllNodes(isRoot()).onLast().captureToImage().toAwtImage()
        val left = (box.left.roundToInt() - 30).coerceAtLeast(0)
        val top = (box.top.roundToInt() - 10).coerceAtLeast(0)
        val width = (box.width.roundToInt() + 60).coerceAtMost(image.width - left)
        val height = (box.height.roundToInt() + 20).coerceAtMost(image.height - top)
        return image.getRGB(left, top, width, height, null, 0, width).toList()
    }

    /** Taps [key] with the clock stopped and returns the amount [after] it one frame into the change and at rest. */
    private fun ComposeUiTest.pressStopped(key: () -> Unit, after: String): Pair<List<Int>, List<Int>> {
        waitForIdle()
        mainClock.autoAdvance = false
        key()
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        assertTrue(onAllNodesWithText(after).fetchSemanticsNodes().isNotEmpty(), "the amount is $after at once")
        val popping = amountPixels(after)
        mainClock.advanceTimeBy(2_000)
        val rest = amountPixels(after)
        mainClock.advanceTimeBy(2_000)
        assertEquals(rest, amountPixels(after), "nothing moves at rest")
        mainClock.autoAdvance = true
        return popping to rest
    }

    @Test fun eachKeyPopsTheAmountAndBackspaceDoesToo() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        openKeypad(app())
        tap("1")
        val (popping, rest) = pressStopped({ tap("2") }, Money.format(1_200))
        assertNotEquals(rest, popping, "a frame after the key, the amount is still springing back")
        val (erasing, erased) = pressStopped({ tapIcon("Backspace") }, Money.format(100))
        assertNotEquals(erased, erasing, "backspace pops too")
    }

    @Test fun nothingPopsWhileMotionIsReduced() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        reduceMotionForTests = true
        openKeypad(app())
        tap("1")
        val (popping, rest) = pressStopped({ tap("2") }, Money.format(1_200))
        assertEquals(rest, popping)
    }

    @Test fun onlyKeysCountAsKeys() {
        val draft = TxnDraft(TxnKind.EXPENSE)
        draft.expr = "12,50"
        assertEquals(0, draft.keys, "an amount filled in, as when a transaction opens, is not a key")
        draft.keyPressed(erasing = false)
        draft.keyPressed(erasing = true)
        assertEquals(2, draft.keys)
        assertTrue(draft.erasing)
    }

    @Test fun theTypedAmountShowsWhileAmountsAreHidden() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        openKeypad(app(hidden = true))
        tap("1")
        tap("2")
        waitFor(Money.format(1_200))
        assertTrue(onAllNodesWithText("Amount hidden").fetchSemanticsNodes().isEmpty(), "nothing on the keypad is masked")
    }
}
