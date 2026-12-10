package app.tasca

import app.tasca.data.Account
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import app.tasca.data.Holding
import app.tasca.data.HoldingPoint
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
import app.tasca.io.Xlsx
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
        val ids = fill()
        assertTrue(ledger.storePoint(day))

        val accounts = ledger.dao.balances().first()
        val headline = NetWorth.of(accounts, Portfolio.of(ledger.dao.holdings(), ledger.dao.quotes().associateBy { it.symbol }))
        // The Total is 90 + 2,000 + 25 €. The ETF is worth 10 × 193.5 $ × 0.9 = 1,741.50 € for 1,500 € paid; the fund counts at cost.
        val point = NetWorthPoint(day, NetWorth(cashCents = 41_500, investedCents = 170_000, gainCents = 24_150))
        assertEquals(listOf(point), ledger.dao.points())
        assertEquals(headline, point.figures, "the figures on top of Accounts")
        assertEquals(194_150, point.figures.valueCents, "Investments on Accounts")
        assertEquals("Net worth" to point.figures.netWorthCents, ledger.figureOf(WidgetFigure.NetWorth, accounts))
        assertEquals(
            listOf(
                HoldingPoint(day, ids.broker, "NEW.MI", "New fund", 2.0, 20_000, 20_000, priced = false),
                HoldingPoint(day, ids.broker, "VWRA.L", "All-World", 10.0, 150_000, 174_150, priced = true),
            ),
            ledger.dao.holdingPoints(),
        )
    }

    @Test fun aDayKeepsItsFirstPointWhateverChangesLater() = runTest {
        val ids = fill()
        assertTrue(ledger.storePoint(day))
        val first = ledger.dao.points() to ledger.dao.holdingPoints()

        ledger.dao.upsertQuotes(listOf(Quote("VWRA.L", 250.0, 193.5, "USD", 0.9, 1)))
        ledger.dao.deleteHolding(ledger.dao.holdings().first { it.symbol == "NEW.MI" }.id)
        val home = ledger.dao.categories().single().id
        ledger.dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = 4_000, date = day.plus(-3, DateTimeUnit.DAY), accountId = ids.main, categoryId = home))

        assertFalse(ledger.storePoint(day), "taken twice in a day")
        assertEquals(first, ledger.dao.points() to ledger.dao.holdingPoints(), "the first values stay, and a back-dated entry changes nothing")
        assertTrue(ledger.storePoint(nextDay))
        // The Total loses the back-dated 40 €, the fund is gone, and the ETF is worth 10 × 250 $ × 0.9 = 2,250 €.
        assertEquals(NetWorth(57_500, 150_000, 75_000), ledger.dao.points().last().figures)
        assertEquals(listOf("VWRA.L"), ledger.dao.holdingPoints().filter { it.date == nextDay }.map { it.symbol })
    }

    @Test fun nothingIsStoredWhileTascaHoldsNothing() = runTest {
        ledger.ensureSeeded()
        assertFalse(ledger.storePoint(day))
        assertEquals(emptyList(), ledger.dao.points())

        val main = ledger.dao.accounts().single()
        ledger.saveAccount(main.copy(initialCents = 500))
        assertTrue(ledger.storePoint(day), "an opening balance is something to show")
        assertEquals(listOf(NetWorthPoint(day, NetWorth(500, 0, 0))), ledger.dao.points())
        assertEquals(emptyList(), ledger.dao.holdingPoints())
    }

    @Test fun eraseAllClearsThePoints() = runTest {
        fill()
        ledger.storePoint(day)
        ledger.eraseAll()
        assertEquals(emptyList(), ledger.dao.points())
        assertEquals(emptyList(), ledger.dao.holdingPoints())
    }

    @Test fun anAccountWhoseHoldingsAreInAPointIsHiddenNotRemoved() = runTest {
        val trial = ledger.saveAccount(Account(name = "Trial", color = 0))
        ledger.dao.upsertHolding(Holding(accountId = trial, symbol = "X.MI", name = "X", quantity = 1.0, investedCents = 1_000))
        ledger.storePoint(day)
        ledger.dao.deleteHolding(ledger.dao.holdings().single().id)

        ledger.deleteAccount(trial)
        assertEquals(listOf(true), ledger.dao.accounts().map { it.deleted })
        assertEquals(listOf(trial), ledger.dao.holdingPoints().map { it.accountId })
    }

    @Test fun theDailySheetsHaveLiteralHeaders() = runTest {
        fill()
        ledger.storePoint(day)
        val sheets = ledger.exportBook("EUR")

        val points = sheets.single { it.name == "Net worth by day" }
        assertEquals(listOf("Day", "Cash not invested", "Invested at cost", "Gain or loss", "Net worth"), points.rows[1].map { (it as Cell.Text).value })
        assertEquals(listOf(Cell.Date(day), Cell.Num(415.0), Cell.Num(1_700.0), Cell.Num(241.5), Cell.Num(2_356.5)), points.rows[2])

        val holdings = sheets.single { it.name == "Investments by day" }
        assertEquals(
            listOf("Day", "Account", "Account code", "Symbol", "Name", "Shares", "Total paid", "Market value"),
            holdings.rows[1].map { (it as Cell.Text).value },
        )
        assertEquals(
            listOf(Cell.Date(day), Cell.Text("Broker"), Cell.Text("A2"), Cell.Text("NEW.MI"), Cell.Text("New fund"), Cell.Num(2.0), Cell.Num(200.0), Cell.Empty),
            holdings.rows[2],
            "a holding with no price has no market value",
        )
    }

    /** Each holding row with the code of its account in place of the id, which differs between phones. */
    private suspend fun Ledger.recordedHoldings() = dao.accounts().associate { it.id to it.code }.let { codes ->
        dao.holdingPoints().map { codes.getValue(it.accountId) to it.copy(accountId = 0) }
    }

    @Test fun aBackupBringsThePointsBackAndKeepsTheDaysThePhoneHas() = runTest {
        fill()
        ledger.storePoint(day)
        ledger.dao.upsertQuotes(listOf(Quote("VWRA.L", 200.0, 193.5, "USD", 0.9, 1)))
        ledger.storePoint(nextDay)
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(ledger.exportBook("EUR"))))
        assertEquals(emptyList(), parsed.problems)
        assertEquals(1, parsed.rows.size, "the daily sheets are not read as transactions")

        val phone = inMemoryLedger()
        try {
            phone.saveAccount(Account(name = "Main", color = 0, initialCents = 7_000))
            phone.storePoint(nextDay)
            phone.import(parsed)

            assertEquals(
                listOf(NetWorthPoint(day, NetWorth(41_500, 170_000, 24_150)), NetWorthPoint(nextDay, NetWorth(7_000, 0, 0))),
                phone.dao.points(),
                "the day the phone has keeps its own point",
            )
            assertEquals(ledger.recordedHoldings().filter { it.second.date == day }, phone.recordedHoldings())
            assertEquals(listOf("A1", "A2", "A3"), phone.dao.accounts().sortedBy { it.id }.map { it.code })
        } finally {
            phone.close()
        }
    }
}
