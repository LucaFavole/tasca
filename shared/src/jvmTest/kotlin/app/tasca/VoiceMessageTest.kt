package app.tasca

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import app.tasca.ui.AppViewModel
import app.tasca.ui.Message
import app.tasca.ui.TascaUi
import app.tasca.ui.VoiceFailure
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import kotlin.test.Test

/**
 * Voice entry that can't listen opens the keypad with a line saying why, also when it failed before the app had drawn,
 * as when a widget starts it. PNGs only with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class VoiceMessageTest {
    @Test fun aLineSaidBeforeTheAppHasDrawnShowsOverTheKeypadInLightAndDark() {
        for (failure in VoiceFailure.entries) for (theme in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = AppViewModel(inMemoryLedger().also { runBlocking { it.ensureSeeded() } }, tempSettings()).apply { setTheme(theme) }
            // As the phones say it: only the refused permission offers Settings.
            val refused = failure == VoiceFailure.REFUSED
            vm.sayOnceShown(if (refused) Message(failure.message, "Settings", long = true) else Message(failure.message))
            val openRoute = mutableStateOf<String?>("txn")
            setContent { CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, 1f)) { TascaUi(vm, NoPlatform, openRoute) } }
            waitFor("New transaction")
            waitFor(failure.message)
            if (refused) waitFor("Settings")
            png("voice-${failure.name.lowercase()}-${theme.name.lowercase()}")
        }
    }
}
