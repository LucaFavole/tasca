package app.tasca

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import app.tasca.ui.AppViewModel
import app.tasca.ui.ScanFailure
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** A receipt scan that fails says why on the keypad, and one the user cancels says nothing. PNGs only with -Pscreenshots=<folder>. */
@OptIn(ExperimentalTestApi::class)
class ReceiptScanTest {
    private fun ComposeUiTest.tapIcon(description: String) = onNodeWithContentDescription(description).performSemanticsAction(SemanticsActions.OnClick)

    private fun ComposeUiTest.scanOnNewTransaction(phone: FakePhone, theme: ThemeMode = ThemeMode.LIGHT) {
        val vm = AppViewModel(inMemoryLedger().also { runBlocking { it.ensureSeeded() } }, tempSettings()).apply { setTheme(theme) }
        showApp(vm, platform = phone)
        waitFor("Expenses")
        tapIcon("Add transaction")
        waitFor("New transaction")
        tapIcon("Scan a receipt")
    }

    @Test fun eachFailureSaysWhyOnTheKeypadInLightAndDark() {
        for (failure in ScanFailure.entries) for (theme in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            scanOnNewTransaction(FakePhone().apply { scanFailure = failure }, theme)
            waitFor(failure.message)
            onNodeWithContentDescription("Scan a receipt").assertExists()
            png("receipt-scan-${failure.name.lowercase()}-${theme.name.lowercase()}")
        }
    }

    @Test fun aCancelledScanSaysNothing() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        scanOnNewTransaction(FakePhone())
        waitForIdle()
        for (failure in ScanFailure.entries) assertEquals(0, onAllNodesWithText(failure.message).fetchSemanticsNodes().size)
        onNodeWithContentDescription("Scan a receipt").assertExists()
    }
}
