package app.tasca

import androidx.compose.material3.Surface
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import app.tasca.ui.AppViewModel
import app.tasca.ui.screens.SettingsScreen
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlin.test.Test

/** The foot of Settings names the version the phone says Tasca is. */
@OptIn(ExperimentalTestApi::class)
class SettingsFooterTest {
    @Test fun theFootShowsThePhonesVersion() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(inMemoryLedger { _, _ -> error("offline") }, tempSettings())
        setContent { TascaTheme(ThemeMode.LIGHT, vm.colors.value) { Surface { SettingsScreen(vm, NoPlatform, {}, {}, {}, onPillars = {}) } } }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
        val foot = "Tasca $FAKE_VERSION · no ads, no tracking, no account. Your data stays on this phone: export to Excel to back it up."
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText(foot))
        waitFor(foot)
    }
}
