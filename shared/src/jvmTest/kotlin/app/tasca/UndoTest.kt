package app.tasca

import androidx.compose.material3.SnackbarDuration
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import app.tasca.data.CategoryKind
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.Message
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** "Deleted · Undo" stays about 4 seconds, long enough to tap Undo and no longer; only a message marked long stays 10. */
@OptIn(ExperimentalTestApi::class)
class UndoTest {
    @Test fun onlyAMessageMarkedLongStaysLong() {
        assertEquals(SnackbarDuration.Short, Message("Saved").duration)
        assertEquals(SnackbarDuration.Short, Message("Deleted", "Undo") {}.duration)
        assertEquals(SnackbarDuration.Long, Message("Imported", long = true).duration)
    }

    private fun shown(test: ComposeUiTest, text: String) = test.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** Home's list with one made-up expense, swiped away with the clock stopped: "Undo" is on screen when this returns. */
    private fun ComposeUiTest.swipeAway() {
        val ledger = inMemoryLedger()
        runBlocking {
            ledger.ensureSeeded()
            ledger.dao.upsertTxn(Txn(
                kind = TxnKind.EXPENSE, amountCents = 1_250, date = today(), accountId = ledger.dao.accounts().first().id, note = "Train",
                categoryId = ledger.dao.categories().first { it.kind == CategoryKind.EXPENSE }.id,
            ))
        }
        showApp(AppViewModel(ledger, tempSettings()))
        waitFor("Expenses")
        onNodeWithContentDescription("Transactions").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("Train", substring = true)
        mainClock.autoAdvance = false
        onNodeWithText("Train", substring = true).performTouchInput {
            down(center)
            moveBy(Offset(-60f, 0f))
            moveBy(Offset(-600f, 0f))
            up()
        }
        step { shown(this, "Undo") && !shown(this, "Train") }
    }

    /** The delete and what follows it run off the clock: steps frame by frame, a second of the clock at most, until [done]. */
    private fun ComposeUiTest.step(done: () -> Boolean) {
        repeat(60) {
            if (done()) return
            Thread.sleep(50)
            mainClock.advanceTimeByFrame()
        }
        assertTrue(done(), "still waiting after a second of the clock")
    }

    /** Lets [millis] pass on the test's clock and on the wall clock alike, whichever the snackbar counts on. */
    private fun ComposeUiTest.pass(millis: Long) = repeat((millis / 100).toInt()) {
        Thread.sleep(100)
        mainClock.advanceTimeBy(100)
    }

    @Test fun undoIsStillThereAfterTwoSecondsAndPutsTheRowBack() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        swipeAway()
        pass(2_000)
        assertTrue(shown(this, "Undo"), "two seconds on, Undo can still be tapped")
        onNodeWithText("Undo").performSemanticsAction(SemanticsActions.OnClick)
        step { shown(this, "Train") }
    }

    @Test fun deletedLeavesAfterAboutFourSeconds() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        swipeAway()
        pass(2_000)
        assertTrue(shown(this, "Undo"), "two seconds on, the line is still there")
        // It was 10 seconds: by 6 it is gone, and the row stays deleted.
        pass(4_000)
        assertTrue(!shown(this, "Undo") && !shown(this, "Deleted"), "six seconds on, the line is gone")
        assertTrue(!shown(this, "Train"))
    }
}
