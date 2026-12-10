package app.tasca

import app.tasca.data.Account
import app.tasca.data.CategoryKind
import app.tasca.data.Closing
import app.tasca.data.Defaults
import app.tasca.data.Holding
import app.tasca.data.Ledger
import app.tasca.data.NetWorth
import app.tasca.data.NetWorthPoint
import app.tasca.data.Portfolio
import app.tasca.data.Quote
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.data.WidgetFigure
import app.tasca.data.figureOf
import app.tasca.io.Cell
import app.tasca.io.LedgerSheets
import app.tasca.io.Sheet
import app.tasca.io.Xlsx
import app.tasca.ui.importMessage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NetWorthPointTest {
    private val ledger = inMemoryLedger()
    private val day = LocalDate(2026, 12, 10)
    private val nextDay = day.plus(1, DateTimeUnit.DAY)

    @AfterTest fun close() = ledger.close()

    private class Ids(val main: Long, val broker: Long)

    /**
     * Main with cash and one expense; Broker with an ETF priced in dollars, held in two lots, and a fund with no price
     * yet; a deleted account with money left, which the Total still counts.
     */
    private suspend fun fill(): Ids {
        val main = ledger.saveAccount(Account(name = "Main", color = 0, initialCents = 10_000))
        val broker = ledger.saveAccount(Account(name = "Broker", color = 0, initialCents = 200_000))
        ledger.saveAccount(Account(name = "Old", color = 0, initialCents = 2_500, deleted = true))
        val home = ledger.dao.upsertCategory(Defaults.category("Casa", CategoryKind.EXPENSE, 0))
        ledger.dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = 1_000, date = day, accountId = main, categoryId = home))
        for (lot in 1..2) ledger.dao.upsertHolding(Holding(accountId = broker, symbol = "VWRA.L", name = "All-World", quantity = 5.0, investedCents = 75_000))
        ledger.dao.upsertHolding(Holding(accountId = broker, symbol = "NEW.MI", name = "New fund", quantity = 2.0, investedCents = 20_000))
        ledger.dao.upsertQuotes(listOf(Quote("VWRA.L", 193.5, 192.5, "USD", 0.9, 0)))
        return Ids(main, broker)
    }

    @Test fun aPointIsWhatAccountsAndTheNetWorthWidgetShow() = runTest {
        fill()
        assertTrue(ledger.storePoint(day))

        val accounts = ledger.dao.balances().first()
        val headline = NetWorth.of(accounts, Portfolio.of(ledger.dao.holdings(), ledger.dao.quotes().associateBy { it.symbol }))
        // The Total is 90 + 2,000 + 25 €. The ETF is worth 10 × 193.5 $ × 0.9 = 1,741.50 € for 1,500 € paid; the fund counts at cost.
        val point = NetWorthPoint(day, NetWorth(cashCents = 41_500, investedCents = 170_000, gainCents = 24_150))
        assertEquals(listOf(point), ledger.dao.points())
        assertEquals(headline, point.figures, "the figures on top of Accounts")
        assertEquals(194_150, point.figures.valueCents, "Investments on Accounts")
        assertEquals("Net worth" to point.figures.netWorthCents, ledger.figureOf(WidgetFigure.NetWorth, accounts))
    }

    @Test fun aDayKeepsItsFirstPointWhateverChangesLater() = runTest {
        val ids = fill()
        assertTrue(ledger.storePoint(day))
        val first = ledger.dao.points()

        ledger.dao.upsertQuotes(listOf(Quote("VWRA.L", 250.0, 193.5, "USD", 0.9, 1)))
        ledger.dao.deleteHolding(ledger.dao.holdings().first { it.symbol == "NEW.MI" }.id)
        val home = ledger.dao.categories().single().id
        ledger.dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = 4_000, date = day.plus(-3, DateTimeUnit.DAY), accountId = ids.main, categoryId = home))

        assertFalse(ledger.storePoint(day), "taken twice in a day")
        assertEquals(first, ledger.dao.points(), "the first values stay, and a back-dated entry changes nothing")
        assertTrue(ledger.storePoint(nextDay))
        // The Total loses the back-dated 40 €, the fund is gone, and the ETF is worth 10 × 250 $ × 0.9 = 2,250 €.
        assertEquals(NetWorth(57_500, 150_000, 75_000), ledger.dao.points().last().figures)
    }

    @Test fun nothingIsStoredWhileTascaHoldsNothing() = runTest {
        ledger.ensureSeeded()
        assertFalse(ledger.storePoint(day))
        assertEquals(emptyList(), ledger.dao.points())

        val main = ledger.dao.accounts().single()
        ledger.saveAccount(main.copy(initialCents = 500))
        assertTrue(ledger.storePoint(day), "an opening balance is something to show")
        assertEquals(listOf(NetWorthPoint(day, NetWorth(500, 0, 0))), ledger.dao.points())
    }

    @Test fun eraseAllClearsThePoints() = runTest {
        fill()
        ledger.storePoint(day)
        ledger.eraseAll()
        assertEquals(emptyList(), ledger.dao.points())
    }

    @Test fun mergingAnInvestmentAccountAfterAPointKeepsTheTotal() = runTest {
        val ids = fill()
        ledger.storePoint(day)
        val before = ledger.dao.balances().first()

        ledger.deleteAccount(ids.broker, Closing.MergeInto(ids.main))
        val after = ledger.dao.balances().first()
        assertEquals(before.sumOf { it.balanceCents }, after.sumOf { it.balanceCents })
        assertEquals(listOf("Main" to 209_000L, "Old" to 2_500L), after.map { it.name to it.balanceCents }, "Broker is gone, its money in Main")
        assertEquals(listOf(ids.main), ledger.dao.holdings().map { it.accountId }.distinct())
        assertEquals(1, ledger.dao.points().size, "the day's point stays as it was")
    }

    @Test fun theDailySheetHasALiteralHeader() = runTest {
        fill()
        ledger.storePoint(day)
        val sheet = ledger.exportBook("EUR").single { it.name == "Net worth by day" }
        assertEquals(listOf("Day", "Cash not invested", "Invested at cost", "Gain or loss", "Net worth"), sheet.rows[1].map { (it as Cell.Text).value })
        assertEquals(listOf(Cell.Date(day), Cell.Num(415.0), Cell.Num(1_700.0), Cell.Num(241.5), Cell.Num(2_356.5)), sheet.rows[2])
    }

    /** The "Net worth by day" sheet alone, as a corrected history would come, with one row for each of [days]. */
    private fun pointsOnly(vararg days: Pair<LocalDate, NetWorth>) = LedgerSheets.read(Xlsx.read(Xlsx.write(listOf(Sheet(
        "Net worth by day",
        listOf(listOf("Day", "Cash not invested", "Invested at cost", "Gain or loss", "Net worth").map { Cell.Text(it) }) +
            days.map { (date, f) ->
                listOf(Cell.Date(date), Cell.Num(f.cashCents / 100.0), Cell.Num(f.investedCents / 100.0), Cell.Num(f.gainCents / 100.0), Cell.Empty)
            },
    )))))

    /** Everything the phone holds besides its points, to tell that an import of points alone changed none of it. */
    private suspend fun Ledger.allButPoints() = listOf(dao.accounts(), dao.allTxns(), dao.categories(), dao.holdings(), dao.quotes(), dao.allRecurring(), dao.budgets(), dao.funds())

    @Test fun aWorkbookOfNetWorthDaysAloneReplacesTheDaysItHasAndTouchesNothingElse() = runTest {
        fill()
        ledger.storePoint(day)
        ledger.storePoint(nextDay)
        val before = ledger.allButPoints()
        val parsed = pointsOnly(
            LocalDate(2026, 1, 31) to NetWorth(100_000, 500_000, 25_050),
            LocalDate(2026, 2, 28) to NetWorth(120_000, 500_000, -1_000),
            day to NetWorth(100, 0, 0),
        )
        assertEquals(emptyList(), parsed.problems, "a file with no transactions but net worth days is missing nothing")

        val result = ledger.import(parsed)
        assertEquals(Triple(2, 1, 0), Triple(result.newPoints, result.replacedPoints, result.unchangedPoints))
        assertEquals(
            listOf(
                NetWorthPoint(LocalDate(2026, 1, 31), NetWorth(100_000, 500_000, 25_050)),
                NetWorthPoint(LocalDate(2026, 2, 28), NetWorth(120_000, 500_000, -1_000)),
                NetWorthPoint(day, NetWorth(100, 0, 0)),
                NetWorthPoint(nextDay, NetWorth(41_500, 170_000, 24_150)),
            ),
            ledger.dao.points(),
            "the file's day replaces the phone's, and a day not in the file stays",
        )
        assertEquals(before, ledger.allButPoints())
        assertEquals(
            "Imported 0 (0 already present). New: 0 accounts, 0 categories. Net worth: 2 days added, 1 replaced",
            importMessage(result, parsed.problems.size),
        )
    }

    @Test fun aBackupBringsThePointsBackAndImportingItAgainChangesNothing() = runTest {
        fill()
        ledger.storePoint(day)
        ledger.dao.upsertQuotes(listOf(Quote("VWRA.L", 200.0, 193.5, "USD", 0.9, 1)))
        ledger.storePoint(nextDay)
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(ledger.exportBook("EUR"))))
        assertEquals(emptyList(), parsed.problems)
        assertEquals(1, parsed.rows.size, "the daily sheet is not read as transactions")
        val recorded = listOf(NetWorthPoint(day, NetWorth(41_500, 170_000, 24_150)), NetWorthPoint(nextDay, NetWorth(41_500, 170_000, 30_000)))
        assertEquals(recorded, ledger.dao.points())

        val phone = inMemoryLedger()
        try {
            phone.saveAccount(Account(name = "Main", color = 0, initialCents = 7_000))
            phone.storePoint(nextDay)
            val first = phone.import(parsed)
            assertEquals(recorded, phone.dao.points(), "the backup's days, its next day in place of the phone's own")
            assertEquals(Triple(1, 1, 0), Triple(first.newPoints, first.replacedPoints, first.unchangedPoints))
            assertEquals(listOf("A1", "A2", "A3"), phone.dao.accounts().sortedBy { it.id }.map { it.code })

            val again = phone.import(parsed)
            assertEquals(recorded, phone.dao.points())
            assertEquals(Triple(0, 0, 2), Triple(again.newPoints, again.replacedPoints, again.unchangedPoints))
            assertTrue(importMessage(again, 0).endsWith(". Net worth: 2 days unchanged"), importMessage(again, 0))
        } finally {
            phone.close()
        }
    }
}
