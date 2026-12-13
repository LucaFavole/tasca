package app.tasca

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import app.tasca.data.CategoryKind
import app.tasca.data.Ledger
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.Money
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.screens.AccountsScreen
import app.tasca.ui.screens.HomeScreen
import app.tasca.ui.screens.SettingsScreen
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.expenseColor
import app.tasca.ui.theme.incomeColor
import app.tasca.ui.theme.look
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * How Home and Accounts show their figures, and the colour themes. The balance and the month's expenses and income stay
 * whole on one line however long the amount and however large the phone's text; every theme keeps its text readable.
 * PNGs of the screens are written only when the build is run with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class LookTest {
    private val balance = 123_456_789L
    private val cash = 2_000L
    private val spent = 987_654L
    private val earned = 1_234_567L
    private val total = balance + cash + earned - spent

    private fun ledger(): Ledger = inMemoryLedger().also { ledger ->
        runBlocking {
            ledger.ensureSeeded()
            val main = ledger.dao.accounts().first()
            ledger.dao.upsertAccount(main.copy(initialCents = balance))
            // A second account, so that the total is no account's own balance.
            ledger.dao.upsertAccount(main.copy(id = 0, name = "Cash", initialCents = cash))
            val categories = ledger.dao.categories()
            val (first, second) = categories.filter { it.kind == CategoryKind.EXPENSE }.take(2).map { it.id }
            val pay = categories.first { it.kind == CategoryKind.INCOME }.id
            // Spent in two categories, so that the month's expenses are no category's own line.
            ledger.dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = spent - 50_000, date = today(), accountId = main.id, categoryId = first))
            ledger.dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = 50_000, date = today(), accountId = main.id, categoryId = second))
            ledger.dao.upsertTxn(Txn(kind = TxnKind.INCOME, amountCents = earned, date = today(), accountId = main.id, categoryId = pay))
        }
    }

    private fun viewModel(theme: ColorTheme) = AppViewModel(ledger(), tempSettings()).also { it.setColors(theme) }

    private fun ComposeUiTest.show(vm: AppViewModel, mode: ThemeMode, fontScale: Float, content: @Composable () -> Unit) = setContent {
        CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, fontScale)) {
            TascaTheme(mode, vm.colors.value) {
                // A Surface, as the app's Scaffold, so that text takes the theme's colour.
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
            }
        }
    }

    private fun percent(scale: Float) = (scale * 100).toInt()

    @Test fun homeKeepsTheBalanceExpensesAndIncomeWhole() {
        for (scale in listOf(1f, 2f)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = viewModel(ColorTheme.VIOLET)
            show(vm, ThemeMode.LIGHT, scale) { HomeScreen(vm, PaddingValues(), {}, {}, {}, {}) }
            val figures = listOf(total, spent, earned).map { Money.format(it) }
            figures.forEach { waitFor(it) }
            png("home-text-${percent(scale)}")
            figures.forEach { assertWhole(hasText(it), it) }
        }
    }

    @Test fun accountsKeepsTheTotalWhole() {
        for (scale in listOf(1f, 2f)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            val vm = viewModel(ColorTheme.VIOLET)
            show(vm, ThemeMode.LIGHT, scale) { AccountsScreen(vm, PaddingValues(), {}, {}, {}, {}) }
            waitFor(Money.format(total))
            png("accounts-text-${percent(scale)}")
            assertWhole(hasText(Money.format(total)), Money.format(total))
        }
    }

    @Test fun settingsOffersTheTascaThemeAndVioletStaysTheDefault() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val vm = AppViewModel(ledger(), tempSettings())
        assertEquals(ColorTheme.VIOLET, vm.colors.value)
        show(vm, ThemeMode.LIGHT, 1f) { SettingsScreen(vm, NoPlatform, {}, {}, {}, onPillars = {}) }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Tasca"))
        onNodeWithText("Tasca").performClick()
        assertEquals(ColorTheme.TASCA, vm.colors.value)
    }

    /**
     * Secondary text, text on the accent colour, the accent as text on dialogs, the tabs' labels, and income, expense and
     * error text on the ground, on cards and, for errors, on dialogs and the keypad all meet WCAG's 4.5:1 for body text.
     */
    @Test fun everyThemeKeepsItsTextReadable() {
        fun contrast(a: Color, b: Color): Float {
            val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
            return (light + 0.05f) / (dark + 0.05f)
        }
        for (theme in ColorTheme.entries.filter { it != ColorTheme.WALLPAPER }) for (dark in listOf(false, true)) {
            val scheme = theme.look(dark, wallpaper = null).scheme(dark || theme.darkOnly)
            val where = "${theme.label} ${if (dark) "dark" else "light"}"
            assertTrue(contrast(scheme.onSurfaceVariant, scheme.background) >= 4.5f, "$where: secondary text")
            assertTrue(contrast(scheme.onPrimary, scheme.primary) >= 4.5f, "$where: text on the accent")
            assertTrue(contrast(scheme.primary, scheme.surfaceContainerHigh) >= 4.5f, "$where: the accent on a dialog")
            assertTrue(contrast(scheme.onSurfaceVariant, scheme.surfaceContainer) >= 4.5f, "$where: a tab's label")
            assertTrue(contrast(scheme.onSecondaryContainer, scheme.secondaryContainer) >= 4.5f, "$where: the selected tab's label")
            val darkScheme = dark || theme.darkOnly
            val amounts = listOf("income" to incomeColor(darkScheme), "expense" to expenseColor(darkScheme))
            for ((name, color) in amounts + ("an error" to scheme.error)) {
                assertTrue(contrast(color, scheme.background) >= 4.5f, "$where: $name on the ground")
                assertTrue(contrast(color, scheme.surfaceContainer) >= 4.5f, "$where: $name on a card")
            }
            assertTrue(contrast(scheme.error, scheme.surfaceContainerHigh) >= 4.5f, "$where: Delete on a dialog")
            assertTrue(contrast(scheme.error, scheme.surfaceContainerLow) >= 4.5f, "$where: an error on the keypad")
            // Only Home's large expenses and income figures sit on the selected segment, and at their full size they need 3:1.
            for ((name, color) in amounts) {
                assertTrue(contrast(color, scheme.secondaryContainer) >= 3f, "$where: $name on the selected segment")
            }
        }
    }

    /** Home in every colour theme but Wallpaper, which needs the phone's wallpaper, and Settings' theme choices: pictures only. */
    @Test fun picturesOfTheColourThemes() {
        if (shots == null) return
        for (theme in ColorTheme.entries.filter { it != ColorTheme.WALLPAPER }) {
            for (mode in if (theme.darkOnly) listOf(ThemeMode.DARK) else listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
                    val vm = viewModel(theme)
                    show(vm, mode, 1f) { HomeScreen(vm, PaddingValues(), {}, {}, {}, {}) }
                    waitFor(Money.format(spent))
                    png("home-${theme.name.lowercase()}-${mode.name.lowercase()}")
                }
            }
        }
        // Tall enough for the whole of Settings in one picture.
        runDesktopComposeUiTest(PHONE_WIDTH, 5200) {
            val vm = viewModel(ColorTheme.VIOLET)
            show(vm, ThemeMode.LIGHT, 1f) { SettingsScreen(vm, NoPlatform, {}, {}, {}, onPillars = {}) }
            waitFor("Violet")
            png("settings-themes")
        }
    }
}
