package app.tasca

import app.tasca.data.Account
import app.tasca.data.AccountHabit
import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The query the pillars read the accounts' roles from: what each paid, and in how many months money was moved in. Amounts are made up. */
class AccountHabitsTest {
    private val ledger = inMemoryLedger()
    private val from = LocalDate(2026, 6, 1)
    private val to = LocalDate(2026, 11, 30)

    @AfterTest fun close() = ledger.close()

    @Test fun eachAccountHasItsExpensesOutsideTheGivenCategoriesAndItsMonthsWithATransferIn() = runTest {
        val main = ledger.saveAccount(Account(name = "Main", color = 0))
        val savings = ledger.saveAccount(Account(name = "Savings", color = 0))
        val old = ledger.saveAccount(Account(name = "Old", color = 0, deleted = true))
        val empty = ledger.saveAccount(Account(name = "Empty", color = 0))
        fun category(name: String, kind: CategoryKind = CategoryKind.EXPENSE) = Category(name = name, kind = kind, color = 0, icon = "other")
        val food = ledger.dao.upsertCategory(category("Alimentari"))
        val fees = ledger.dao.upsertCategory(category("Commissioni"))
        val pay = ledger.dao.upsertCategory(category("Stipendio", CategoryKind.INCOME))
        fun expense(account: Long, cents: Long, date: LocalDate, category: Long = food) =
            Txn(kind = TxnKind.EXPENSE, amountCents = cents, date = date, accountId = account, categoryId = category)
        fun transfer(date: LocalDate, into: Long = savings) =
            Txn(kind = TxnKind.TRANSFER, amountCents = 300_00, date = date, accountId = main, toAccountId = into)
        ledger.dao.insertTxns(
            listOf(
                expense(main, 100_00, LocalDate(2026, 7, 3)),
                expense(main, 200_00, LocalDate(2026, 8, 3)),
                expense(main, 50_00, LocalDate(2026, 11, 3), fees),
                expense(main, 999_00, LocalDate(2026, 5, 31)),
                expense(main, 999_00, LocalDate(2026, 12, 1)),
                expense(savings, 30_00, LocalDate(2026, 10, 30)),
                expense(old, 400_00, LocalDate(2026, 6, 1)),
                transfer(LocalDate(2026, 7, 5)),
                transfer(LocalDate(2026, 7, 20)),
                transfer(LocalDate(2026, 9, 1)),
                transfer(LocalDate(2026, 11, 30)),
                transfer(LocalDate(2026, 5, 31)),
                transfer(LocalDate(2026, 12, 1)),
                Txn(kind = TxnKind.INCOME, amountCents = 2_000_00, date = LocalDate(2026, 8, 27), accountId = savings, categoryId = pay),
            ),
        )

        assertEquals(
            listOf(AccountHabit(main, 300_00, 0), AccountHabit(savings, 30_00, 3), AccountHabit(old, 400_00, 0), AccountHabit(empty, 0, 0)),
            ledger.dao.accountHabits(from, to, listOf(fees)).first(),
            "two transfers in July count as one month; pay isn't a transfer; the days on the edges count, those past them don't",
        )
        assertEquals(350_00, ledger.dao.accountHabits(from, to, emptyList()).first().first { it.accountId == main }.spentCents, "with nothing left out, the fee")
    }
}
