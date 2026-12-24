package app.tasca

import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.tasca.ui.AppViewModel
import app.tasca.ui.screens.SettingsScreen
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The daily reminder while the phone's settings block notifications: its switch keeps what the user chose, and
 * Settings says why nothing arrives and opens where to allow it, until notifications are allowed again. While Android
 * may hold it up to an hour, without exact alarms, Settings says so quietly and opens where to allow them.
 */
@OptIn(ExperimentalTestApi::class)
class ReminderBlockedTest {
    private val blocked = "Notifications are off for Tasca in the phone's settings."
    private val late = "May arrive up to an hour late."
    private val reminderSwitch = isToggleable() and hasContentDescription("Daily reminder")

    /** The app's lifecycle, which the test moves as the phone does when the user leaves Tasca and comes back. */
    private class AppLifecycle : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }

        fun leaveAndComeBack() {
            for (event in listOf(Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME)) {
                lifecycle.handleLifecycleEvent(event)
            }
        }
    }

    /** Settings alone on [phone], scrolled down to the reminder. */
    private fun ComposeUiTest.settings(vm: AppViewModel, phone: FakePhone, app: AppLifecycle, theme: ThemeMode = ThemeMode.LIGHT) {
        setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides app) {
                TascaTheme(theme, vm.colors.value) { Surface { SettingsScreen(vm, phone, {}, {}, {}, onPillars = {}) } }
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Daily reminder"))
    }

    private fun ComposeUiTest.waitForNo(text: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    @Test fun blockedTheSwitchStaysOnAndSettingsSaysWhereToAllowNotifications() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val settings = tempSettings()
        val vm = AppViewModel(inMemoryLedger { _, _ -> error("offline") }, settings)
        val phone = FakePhone(notificationsAllowed = false)
        val app = AppLifecycle()
        settings(vm, phone, app)

        // On, as it starts, and blocked: the line and its button, under the switch left on.
        waitFor(blocked)
        onNode(reminderSwitch).assertIsOn()
        onNodeWithText("Open Settings").performClick()
        assertEquals(1, phone.settingsOpened)

        // Off, there is nothing to say.
        onNode(reminderSwitch).performClick()
        waitForNo(blocked)
        settings.awaitStored { !it.reminder }

        // On again: the phone is asked, the user refuses, and the switch stays on with the line under it.
        onNode(reminderSwitch).performClick()
        waitFor(blocked)
        assertEquals(1, phone.asked)
        onNode(reminderSwitch).assertIsOn()
        assertTrue(vm.reminder.value)
        settings.awaitStored { it.reminder }

        // Allowed in the phone's settings: back in Tasca the line goes, with no restart, and the reminder is still on.
        phone.notificationsAllowed = true
        runOnUiThread { app.leaveAndComeBack() }
        waitForNo(blocked)
        onNodeWithText("Open Settings").assertDoesNotExist()
        onNode(reminderSwitch).assertIsOn()

        // Blocked again while on, as after the user turned them off in the phone's settings: the line is back.
        phone.notificationsAllowed = false
        runOnUiThread { app.leaveAndComeBack() }
        waitFor(blocked)
        onNode(reminderSwitch).assertIsOn()
    }

    @Test fun allowedFromTheQuestionTheLineGoesWithoutLeavingTheApp() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val settings = tempSettings()
        val vm = AppViewModel(inMemoryLedger { _, _ -> error("offline") }, settings)
        val phone = FakePhone(notificationsAllowed = false, grantsWhenAsked = true)
        settings(vm, phone, AppLifecycle())
        waitFor(blocked)

        // Off and on again: the phone asks, and the user allows notifications a moment later. The screen read them as
        // blocked while the question was open, and the app never leaves, so only the answer can clear the line.
        onNode(reminderSwitch).performClick()
        waitForNo(blocked)
        onNode(reminderSwitch).performClick()
        waitUntil(timeoutMillis = 10_000) { phone.notificationsAllowed }
        waitForNo(blocked)
        assertEquals(1, phone.asked)
        assertTrue(phone.blockedWhileAsking > 0, "the screen read notifications as blocked while the question was open")
        onNode(reminderSwitch).assertIsOn()
    }

    @Test fun refusingAtTheFirstLaunchLeavesTheReminderOn() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val settings = tempSettings()
        val vm = AppViewModel(inMemoryLedger { _, _ -> error("offline") }, settings)
        val phone = FakePhone(notificationsAllowed = false)
        showApp(vm, platform = phone)

        // The reminder starts on, so the first launch asks; the user refuses.
        waitUntil(timeoutMillis = 10_000) { phone.asked == 1 }
        waitForIdle()
        assertTrue(vm.reminder.value)
        assertTrue(settings.awaitStored { it.askedNotifications }.reminder)

        onNodeWithContentDescription("Settings").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("Default accounts")
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Daily reminder"))
        waitFor(blocked)
        onNode(reminderSwitch).assertIsOn()
        assertEquals(1, phone.asked)
    }

    @Test fun withoutExactAlarmsSettingsSaysTheReminderMayBeLate() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val settings = tempSettings()
        val vm = AppViewModel(inMemoryLedger { _, _ -> error("offline") }, settings)
        val phone = FakePhone().apply { exactAllowed = false }
        val app = AppLifecycle()
        settings(vm, phone, app)

        // On and allowed, but not at its exact time: the line and its button.
        waitFor(late)
        onNodeWithText("Allow exact time").performClick()
        assertEquals(1, phone.exactSettingsOpened)

        // Exact alarms allowed in the phone's settings: back in Tasca the line goes.
        phone.exactAllowed = true
        runOnUiThread { app.leaveAndComeBack() }
        waitForNo(late)
        onNodeWithText("Allow exact time").assertDoesNotExist()

        // With notifications blocked too, nothing arrives at all, and that is all Settings says.
        phone.exactAllowed = false
        phone.notificationsAllowed = false
        runOnUiThread { app.leaveAndComeBack() }
        waitFor(blocked)
        onNodeWithText(late).assertDoesNotExist()

        // Off, there is nothing to say.
        phone.notificationsAllowed = true
        onNode(reminderSwitch).performClick()
        settings.awaitStored { !it.reminder }
        waitForNo(blocked)
        onNodeWithText(late).assertDoesNotExist()
        assertEquals(0, phone.asked)
    }

    /** Settings with the reminder blocked, and with it late, in light and dark, for -Pscreenshots. */
    @Test fun pictures() {
        for (theme in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            for ((name, phone, line) in listOf(
                Triple("blocked", FakePhone(notificationsAllowed = false), blocked),
                Triple("late", FakePhone().apply { exactAllowed = false }, late),
            )) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
                val vm = AppViewModel(inMemoryLedger { _, _ -> error("offline") }, tempSettings())
                settings(vm, phone, AppLifecycle(), theme)
                waitFor(line)
                // Down to the foot, which shows the reminder's card and the version too.
                onNode(hasScrollToNodeAction()).performScrollToNode(hasText("no ads, no tracking", substring = true))
                waitForIdle()
                png("settings-reminder-$name-${theme.name.lowercase()}")
            }
        }
    }
}
