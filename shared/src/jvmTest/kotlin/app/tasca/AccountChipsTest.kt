package app.tasca

import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewModelScope
import app.tasca.data.Account
import app.tasca.data.CategoryKind
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.ShowAmounts
import app.tasca.ui.screens.EditTxnScreen
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test

/** A transaction opened on an account far along the line of account chips shows that chip, picked. Made-up data. */
@OptIn(ExperimentalTestApi::class)
class AccountChipsTest {
    private val ledger = inMemoryLedger { _, _ -> error("offline") }.also { runBlocking { it.ensureSeeded() } }
    private val vm = AppViewModel(ledger, tempSettings())

    @AfterTest fun close() {
        vm.viewModelScope.cancel()
        ledger.close()
    }

    @Test fun aTransactionOnTheLastAccountShowsItsChip() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val txn = runBlocking {
            val last = (1..8).map { ledger.saveAccount(Account(name = "Account $it", color = 0)) }.last()
            val category = ledger.dao.categories().first { it.kind == CategoryKind.EXPENSE }.id
            ledger.dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = 1_250, date = today(), accountId = last, categoryId = category))
        }
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, 1f)) {
                TascaTheme(ThemeMode.LIGHT) { Surface { ShowAmounts { EditTxnScreen(vm, NoPlatform, txn) {} } } }
            }
        }
        waitFor("Edit transaction")
        val picked = hasText("Account 8") and isSelected()
        waitUntil(conditionDescription = "the chip of Account 8 is shown", timeoutMillis = 5_000) {
            runCatching { onNode(picked).assertIsDisplayed() }.isSuccess
        }
        png("account-chips-last-account")
    }
}
