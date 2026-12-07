package app.tasca

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import app.tasca.data.CategoryKind
import app.tasca.data.Ledger
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What the app asks the phone to vibrate, kept by a [RecordedHaptics] in place of the phone: keys, Save, choices and
 * the swipe that deletes, and nothing at all once Settings › Vibration is off.
 */
@OptIn(ExperimentalTestApi::class)
class HapticsTest {
    /** The vibrations this app chooses; a Material component may add its own. */
    private val ours = setOf(
        HapticFeedbackType.KeyboardTap, HapticFeedbackType.Confirm, HapticFeedbackType.Reject,
        HapticFeedbackType.SegmentTick, HapticFeedbackType.GestureThresholdActivate,
    )
    private val RecordedHaptics.chosen get() = felt.filter { it in ours }

    // Made-up amounts: one expense and one income today.
    private fun ledger(): Ledger = inMemoryLedger().also { ledger ->
        runBlocking {
            ledger.ensureSeeded()
            val main = ledger.dao.accounts().first().id
            val categories = ledger.dao.categories()
            ledger.dao.insertTxns(listOf(
                Txn(kind = TxnKind.EXPENSE, amountCents = 1_250, date = today(), accountId = main, note = "Train",
                    categoryId = categories.first { it.kind == CategoryKind.EXPENSE && it.name == "Viaggi" }.id),
                Txn(kind = TxnKind.INCOME, amountCents = 90_000, date = today(), accountId = main, note = "Pay",
                    categoryId = categories.first { it.kind == CategoryKind.INCOME }.id),
            ))
        }
    }

    private fun ComposeUiTest.app(haptics: RecordedHaptics, vibration: Boolean = true): AppViewModel {
        val vm = AppViewModel(ledger(), tempSettings())
        if (!vibration) vm.setVibration(false)
        showApp(vm, haptics = haptics)
        waitFor("Expenses")
        return vm
    }

    private fun ComposeUiTest.tap(text: String) = onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
    private fun ComposeUiTest.tapIcon(description: String) = onNodeWithContentDescription(description).performSemanticsAction(SemanticsActions.OnClick)

    /** Opens the keypad, types 12 and taps Save twice: once with no category, once with one. */
    private fun ComposeUiTest.saveTwelve() {
        tapIcon("Add transaction")
        waitFor("New transaction")
        tap("1")
        tap("2")
        tap("Save")
        waitFor("Pick a category")
        // The guess may offer the category as a chip above the grid: either picks it.
        onAllNodesWithText("Viaggi").onFirst().performScrollTo().performClick()
        tap("Save")
        waitFor("Expenses")
    }

    @Test fun keysTapASaveWithNoCategoryIsRefusedAndAGoodOneConfirmed() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val haptics = RecordedHaptics()
        app(haptics)
        saveTwelve()
        assertEquals(
            listOf(HapticFeedbackType.KeyboardTap, HapticFeedbackType.KeyboardTap, HapticFeedbackType.Reject, HapticFeedbackType.Confirm),
            haptics.chosen,
        )
    }

    @Test fun aChoiceTicksOnlyWhenItChanges() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val haptics = RecordedHaptics()
        app(haptics)
        tap("Income")
        waitForIdle()
        assertEquals(listOf(HapticFeedbackType.SegmentTick), haptics.chosen, "Expenses to Income")
        tap("Income")
        waitForIdle()
        assertEquals(listOf(HapticFeedbackType.SegmentTick), haptics.chosen, "Income again changes nothing")
        tapIcon("Previous")
        waitForIdle()
        assertEquals(2, haptics.chosen.size, "the month before")
        openTab("Stats")
        waitFor("This month")
        tap("1Y")
        waitForIdle()
        assertEquals(3, haptics.chosen.size, "6M to 1Y")
        tap("1Y")
        waitForIdle()
        assertEquals(List(3) { HapticFeedbackType.SegmentTick }, haptics.chosen, "1Y again changes nothing")
    }

    @Test fun nothingVibratesWhileVibrationIsOff() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val haptics = RecordedHaptics()
        app(haptics, vibration = false)
        saveTwelve()
        tap("Income")
        waitForIdle()
        assertEquals(emptyList(), haptics.chosen)
    }

    @Test fun theSettingsSwitchTurnsVibrationOffAndOn() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = app(RecordedHaptics())
        tapIcon("Settings")
        waitFor("Appearance")
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Vibration"))
        val name = onNodeWithText("Vibration").fetchSemanticsNode().boundsInRoot.center.y
        // The switch on the Vibration row: the one whose middle is nearest the row's name.
        val switches = onAllNodes(isToggleable())
        val switch = switches[switches.fetchSemanticsNodes().withIndex().minBy { abs(it.value.boundsInRoot.center.y - name) }.index]
        switch.assertIsOn().performSemanticsAction(SemanticsActions.OnClick)
        waitUntil(timeoutMillis = 5_000) { !vm.vibration.value }
        switch.assertIsOff().performSemanticsAction(SemanticsActions.OnClick)
        waitUntil(timeoutMillis = 5_000) { vm.vibration.value }
    }

    @Test fun aSwipeVibratesOnceAtThePointWhereItDeletes() {
        for (vibration in listOf(true, false)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val haptics = RecordedHaptics()
            app(haptics, vibration)
            tapIcon("Transactions")
            waitFor("Train", substring = true)
            val before = haptics.chosen.size
            onNodeWithText("Train", substring = true).performTouchInput {
                down(center)
                moveBy(Offset(-60f, 0f))
            }
            waitForIdle()
            assertEquals(before, haptics.chosen.size, "a short swipe is silent")
            onNodeWithText("Train", substring = true).performTouchInput {
                moveBy(Offset(-600f, 0f))
                up()
            }
            waitFor("Undo")
            assertEquals(if (vibration) listOf(HapticFeedbackType.GestureThresholdActivate) else emptyList(), haptics.chosen.drop(before))
        }
    }
}
