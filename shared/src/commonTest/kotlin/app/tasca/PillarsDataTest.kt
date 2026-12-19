package app.tasca

import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import app.tasca.data.TradeRole
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.data.pillars
import app.tasca.domain.AccountRole
import app.tasca.domain.Pillar
import app.tasca.domain.PillarPrefs
import app.tasca.domain.PillarTargets
import app.tasca.domain.RentChoice
import app.tasca.domain.Target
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

    /** What the pillars read from Settings, as a fresh phone has it unless a test says otherwise. */
    private fun prefs(rent: RentChoice = RentChoice.Guessed, default: Long? = null, targets: PillarTargets = PillarTargets(), spending: Long? = null) =
        PillarPrefs(rent, default, targets, spending)

    private fun cash(r: app.tasca.domain.PillarsResult, name: String) =
        r.sources.map { it.source }.filterIsInstance<PillarSource.Cash>().single { it.name == name }

    @Test fun theWorkedExampleSortsAsThePlanSaysWithoutATradesFee() = runTest {
        ledger.seedPillars(today)
        // A sale's fee from Main, put back into Main's opening balance: it isn't spending.
        val fees = ledger.dao.upsertCategory(Category(name = Defaults.FEES, kind = CategoryKind.EXPENSE, color = 0, icon = "other", trade = TradeRole.FEES))
        val main = ledger.dao.accounts().single { it.name == "Main" }
        ledger.saveAccount(main.copy(initialCents = main.initialCents + 900_00))
        ledger.dao.insertTxns(listOf(Txn(kind = TxnKind.EXPENSE, amountCents = 900_00, date = LocalDate(2026, 11, 20), accountId = main.id, categoryId = fees)))

        val r = ledger.dao.pillars(today, prefs()).first()
        assertEquals(Spending(1_950_00, 6), r.spending)
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY), cash(r, "Main").role, "the first in the list")
        assertEquals(AccountRole(AccountRole.Kind.OTHER), cash(r, "Savings").role)
        assertEquals(listOf(5_850_00L, 11_700_00L, 0L, 22_800_00L), Pillar.entries.map { r.amount(it) })
        assertEquals(7_450_00, r.idleCents, "Planned expenses have no goals yet, so what Savings has left is idle")
        assertEquals(47_800_00, r.totalCents)
    }

    @Test fun theDefaultAccountForExpensesIsTheEverydayOne() = runTest {
        ledger.seedPillars(today)
        val savings = ledger.dao.accounts().single { it.name == "Savings" }.id
        val r = ledger.dao.pillars(today, prefs(default = savings)).first()
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY, fromSettings = true), cash(r, "Savings").role)
        assertEquals(AccountRole(AccountRole.Kind.OTHER), cash(r, "Main").role)
        assertEquals(listOf(5_850_00L, 11_700_00L, 0L, 22_800_00L), Pillar.entries.map { r.amount(it) }, "the totals don't change")
    }

    @Test fun rentPaidInTwoOfTheMonthsIsAveragedOverAllSix() = runTest {
        ledger.seedPillars(today)
        // 1.200 € of rent from Main in September and November, put back into Main's opening balance.
        val home = ledger.dao.categories().single { it.kind == CategoryKind.EXPENSE && it.name == "Casa" }.id
        val main = ledger.dao.accounts().single { it.name == "Main" }
        ledger.saveAccount(main.copy(initialCents = main.initialCents + 2_400_00))
        ledger.dao.insertTxns(
            listOf(LocalDate(2026, 9, 5), LocalDate(2026, 11, 5)).map {
                Txn(kind = TxnKind.EXPENSE, amountCents = 1_200_00, date = it, accountId = main.id, categoryId = home)
            },
        )
        assertEquals(Spending(2_350_00, 6, rentCents = 400_00), ledger.dao.pillars(today, prefs()).first().spending, "Casa is the rent the recap guesses")
        assertEquals(Spending(1_950_00, 6), ledger.dao.pillars(today, prefs(rent = RentChoice.NoRent)).first().spending, "as plain spending, the middle month has no rent")
    }

    @Test fun aTypedMonthlySpendingAndTypedTargetsReplaceTheOnesFromTheExpenses() = runTest {
        ledger.seedPillars(today)
        val targets = PillarTargets(Target.Months(2), Target.Amount(9_000_00))
        val r = ledger.dao.pillars(today, prefs(targets = targets, spending = 2_500_00)).first()
        assertEquals(Spending(2_500_00, 0, typed = true), r.spending)
        assertEquals(mapOf(Pillar.LIQUIDITY to 5_000_00L, Pillar.EMERGENCY to 9_000_00L, Pillar.PLANNED to 0L), r.targets)
    }
}
