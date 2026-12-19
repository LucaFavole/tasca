package app.tasca

import app.tasca.data.Account
import app.tasca.data.CategoryKind
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.StatsRange
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

/** The app left open across the end of a month: Stats and the budgets move to the new one when it comes back. */
class NewMonthTest {
    private val now = today().yearMonth
    private val next = now.plus(1, DateTimeUnit.MONTH)

    @Test fun statsMovesToTheNewMonthUnlessPickedByHand() {
        val vm = AppViewModel(inMemoryLedger(), tempSettings())
        assertEquals(StatsRange.last(6, now), vm.statsRange.value)
        assertEquals(now, vm.statsMonth.value)

        vm.newDay(next.firstDay)
        assertEquals(StatsRange.last(6, next), vm.statsRange.value)
        assertEquals(next, vm.statsMonth.value)
        vm.newDay(next.lastDay)
        assertEquals(StatsRange.last(6, next), vm.statsRange.value, "a new day in the same month moves nothing")

        val picked = StatsRange(now.minus(3, DateTimeUnit.MONTH), now.minus(1, DateTimeUnit.MONTH))
        vm.statsRange.value = picked
        vm.statsMonth.value = now
        vm.newDay(next.plus(1, DateTimeUnit.MONTH).firstDay)
        assertEquals(picked, vm.statsRange.value)
        assertEquals(now, vm.statsMonth.value)
    }

    @Test fun aRangePickedByHandStillReadsTheNewMonth() = runBlocking {
        val ledger = inMemoryLedger()
        ledger.ensureSeeded()
        val main = ledger.dao.accounts().first().id
        val food = ledger.dao.categories().first { it.kind == CategoryKind.EXPENSE && it.name == "Alimentari" }.id
        ledger.dao.insertTxns(listOf(Txn(kind = TxnKind.EXPENSE, amountCents = 1_000, date = next.firstDay, accountId = main, categoryId = food)))
        val vm = AppViewModel(ledger, tempSettings())
        vm.statsRange.value = StatsRange(now.minus(3, DateTimeUnit.MONTH), now.minus(1, DateTimeUnit.MONTH))
        val stats = launch { vm.statsCategories.collect {} }

        vm.newDay(next.firstDay)
        withTimeout(10_000) { vm.statsCategories.first { rows -> rows.any { it.month == next.toString() } } }
        stats.cancel()
    }

    @Test fun budgetsCountEveryAccountAndMoveToTheNewMonth() = runBlocking {
        val ledger = inMemoryLedger()
        ledger.ensureSeeded()
        val main = ledger.dao.accounts().first().id
        val card = ledger.saveAccount(Account(name = "Card", color = 0))
        val food = ledger.dao.categories().first { it.kind == CategoryKind.EXPENSE && it.name == "Alimentari" }.id
        fun spend(cents: Long, account: Long) = Txn(kind = TxnKind.EXPENSE, amountCents = cents, date = today(), accountId = account, categoryId = food)
        ledger.dao.insertTxns(listOf(spend(1_000, main), spend(500, card)))
        val vm = AppViewModel(ledger, tempSettings())
        // Home looks at one account; the budgets still count both.
        vm.selectedAccount.value = main
        val plan = launch { vm.monthBudgetSpend.collect {} }

        val spent = withTimeout(10_000) { vm.monthBudgetSpend.first { it.isNotEmpty() } }
        assertEquals(1_500, spent.single { it.categoryId == food }.totalCents)
        vm.newDay(next.firstDay)
        withTimeout(10_000) { vm.monthBudgetSpend.first { it.isEmpty() } }
        plan.cancel()
    }
}
