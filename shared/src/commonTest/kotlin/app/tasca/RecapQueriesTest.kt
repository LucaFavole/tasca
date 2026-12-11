package app.tasca

import app.tasca.data.Account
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
import kotlin.test.assertNull

/** The two queries behind the recap's last page: the month's biggest expense, and its days with spending. Amounts are made up. */
class RecapQueriesTest {
    private val ledger = inMemoryLedger()
    private val from = LocalDate(2026, 11, 1)
    private val to = LocalDate(2026, 11, 30)

    @AfterTest fun close() = ledger.close()

    /** November in two accounts: rent, a loss on a sale, two expenses of the same size, pay; and October's bigger expense. */
    private suspend fun seed(): Triple<Long, Long, Long> {
        val main = ledger.saveAccount(Account(name = "Main", color = 0))
        val card = ledger.saveAccount(Account(name = "Carta", color = 0))
        fun expense(name: String) = Category(name = name, kind = CategoryKind.EXPENSE, color = 0, icon = "other")
        val casa = ledger.dao.upsertCategory(expense("Casa"))
        val losses = ledger.dao.upsertCategory(expense("Minusvalenze"))
        val food = ledger.dao.upsertCategory(expense("Alimentari"))
        val fun_ = ledger.dao.upsertCategory(expense("Svago"))
        val pay = ledger.dao.upsertCategory(Category(name = "Stipendio", kind = CategoryKind.INCOME, color = 0, icon = "work"))
        ledger.dao.insertTxns(
            listOf(
                Txn(kind = TxnKind.EXPENSE, amountCents = 70_000, date = LocalDate(2026, 11, 1), accountId = main, categoryId = casa),
                Txn(kind = TxnKind.EXPENSE, amountCents = 90_000, date = LocalDate(2026, 11, 2), accountId = main, categoryId = losses),
                Txn(kind = TxnKind.EXPENSE, amountCents = 5_000, date = LocalDate(2026, 11, 20), accountId = main, categoryId = food, note = "Spesa"),
                Txn(kind = TxnKind.EXPENSE, amountCents = 5_000, date = LocalDate(2026, 11, 5), accountId = card, categoryId = fun_),
                Txn(kind = TxnKind.EXPENSE, amountCents = 1_000, date = LocalDate(2026, 11, 20), accountId = card, categoryId = food),
                Txn(kind = TxnKind.INCOME, amountCents = 250_000, date = LocalDate(2026, 11, 27), accountId = main, categoryId = pay),
                Txn(kind = TxnKind.EXPENSE, amountCents = 200_000, date = LocalDate(2026, 10, 31), accountId = main, categoryId = food),
            ),
        )
        return Triple(casa, losses, food)
    }

    @Test fun theBiggestExpenseLeavesOutTheGivenCategoriesAndTakesTheEarliestOfATie() = runTest {
        val (casa, losses, _) = seed()
        val biggest = ledger.dao.biggestExpense(from, to, listOf(casa, losses)).first()!!
        assertEquals(5_000, biggest.amountCents)
        assertEquals(LocalDate(2026, 11, 5), biggest.date, "the earlier of two of the same size, in either account")
        assertEquals("Svago", biggest.categoryName)
        assertEquals("", biggest.note)

        assertEquals(90_000, ledger.dao.biggestExpense(from, to, emptyList()).first()!!.amountCents, "with nothing left out, the loss")
        assertEquals(70_000, ledger.dao.biggestExpense(from, to, listOf(losses)).first()!!.amountCents, "with only losses left out, the rent")
    }

    @Test fun noExpenseInTheMonthHasNoBiggest() = runTest {
        seed()
        assertNull(ledger.dao.biggestExpense(LocalDate(2026, 12, 1), LocalDate(2026, 12, 31), emptyList()).first())
    }

    @Test fun spendingDaysAreTheMonthsDaysWithAnExpenseOutsideTheGivenCategories() = runTest {
        val (casa, losses, _) = seed()
        val days = ledger.dao.spendingDays(from, to, listOf(losses)).first()
        assertEquals(listOf(1, 5, 20), days.map { it.day }, "rent counts, the loss and the pay don't, and the 20th once")
        assertEquals(listOf(1, 2, 5, 20), ledger.dao.spendingDays(from, to, emptyList()).first().map { it.day })
        assertEquals(listOf(5, 20), ledger.dao.spendingDays(from, to, listOf(casa, losses)).first().map { it.day })
    }
}
