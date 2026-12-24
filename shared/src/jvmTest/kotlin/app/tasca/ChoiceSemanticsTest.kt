package app.tasca

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewModelScope
import app.tasca.data.Palette
import app.tasca.ui.AppIcons
import app.tasca.ui.AppViewModel
import app.tasca.ui.ShowAmounts
import app.tasca.ui.screens.AccountsScreen
import app.tasca.ui.screens.CategoriesScreen
import app.tasca.ui.screens.EditTxnScreen
import app.tasca.ui.screens.SettingsScreen
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The pickers say to TalkBack and VoiceOver what each choice is and which one is picked: the category's colour and
 * icon, the colour theme and the keypad's categories. Made-up data.
 */
@OptIn(ExperimentalTestApi::class)
class ChoiceSemanticsTest {
    private val ledger = inMemoryLedger { _, _ -> error("offline") }.also { runBlocking { it.ensureSeeded() } }
    private val vm = AppViewModel(ledger, tempSettings())

    @AfterTest fun close() {
        vm.viewModelScope.cancel()
        ledger.close()
    }

    private fun ComposeUiTest.show(fontScale: Float = 1f, content: @Composable () -> Unit) = setContent {
        CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, fontScale)) {
            TascaTheme(ThemeMode.LIGHT) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { ShowAmounts { content() } }
            }
        }
    }

    private val choice = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
    private val inAGroup = hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))

    private fun ComposeUiTest.named(name: String) = onNode(hasContentDescription(name) and choice and inAGroup)

    @Test fun theCategorysColourAndIconSayTheirNamesAndWhichIsPicked() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val casa = runBlocking { ledger.dao.categories().first { it.name == "Casa" } }
        show { CategoriesScreen(vm) {} }
        waitFor("Casa")
        onNode(hasText("Casa") and hasClickAction()).performClick()
        waitFor("Edit category")

        val colour = Palette.names.getValue(casa.color)
        val icon = AppIcons.all.getValue(casa.icon).name
        named(colour).assertIsSelected()
        named(icon).assertIsSelected()
        // Behind the dialog, Expenses and Income are a choice too.
        val picked = choice and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true) and hasAnyAncestor(isDialog())
        assertEquals(2, onAllNodes(picked).fetchSemanticsNodes().size, "one colour and one icon")
        for (other in Palette.names.values - colour) named(other).assertIsNotSelected()
        for (other in AppIcons.all.values.map { it.name } - icon) named(other).assertIsNotSelected()

        val otherColour = (Palette.names.values - colour).first()
        val otherIcon = (AppIcons.all.values.map { it.name } - icon).first()
        named(otherColour).performScrollTo().performClick()
        named(otherIcon).performScrollTo().performClick()
        named(otherColour).assertIsSelected()
        named(otherIcon).assertIsSelected()
        named(colour).assertIsNotSelected()
        named(icon).assertIsNotSelected()
    }

    @Test fun eachColourAndIconCanBeTappedAnywhereInA48DpSquare() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        show { CategoriesScreen(vm) {} }
        waitFor("Casa")
        onNode(hasText("Casa") and hasClickAction()).performClick()
        waitFor("Edit category")
        for (name in Palette.names.values + AppIcons.all.values.map { it.name }) {
            val size = named(name).fetchSemanticsNode().size
            assertEquals(48 * PX_PER_DP.toInt(), size.width, name)
            assertEquals(48 * PX_PER_DP.toInt(), size.height, name)
        }
    }

    @Test fun theKeypadsCategoriesSayWhichOneIsPicked() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        show { EditTxnScreen(vm, NoPlatform, null) {} }
        waitFor("New transaction")
        fun tile(name: String) = onNode(hasText(name) and choice and inAGroup)
        tile("Casa").performScrollTo().performClick()
        tile("Casa").assertIsSelected()
        tile("Svago").assertIsNotSelected()
        tile("Svago").performScrollTo().performClick()
        tile("Svago").assertIsSelected()
        tile("Casa").assertIsNotSelected()
    }

    @Test fun theCategoriesListOpensACategoryRatherThanPickingOne() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        show { CategoriesScreen(vm) {} }
        waitFor("Casa")
        onNode(hasText("Casa") and hasClickAction()).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
    }

    /** The colour and icon picker in the category editor at the largest text and in a new account. Only with -Pscreenshots=<folder>. */
    @Test fun screenshots() {
        assumeTrue("only with -Pscreenshots", shots != null)
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            show(fontScale = 2f) { CategoriesScreen(vm) {} }
            waitFor("Casa")
            onNode(hasText("Casa") and hasClickAction()).performClick()
            waitFor("Edit category")
            waitForIdle()
            png("picker-category-200")
        }
        runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            show { AccountsScreen(vm, PaddingValues(), {}, {}, {}, {}) }
            waitFor("Account")
            onNode(hasClickAction() and hasText("Account")).performClick()
            // A new account opens on its picker.
            waitFor("Colour")
            waitForIdle()
            png("picker-account")
        }
    }

    @Test fun theColourThemeInUseIsPicked() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        show { SettingsScreen(vm, NoPlatform, {}, {}, {}, onPillars = {}) }
        fun theme(t: ColorTheme) = onNode(hasText(t.label) and choice and inAGroup)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText(ColorTheme.FOREST.label))
        val current = vm.colors.value
        val other = listOf(ColorTheme.FOREST, ColorTheme.GRAPHITE).first { it != current }
        theme(current).assertIsSelected()
        theme(other).assertIsNotSelected()
        theme(other).performClick()
        waitUntil(timeoutMillis = 5_000) { vm.colors.value == other }
        theme(other).assertIsSelected()
        theme(current).assertIsNotSelected()
    }
}
