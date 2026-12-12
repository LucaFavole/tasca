package app.tasca

import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.data.pillars
import app.tasca.domain.AccountRole
import app.tasca.domain.Confidence
import app.tasca.domain.Pillar
import app.tasca.domain.PillarSource
import app.tasca.domain.Spending
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The pillars as the app reads them from its database, on the plan's worked example. Amounts are made up. */
class PillarsDataTest {
    private val ledger = inMemoryLedger()
    private val today = LocalDate(2026, 12, 12)

    @AfterTest fun close() = ledger.close()

    private fun cash(r: app.tasca.domain.PillarsResult, name: String) =
        r.sources.map { it.source }.filterIsInstance<PillarSource.Cash>().single { it.name == name }

    @Test fun theWorkedExampleSortsAsThePlanSaysWithoutATradesFee() = runTest {
        ledger.seedPillars(today)
        // A sale's fee from Main, put back into Main's opening balance: it is neither spending nor a habit of Main's.
        val fees = ledger.dao.upsertCategory(Category(name = Defaults.FEES, kind = CategoryKind.EXPENSE, color = 0, icon = "other"))
        val main = ledger.dao.accounts().single { it.name == "Main" }
        ledger.saveAccount(main.copy(initialCents = main.initialCents + 900_00))
        ledger.dao.insertTxns(listOf(Txn(kind = TxnKind.EXPENSE, amountCents = 900_00, date = LocalDate(2026, 11, 20), accountId = main.id, categoryId = fees)))

        val r = ledger.dao.pillars(today).first()
        assertEquals(Spending(1_950_00, 6), r.spending)
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY, Confidence.SURE, 85, 0), cash(r, "Main").role)
        assertEquals(AccountRole(AccountRole.Kind.SAVINGS, Confidence.SURE, 15, 6), cash(r, "Savings").role)
        assertEquals(listOf(5_850_00L, 11_700_00L, 0L, 22_800_00L), Pillar.entries.map { r.amount(it) })
        assertEquals(7_450_00, r.idleCents, "Planned expenses have no goals yet, so what Savings has left is idle")
        assertEquals(47_800_00, r.totalCents)
    }
}
