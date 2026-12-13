package app.tasca

import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import app.tasca.ui.AppViewModel
import app.tasca.ui.DEFAULT_REMINDER_MINUTES
import app.tasca.ui.Prefs
import app.tasca.ui.Settings
import app.tasca.ui.clockText
import app.tasca.ui.screens.SettingsScreen
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** The daily reminder in Settings: one row that turns it on and off and, while it is on, shows and changes its time, 23:00 until changed. */
@OptIn(ExperimentalTestApi::class)
class ReminderTimeTest {
    @Test fun theTimeIs2300UntilChangedAndIsKept() = runTest {
        // A settings file as the app starts it, recap on, to compare with the defaults.
        val settings = tempSettings(recap = true)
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
        setContent { TascaTheme(ThemeMode.LIGHT, vm.colors.value) { Surface { SettingsScreen(vm, NoPlatform, {}, {}, {}, onPillars = {}) } } }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Daily reminder"))
        waitFor("23:00", substring = true)

        onNodeWithText("Daily reminder").performClick()
        waitFor("Save")
        onNodeWithText("Save").performClick()
        waitForIdle()
        assertEquals(23 * 60, vm.reminderMinutes.value, "saving the picker untouched keeps the time")

        vm.setReminderMinutes(21 * 60 + 30)
        waitFor("21:30", substring = true)
        settings.awaitStored { it.reminderMinutes == 21 * 60 + 30 }
        assertEquals(21 * 60 + 30, AppViewModel(inMemoryLedger { _, _ -> error("offline") }, settings).reminderMinutes.value)
    }

    @Test fun theSwitchTurnsTheReminderOffAndItStaysOff() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val settings = tempSettings()
        val vm = AppViewModel(inMemoryLedger { _, _ -> error("offline") }, settings)
        setContent { TascaTheme(ThemeMode.LIGHT, vm.colors.value) { Surface { SettingsScreen(vm, NoPlatform, {}, {}, {}, onPillars = {}) } } }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Daily reminder"))
        val switch = isToggleable() and hasContentDescription("Daily reminder")
        onNode(switch).assertIsOn()
        png("settings-reminder-on")

        onNode(switch).performClick()
        waitFor("Off")
        onNode(switch).assertIsOff()
        assertFalse(vm.reminder.value)
        settings.awaitStored { !it.reminder }
        png("settings-reminder-off")

        // Off, the row no longer opens the time.
        onNodeWithText("Daily reminder").performClick()
        waitForIdle()
        onNodeWithText("Save").assertDoesNotExist()

        // A new time, as an Excel backup can bring, leaves it off, and so does the next launch.
        vm.setReminderMinutes(8 * 60)
        settings.awaitStored { it.reminderMinutes == 8 * 60 }
        assertFalse(settings.awaitStored { true }.reminder)
        assertFalse(AppViewModel(inMemoryLedger { _, _ -> error("offline") }, settings).reminder.value)
        onNode(switch).assertIsOff()

        // On again, it shows the time it has.
        onNode(switch).performClick()
        waitFor("08:00", substring = true)
        onNode(switch).assertIsOn()
        settings.awaitStored { it.reminder }
    }

    @Test fun thePillarsLineHasASwitchOfItsOwnWhileThePillarsAreOn() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val settings = tempSettings()
        val vm = AppViewModel(inMemoryLedger { _, _ -> error("offline") }, settings)
        setContent { TascaTheme(ThemeMode.LIGHT, vm.colors.value) { Surface { SettingsScreen(vm, NoPlatform, {}, {}, {}, onPillars = {}) } } }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Four pillars"))
        assertEquals(0, onAllNodesWithText("Pillars in the daily reminder").fetchSemanticsNodes().size, "only while the pillars are on")

        vm.setPillars(true)
        waitFor("Pillars in the daily reminder")
        waitFor("Adds a line when a pillar is out of its range. Needs the daily reminder.")
        // Its switch: the one whose middle is nearest the row's name.
        val name = onNodeWithText("Pillars in the daily reminder").fetchSemanticsNode().boundsInRoot.center.y
        val switches = onAllNodes(isToggleable())
        val switch = switches[switches.fetchSemanticsNodes().withIndex().minBy { abs(it.value.boundsInRoot.center.y - name) }.index]
        switch.assertIsOff().performSemanticsAction(SemanticsActions.OnClick)
        waitUntil(timeoutMillis = 5_000) { vm.pillarAlerts.value }
        settings.awaitStored { it.pillarAlerts }
    }

    /** What the file holds once [done] is true of it: the screens save in the background. */
    private fun Settings.awaitStored(done: (Prefs) -> Boolean): Prefs {
        val deadline = System.currentTimeMillis() + 10_000
        while (true) {
            val stored = runBlocking { current() }
            if (done(stored)) return stored
            check(System.currentTimeMillis() < deadline) { "The settings were not saved: $stored" }
            Thread.sleep(20)
        }
    }
}
