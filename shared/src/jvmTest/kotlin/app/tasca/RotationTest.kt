package app.tasca

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotMutableState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewModelScope
import app.tasca.data.Account
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.ShowAmounts
import app.tasca.ui.screens.AccountsScreen
import app.tasca.ui.screens.GoalsScreen
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Rotating an Android phone, or Android closing the app in the background, builds the screen again from what it saved:
 * a dialog or sheet open on an account or a goal is still open, with what was typed and picked in it. Made-up data.
 */
@OptIn(ExperimentalTestApi::class)
class RotationTest {
    private val ledger = inMemoryLedger { _, _ -> error("offline") }.also { runBlocking { it.ensureSeeded() } }
    private val vm = AppViewModel(ledger, tempSettings())

    @AfterTest fun close() {
        vm.viewModelScope.cancel()
        ledger.close()
    }

    /** Shows [content] on a phone that can be turned with [Phone.turn]. */
    private fun ComposeUiTest.phone(content: @Composable () -> Unit) = Phone(this).also { phone ->
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, 1f)) {
                TascaTheme(ThemeMode.LIGHT) { Surface { ShowAmounts { phone.Screen(content) } } }
            }
        }
    }

    /**
     * Turns like an Android phone: the screen is built again from what it saved, and the view model stays. It keeps only
     * what Android can keep in a Bundle, so a value it couldn't save fails here too. Compose's StateRestorationTester
     * isn't implemented on the desktop.
     */
    private class Phone(private val test: ComposeUiTest) {
        private var saved: Map<String, List<Any?>>? = null
        private var registry: SaveableStateRegistry? = null
        private var shown by mutableStateOf(true)

        // Taken away and put back in the same place, so what was saved comes back under the keys it was saved with.
        @Composable fun Screen(content: @Composable () -> Unit) {
            if (shown) {
                val current = remember { SaveableStateRegistry(saved) { bundled(it) }.also { registry = it } }
                CompositionLocalProvider(LocalSaveableStateRegistry provides current) { content() }
            }
        }

        fun turn() {
            test.runOnIdle { saved = registry!!.performSave(); shown = false }
            test.waitForIdle()
            test.runOnIdle { shown = true }
            test.waitForIdle()
        }

        private fun bundled(value: Any?): Boolean = when (value) {
            null -> true
            is SnapshotMutableState<*> -> bundled(value.value)
            is List<*> -> value.all(::bundled)
            // Compose's own keys, such as a list item's without a key of its own, are Parcelable on Android.
            else -> value is java.io.Serializable || value::class.qualifiedName.orEmpty().startsWith("androidx.compose.")
        }
    }

    private fun ComposeUiTest.type(label: String, text: String) = onNode(hasSetTextAction() and hasText(label)).performTextReplacement(text)

    private fun ComposeUiTest.field(text: String) = onNode(hasSetTextAction() and hasText(text))

    @Test fun anAccountBeingEditedKeepsItsDialogAndWhatWasTyped() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val phone = phone { AccountsScreen(vm, PaddingValues(), {}, {}, {}, {}) }
        waitFor("Main")
        onNode(hasClickAction() and hasText("Main")).performClick()
        waitFor("Current balance")
        type("Name", "Everyday")
        type("Current balance", "1.234,5")

        phone.turn()
        waitFor("Current balance")
        field("Everyday").assertExists()
        field("1.234,5").assertExists()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { runBlocking { ledger.dao.accounts().any { it.name == "Everyday" } } }
    }

    @Test fun anAccountBeingDeletedKeepsItsDialogAndChoice() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        runBlocking {
            ledger.saveAccount(Account(name = "Card", color = 0, initialCents = 5_000))
            ledger.saveAccount(Account(name = "Savings", color = 0))
        }
        val phone = phone { AccountsScreen(vm, PaddingValues(), {}, {}, {}, {}) }
        waitFor("Card")
        onNode(hasClickAction() and hasText("Card")).performClick()
        waitFor("Delete account")
        onNodeWithText("Delete account").performClick()
        waitFor("Delete Card?")
        val merge = "Move all its transactions to another account"
        onNode(isSelectable() and hasText(merge)).performClick()
        onNode(isSelectable() and hasText("Savings")).performClick()

        phone.turn()
        waitFor("Delete Card?")
        onNode(isSelectable() and hasText(merge)).assertIsSelected()
        onNode(isSelectable() and hasText("Savings")).assertIsSelected()
    }

    @Test fun aGoalBeingAddedKeepsItsSheetAndWhatWasTypedAndPicked() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val phone = phone { GoalsScreen(vm) {} }
        waitFor("Add a goal")
        onNodeWithText("Add a goal").performClick()
        waitFor("New goal")
        type("Name", "Wedding")
        type("Amount", "12000")
        val inAYear = today().yearMonth.plus(1, DateTimeUnit.YEAR)
        onNode(hasClickAction() and hasText("${inAYear.year}")).performClick()
        waitFor("${inAYear.year + 2}")
        onNodeWithText("${inAYear.year + 2}").performClick()
        waitFor("${inAYear.year + 2}")

        phone.turn()
        waitFor("New goal")
        field("Wedding").assertExists()
        field("12000").assertExists()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { runBlocking { ledger.dao.goals().isNotEmpty() } }
        val saved = runBlocking { ledger.dao.goals().single() }
        assertEquals(Triple("Wedding", 1_200_000L, inAYear.plus(2, DateTimeUnit.YEAR)), Triple(saved.name, saved.amountCents, saved.due))
    }
}
