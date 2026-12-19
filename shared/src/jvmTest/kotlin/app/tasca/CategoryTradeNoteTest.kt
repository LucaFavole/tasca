package app.tasca

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.TradeRole
import app.tasca.ui.AppViewModel
import app.tasca.ui.screens.CategoriesScreen
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import kotlin.test.Test

/** A category that trades book into says so in its edit dialog, the only place its role shows. PNGs only with -Pscreenshots=<folder>. */
@OptIn(ExperimentalTestApi::class)
class CategoryTradeNoteTest {
    private fun viewModel(): AppViewModel {
        val ledger = inMemoryLedger { _, _ -> error("offline") }
        runBlocking {
            ledger.ensureSeeded()
            ledger.dao.upsertCategory(Category(name = "Commissioni", kind = CategoryKind.EXPENSE, color = 0, icon = "other", trade = TradeRole.FEES))
        }
        return AppViewModel(ledger, tempSettings())
    }

    private fun ComposeUiTest.categories(vm: AppViewModel, mode: ThemeMode) = setContent {
        CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, 1f)) {
            TascaTheme(mode, vm.colors.value) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { CategoriesScreen(vm) {} }
            }
        }
    }

    private fun ComposeUiTest.edit(name: String) {
        waitFor(name)
        onNode(hasText(name) and hasClickAction()).performClick()
        waitFor("Edit category")
    }

    @Test fun aCategoryTradesBookIntoSaysSoAndNoOtherDoes() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        categories(viewModel(), ThemeMode.LIGHT)
        edit("Commissioni")
        onNodeWithText("Trades book their fees here.").assertExists()
        onNodeWithText("Cancel").performClick()
        edit("Casa")
        onNodeWithText("Trades book their fees here.").assertDoesNotExist()
    }

    @Test fun screenshots() {
        assumeTrue("only with -Pscreenshots", shots != null)
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
            categories(viewModel(), mode)
            edit("Commissioni")
            waitForIdle()
            png("category-trade-note-${mode.name.lowercase()}")
        }
    }
}
