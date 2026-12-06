package app.tasca

import androidx.compose.material3.Surface
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import app.tasca.ui.AppViewModel
import app.tasca.ui.DEFAULT_REMINDER_MINUTES
import app.tasca.ui.Prefs
import app.tasca.ui.clockText
import app.tasca.ui.screens.SettingsScreen
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The daily reminder's time: 23:00 until changed, shown and changed in Settings, and kept. */
@OptIn(ExperimentalTestApi::class)
class ReminderTimeTest {
    @Test fun theTimeIs2300UntilChangedAndIsKept() = runTest {
        val settings = tempSettings()
        assertEquals(23 * 60, DEFAULT_REMINDER_MINUTES)
        assertEquals(23 * 60, settings.current().reminderMinutes)
        settings.update { it.copy(reminderMinutes = 7 * 60 + 5) }
        assertEquals(Prefs(reminderMinutes = 7 * 60 + 5), settings.current())
    }

    @Test fun aStoredTimeThatIsNoTimeOfDayReadsAs2300() = runTest {
        val settings = tempSettings()
        settings.update { it.copy(reminderMinutes = 24 * 60) }
        assertEquals(23 * 60, settings.current().reminderMinutes)
    }

    @Test fun aTimeIsWrittenWithTwoDigitsEach() {
        assertEquals("23:00", clockText(23 * 60))
        assertEquals("07:05", clockText(7 * 60 + 5))
        assertEquals("00:00", clockText(0))
    }

    @Test fun settingsShowsTheTimeAndOpensItsPicker() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val settings = tempSettings()
        val vm = AppViewModel(inMemoryLedger { _, _ -> error("offline") }, settings)
        setContent { TascaTheme(ThemeMode.LIGHT, vm.colors.value) { Surface { SettingsScreen(vm, NoPlatform, {}, {}) } } }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Reminder time"))
        onNodeWithText("23:00").assertExists()

        onNodeWithText("Reminder time").performClick()
        waitFor("Save")
        onNodeWithText("Save").performClick()
        waitForIdle()
        assertEquals(23 * 60, vm.reminderMinutes.value, "saving the picker untouched keeps the time")

        vm.setReminderMinutes(21 * 60 + 30)
        waitFor("21:30")
        val deadline = System.currentTimeMillis() + 10_000
        while (runBlocking { settings.current() }.reminderMinutes != 21 * 60 + 30 && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals(21 * 60 + 30, AppViewModel(inMemoryLedger { _, _ -> error("offline") }, settings).reminderMinutes.value)
    }
}
