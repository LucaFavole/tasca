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
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import app.tasca.data.CategoryKind
import app.tasca.data.Ledger
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.Money
import app.tasca.domain.ReceiptScan
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.NotificationAsk
import app.tasca.ui.Platform
import app.tasca.ui.Settings
import app.tasca.ui.screens.AccountsScreen
import app.tasca.ui.screens.HomeScreen
import app.tasca.ui.screens.SettingsScreen
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.look
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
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
    // A 411 × 914 dp phone, drawn at twice its size as Density(2f) in show() says.
    private val phoneWidth = 822
    private val phoneHeight = 1828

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

    private fun tempSettings() = Settings.at(Files.createTempDirectory("settings").resolve("settings.preferences_pb").toString())

    private fun viewModel(theme: ColorTheme) = AppViewModel(ledger(), tempSettings()).also { it.setColors(theme) }

    private fun ComposeUiTest.show(vm: AppViewModel, mode: ThemeMode, fontScale: Float, content: @Composable () -> Unit) = setContent {
        CompositionLocalProvider(LocalDensity provides Density(2f, fontScale)) {
            TascaTheme(mode, vm.colors.value) {
                // A Surface, as the app's Scaffold, so that text takes the theme's colour.
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
            }
        }
    }

    private val shots = System.getProperty("tasca.screenshots")?.let { File(it).apply { mkdirs() } }

    private fun ComposeUiTest.png(name: String) {
        val dir = shots ?: return
        ImageIO.write(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), "png", File(dir, "$name.png"))
    }

    private fun ComposeUiTest.waitFor(text: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    /** [text] is drawn on one line, in the room it has. */
    private fun ComposeUiTest.assertWhole(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
        val layout = layouts.single()
        assertEquals(1, layout.lineCount, "$text wraps")
        val width = layout.multiParagraph.intrinsics.maxIntrinsicWidth
        assertTrue(width <= layout.layoutInput.constraints.maxWidth, "$text needs $width px of ${layout.layoutInput.constraints.maxWidth}")
    }

    private fun percent(scale: Float) = (scale * 100).toInt()

    @Test fun homeKeepsTheBalanceExpensesAndIncomeWhole() {
        for (scale in listOf(1f, 2f)) runDesktopComposeUiTest(phoneWidth, phoneHeight) {
            val vm = viewModel(ColorTheme.VIOLET)
            show(vm, ThemeMode.LIGHT, scale) { HomeScreen(vm, PaddingValues(), {}, {}, {}) }
            val figures = listOf(total, spent, earned).map { Money.format(it) }
            figures.forEach { waitFor(it) }
            png("home-text-${percent(scale)}")
            figures.forEach { assertWhole(it) }
        }
    }

    @Test fun accountsKeepsTheTotalWhole() {
        for (scale in listOf(1f, 2f)) runDesktopComposeUiTest(phoneWidth, phoneHeight) {
            val vm = viewModel(ColorTheme.VIOLET)
            show(vm, ThemeMode.LIGHT, scale) { AccountsScreen(vm, PaddingValues(), {}, {}, {}, {}) }
            waitFor(Money.format(total))
            png("accounts-text-${percent(scale)}")
            assertWhole(Money.format(total))
        }
    }

    @Test fun settingsOffersTheTascaThemeAndVioletStaysTheDefault() = runDesktopComposeUiTest(phoneWidth, phoneHeight) {
        val vm = AppViewModel(ledger(), tempSettings())
        assertEquals(ColorTheme.VIOLET, vm.colors.value)
        show(vm, ThemeMode.LIGHT, 1f) { SettingsScreen(vm, NoPlatform, {}, {}) }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Tasca"))
        onNodeWithText("Tasca").performClick()
        assertEquals(ColorTheme.TASCA, vm.colors.value)
    }

    /** Secondary text, text on the accent colour and the accent as text on dialogs all meet WCAG's 4.5:1 for body text. */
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
        }
    }

    /** Home in every colour theme but Wallpaper, which needs the phone's wallpaper, and Settings' theme choices: pictures only. */
    @Test fun picturesOfTheColourThemes() {
        if (shots == null) return
        for (theme in ColorTheme.entries.filter { it != ColorTheme.WALLPAPER }) {
            for (mode in if (theme.darkOnly) listOf(ThemeMode.DARK) else listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                runDesktopComposeUiTest(phoneWidth, phoneHeight) {
                    val vm = viewModel(theme)
                    show(vm, mode, 1f) { HomeScreen(vm, PaddingValues(), {}, {}, {}) }
                    waitFor(Money.format(spent))
                    png("home-${theme.name.lowercase()}-${mode.name.lowercase()}")
                }
            }
        }
        // Tall enough for the whole of Settings in one picture.
        runDesktopComposeUiTest(phoneWidth, 5200) {
            val vm = viewModel(ColorTheme.VIOLET)
            show(vm, ThemeMode.LIGHT, 1f) { SettingsScreen(vm, NoPlatform, {}, {}) }
            waitFor("Violet")
            png("settings-themes")
        }
    }

    private object NoPlatform : Platform {
        @Composable override fun rememberReceiptScanner(onStart: () -> Unit, onResult: (ReceiptScan?) -> Unit): () -> Unit = {}
        @Composable override fun rememberImportPicker(onPicked: (read: () -> ByteArray) -> Unit): () -> Unit = {}
        @Composable override fun rememberExportPicker(onPicked: (write: suspend (ByteArray) -> Boolean) -> Unit): (String) -> Unit = {}
        @Composable override fun rememberNotificationAsk(onDenied: () -> Unit): NotificationAsk = NotificationAsk(allowed = { true }, ask = {})
    }
}
