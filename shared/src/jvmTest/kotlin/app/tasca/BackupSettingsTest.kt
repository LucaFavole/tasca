package app.tasca

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import app.tasca.data.Ledger
import app.tasca.data.TxnKind
import app.tasca.domain.RentChoice
import app.tasca.ui.AppViewModel
import app.tasca.ui.DefaultAccounts
import app.tasca.ui.Prefs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/**
 * The month recap's rent category and the default accounts go in the backup's Settings sheet and come back on a phone
 * with no data yet, by the category's name and the accounts' codes, since ids differ there. Names are made up.
 */
@OptIn(ExperimentalTestApi::class)
class BackupSettingsTest {
    /** The seeded accounts and categories, then those made by hand, in order. */
    private fun ledger(accounts: List<String> = emptyList(), categories: List<String> = emptyList()): Ledger = inMemoryLedger().also { l ->
        runBlocking {
            l.ensureSeeded()
            accounts.forEachIndexed { i, name -> l.saveAccount(Defaults.account(name, i + 1)) }
            categories.forEachIndexed { i, name -> l.dao.upsertCategory(Defaults.category(name, CategoryKind.EXPENSE, i)) }
        }
    }

    private fun Ledger.account(name: String) = runBlocking { dao.accounts().first { it.name == name }.id }

    private fun Ledger.category(name: String) = runBlocking { dao.categories().first { it.name == name && it.kind == CategoryKind.EXPENSE }.id }

    /**
     * [from]'s backup restored onto [to], a phone with no transactions: the view model there once the restore is done,
     * and the settings file once it satisfies [restored].
     */
    private fun ComposeUiTest.restore(from: AppViewModel, to: Ledger, restored: (Prefs) -> Boolean): Pair<AppViewModel, Prefs> {
        val backup = AtomicReference<ByteArray?>()
        from.exportExcel { backup.set(it); true }
        waitUntil(timeoutMillis = 10_000) { backup.get() != null }
        val settings = tempSettings()
        val vm = AppViewModel(to, settings)
        val restore = vm.importExcel { backup.get()!! }
        waitUntil(timeoutMillis = 10_000) { restore.isCompleted }
        return vm to runBlocking { withTimeout(10_000) { settings.prefs.first(restored) } }
    }

    @Test fun thePickedRentAndTheDefaultAccountsComeBack() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val phone = ledger(accounts = listOf("Carta", "Risparmi"), categories = listOf("Garage"))
        val from = AppViewModel(phone, tempSettings()).apply {
            setRentChoice(RentChoice.Picked(phone.category("Garage")))
            setDefaultAccount(TxnKind.EXPENSE, phone.account("Carta"))
            setDefaultAccount(TxnKind.INCOME, phone.account("Risparmi"))
        }
        // An account and a category made before the restore, so that the restored ones get other ids than on [phone].
        val fresh = ledger(accounts = listOf("Contanti"), categories = listOf("Palestra"))
        runBlocking { fresh.dao.upsertAccount(fresh.dao.accounts().first { it.name == "Contanti" }.copy(code = "A9")) }

        val (vm, prefs) = restore(from, fresh) { it.rent is RentChoice.Picked && it.defaultAccounts.expense != null && it.defaultAccounts.income != null }

        assertEquals(RentChoice.Picked(fresh.category("Garage")), prefs.rent)
        val accounts = DefaultAccounts(fresh.account("Carta"), fresh.account("Risparmi"))
        assertEquals(accounts, prefs.defaultAccounts)
        assertEquals(accounts, vm.defaultAccounts.value)
        assertNotEquals(phone.category("Garage"), fresh.category("Garage"), "the category's id differs on the new phone")
        assertNotEquals(phone.account("Carta"), fresh.account("Carta"), "the account's id differs on the new phone")
    }

    @Test fun noRentComesBackAndUnchosenAccountsStayAutomatic() = runDesktopComposeUiTest(PHONE_WIDTH, PHONE_HEIGHT) {
        val from = AppViewModel(ledger(), tempSettings()).apply { setRentChoice(RentChoice.NoRent) }
        val (vm, prefs) = restore(from, ledger()) { it.rent == RentChoice.NoRent }
        assertEquals(DefaultAccounts(), prefs.defaultAccounts)
        assertEquals(DefaultAccounts(), vm.defaultAccounts.value, "nothing was set once the restore was done")
    }

    @Test fun aRentCategoryThatIsGoneIsGuessedAndAnUnknownNameIsSkipped() {
        val phone = ledger(categories = listOf("Garage"))
        val categories = runBlocking { phone.dao.categories() }
        val garage = phone.category("Garage")
        assertEquals("Garage", RentChoice.Picked(garage).encode(categories))
        assertEquals("guessed", RentChoice.Picked(garage + 100).encode(categories))
        assertEquals("none", RentChoice.NoRent.encode(categories))
        assertEquals(RentChoice.Picked(garage), RentChoice.decode("garage", categories))
        assertEquals(RentChoice.Guessed, RentChoice.decode("guessed", categories))
        assertNull(RentChoice.decode("Cantina", categories))
    }
}
