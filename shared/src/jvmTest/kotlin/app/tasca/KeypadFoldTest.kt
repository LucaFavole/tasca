package app.tasca

import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewModelScope
import app.tasca.ui.AppViewModel
import app.tasca.ui.ShowAmounts
import app.tasca.ui.screens.EditRecurringScreen
import app.tasca.ui.screens.EditTxnScreen
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * At large text the keypad's keys fold away while the form above them is scrolled down, so the categories get the
 * room; Save stays. Scrolling back past the top, or a tap on the amount, brings them back. At the usual size they
 * never fold.
 */
@OptIn(ExperimentalTestApi::class)
class KeypadFoldTest {
    private val ledger = inMemoryLedger { _, _ -> error("offline") }.also { runBlocking { it.ensureSeeded() } }
    private val vm = AppViewModel(ledger, tempSettings())

    @AfterTest fun close() {
        vm.viewModelScope.cancel()
        ledger.close()
    }

    /** New transaction, or a new regular payment when [regular]. */
    private fun ComposeUiTest.keypad(fontScale: Float, regular: Boolean = false, theme: ThemeMode = ThemeMode.LIGHT) {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, fontScale)) {
                TascaTheme(theme) {
                    Surface { ShowAmounts { if (regular) EditRecurringScreen(vm, null) {} else EditTxnScreen(vm, NoPlatform, null) {} } }
                }
            }
        }
        waitFor(if (regular) "New regular payment" else "New transaction")
    }

    /** The form above the keys: the screen's only vertical scroll. */
    private val form = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

    private fun ComposeUiTest.keysShown(): Boolean {
        waitForIdle()
        return onAllNodes(SemanticsMatcher("the key 7") { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "7" } == true
        }).fetchSemanticsNodes().isNotEmpty()
    }

    private fun ComposeUiTest.scrollForm(up: Boolean) = onNode(form).performTouchInput { if (up) swipeUp() else swipeDown() }

    @Test fun atTheLargestTextTheKeysFoldWhileTheFormScrolls() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        keypad(2f)
        assertTrue(keysShown(), "the keys show at first")
        png("keypad-fold-largest-text-open")

        scrollForm(up = true)
        assertFalse(keysShown(), "scrolled down, the keys fold")
        onNodeWithText("Save").assertExists()
        png("keypad-fold-largest-text-folded")

        onNode(SemanticsMatcher("the amount") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Show the keys" })
            .performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(keysShown(), "a tap on the amount brings them back")

        scrollForm(up = true)
        assertFalse(keysShown(), "scrolled down again, they fold again")
        repeat(6) { if (!keysShown()) scrollForm(up = false) }
        assertTrue(keysShown(), "scrolled back past the top, they come back")
    }

    @Test fun inTheDarkThemeTheKeysFoldAlike() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        keypad(2f, theme = ThemeMode.DARK)
        png("keypad-fold-largest-text-open-dark")
        scrollForm(up = true)
        assertFalse(keysShown(), "scrolled down, the keys fold")
        png("keypad-fold-largest-text-folded-dark")
    }

    @Test fun aRegularPaymentsKeysFoldTooAtTheLargestText() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        keypad(2f, regular = true)
        assertTrue(keysShown(), "the keys show at first")
        scrollForm(up = true)
        assertFalse(keysShown(), "scrolled down, the keys fold")
        onNode(SemanticsMatcher("the amount") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Show the keys" })
            .performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(keysShown(), "a tap on the amount brings them back")
    }

    @Test fun atTheUsualSizeTheKeysNeverFold() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        keypad(1f)
        scrollForm(up = true)
        assertTrue(keysShown(), "the keys stay")
    }
}
