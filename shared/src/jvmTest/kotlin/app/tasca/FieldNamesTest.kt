package app.tasca

import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewModelScope
import app.tasca.ui.AppViewModel
import app.tasca.ui.ShowAmounts
import app.tasca.ui.screens.EditTxnScreen
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test

/**
 * A field named only by its placeholder loses its name once something is typed, and a screen reader then reads an
 * unnamed field. These keep their name as a label. Made-up text.
 */
@OptIn(ExperimentalTestApi::class)
class FieldNamesTest {
    private val ledger = inMemoryLedger { _, _ -> error("offline") }.also { runBlocking { it.ensureSeeded() } }
    private val vm = AppViewModel(ledger, tempSettings())

    @AfterTest fun close() {
        vm.viewModelScope.cancel()
        ledger.close()
    }

    private fun ComposeUiTest.keypad() {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, 1f)) {
                TascaTheme(ThemeMode.LIGHT) { Surface { ShowAmounts { EditTxnScreen(vm, NoPlatform, null) {} } } }
            }
        }
        waitFor("New transaction")
    }

    @Test fun theKeypadsNoteKeepsItsNameOnceTyped() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        keypad()
        val note = hasSetTextAction() and hasText("Note")
        onNode(note).performScrollTo().performTextInput("Pizza")
        onNode(note and hasText("Pizza")).assertExists()
        png("keypad-note-label")
    }

    @Test fun aNewCategorysNameKeepsItsNameOnceTyped() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        keypad()
        onNode(hasClickAction() and hasText("New")).performScrollTo().performClick()
        waitFor("New category")
        val name = hasSetTextAction() and hasText("Name")
        onNode(name).performTextInput("Gym")
        onNode(name and hasText("Gym")).assertExists()
    }
}
