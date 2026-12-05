package app.tasca

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import app.tasca.data.Ledger
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import kotlin.test.Test

/**
 * The keypad suggests categories from a made-up history, pre-selects one only for a note it has seen, keeps that guess
 * while the note grows, and never replaces a category picked by hand.
 */
@OptIn(ExperimentalTestApi::class)
class CategoryChipsTest {
    private fun ledger(): Ledger = inMemoryLedger().also { ledger ->
        runBlocking {
            ledger.ensureSeeded()
            val main = ledger.dao.accounts().first().id
            val cats = ledger.dao.categories().associateBy { it.name }
            val notes = listOf("Esselunga" to "Alimentari", "benzina" to "Trasporti", "cappuccino" to "Caffè")
            ledger.dao.insertTxns((0 until 36).map { i ->
                val (note, cat) = notes[i % 3]
                Txn(kind = TxnKind.EXPENSE, amountCents = 1_000L + i, date = today().minus(i, DateTimeUnit.DAY),
                    accountId = main, categoryId = cats.getValue(cat).id, note = note)
            })
        }
    }

    @Test fun aKnownNoteIsPreSelectedAndKeptWhileTheNoteGrows() = runDesktopComposeUiTest(822, 1900) {
        showApp(AppViewModel(ledger(), tempSettings()).also { it.setTheme(ThemeMode.LIGHT) })
        onNodeWithContentDescription("Add transaction").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
        onNode(hasSetTextAction()).performTextInput("esselunga")
        waitFor("Category · suggested")
        onNodeWithText("Category · suggested").performScrollTo()
        png("category-chips-known-note")
        onNode(hasSetTextAction()).performTextInput(" via Roma")
        waitForIdle()
        onNodeWithText("Category · suggested").performScrollTo()
        png("category-chips-new-note")
        onNodeWithText("Category · suggested").assertExists()
    }

    @Test fun aCategoryPickedByHandIsNeverReplaced() = runDesktopComposeUiTest(822, 1900) {
        showApp(AppViewModel(ledger(), tempSettings()))
        onNodeWithContentDescription("Add transaction").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
        onNodeWithText("Viaggi").performScrollTo().performClick()
        onNode(hasSetTextAction()).performTextInput("esselunga")
        waitForIdle()
        onNodeWithText("Category").assertExists()
        onNodeWithText("Category · suggested").assertDoesNotExist()
    }

    @Test fun theChipsInDarkAndAtTwiceTheTextSize() {
        for ((name, scale, theme) in listOf(Triple("dark", 1f, ThemeMode.DARK), Triple("200", 2f, ThemeMode.LIGHT))) {
            runDesktopComposeUiTest(822, 1900) {
                showApp(AppViewModel(ledger(), tempSettings()).also { it.setTheme(theme) }, scale)
                onNodeWithContentDescription("Add transaction").performSemanticsAction(SemanticsActions.OnClick)
                waitForIdle()
                onNode(hasSetTextAction()).performTextInput("cappuccino")
                waitFor("Category · suggested")
                onNodeWithText("Category · suggested").performScrollTo()
                png("category-chips-$name")
            }
        }
    }
}
