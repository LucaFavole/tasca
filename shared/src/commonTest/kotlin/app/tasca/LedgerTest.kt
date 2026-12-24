package app.tasca

import app.tasca.data.Account
import app.tasca.data.Budget
import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Closing
import app.tasca.data.Defaults
import app.tasca.data.Fund
import app.tasca.data.FundProfile
import app.tasca.data.LookThrough
import app.tasca.data.Holding
import app.tasca.data.Recurring
import app.tasca.data.TradeRole
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.data.TypedDetails
import app.tasca.domain.Frequency
import app.tasca.domain.Pillars
import app.tasca.domain.TradeSide
import app.tasca.io.AccountSheetRow
import app.tasca.io.Config
import app.tasca.io.FundSheetRow
import app.tasca.io.LedgerSheets
import app.tasca.io.ParsedWorkbook
import app.tasca.io.RecurringSheetRow
import app.tasca.io.SheetRow
import app.tasca.io.Xlsx
import app.tasca.ui.importMessage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LedgerTest {
    private val ledger = inMemoryLedger()
    private val dao = ledger.dao

    @AfterTest fun close() = ledger.close()

    private suspend fun balances() = dao.balances().first().associate { it.name to it.balanceCents }

    private suspend fun expenseCategory(name: String) = dao.categories().first { it.kind == CategoryKind.EXPENSE && it.name == name }.id

    private val day = LocalDate(2026, 10, 9)

    private val rows = listOf(
        SheetRow(TxnKind.EXPENSE, day, "Main", null, "Alimentari", 1_000, "spesa"),
        SheetRow(TxnKind.INCOME, day, "Main", null, "Stipendio", 5_000, ""),
        SheetRow(TxnKind.TRANSFER, day, "Main", "Risparmi", null, 2_000, ""),
        SheetRow(TxnKind.EXPENSE, day, "Risparmi", null, "Svago", 300, ""),
    )

    @Test fun seedingHappensOnce() = runTest {
        ledger.ensureSeeded()
        ledger.ensureSeeded()
        assertEquals(listOf("Main" to "A1"), dao.accounts().map { it.name to it.code })
        assertEquals(Defaults.categories().size, dao.categories().size)
    }

    @Test fun importGivesBalancesAndAddsNothingTheSecondTime() = runTest {
        ledger.ensureSeeded()
        val book = LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(rows, "EUR", Config(accounts = listOf(AccountSheetRow("Main", 10_000, false)))))))
        val first = ledger.import(book)
        assertEquals(4, first.added)
        assertEquals(1, first.newAccounts)
        assertEquals(mapOf("Main" to 12_000L, "Risparmi" to 1_700L), balances())
        val second = ledger.import(book)
        assertEquals(0, second.added)
        assertEquals(4, second.skipped)
        assertEquals(mapOf("Main" to 12_000L, "Risparmi" to 1_700L), balances())
    }

    @Test fun aFailingImportLeavesNothingBehind() = runTest {
        ledger.ensureSeeded()
        val broken = ParsedWorkbook(listOf(SheetRow(TxnKind.EXPENSE, day, "Nuovo conto", null, "Nuova categoria", 0)), emptyList())
        assertFailsWith<IllegalArgumentException> { ledger.import(broken) }
        assertEquals(listOf("Main"), dao.accounts().map { it.name })
        assertFalse(dao.categories().any { it.name == "Nuova categoria" })
    }

    /** A name and a code that point at one account leave a transfer, or a regular one, out; the rest of the file comes in. */
    @Test fun aTransferToItsOwnAccountIsLeftOutInsteadOfAbortingTheImport() = runTest {
        ledger.ensureSeeded()
        val giro = RecurringSheetRow("Giro", TxnKind.TRANSFER, 1_000, "Main", null, "Altro conto", "A1", null, Frequency.MONTHLY, 1, day, null, 0, true)
        val book = ParsedWorkbook(
            listOf(
                SheetRow(TxnKind.TRANSFER, day, "Main", "Conto", null, 500, "", null, "A1"),
                SheetRow(TxnKind.EXPENSE, day, "Main", null, "Svago", 300, ""),
            ),
            emptyList(),
            Config(recurring = listOf(giro)),
        )
        val result = ledger.import(book)
        assertEquals(1, result.added)
        assertEquals(2, result.rejected)
        assertEquals(listOf(TxnKind.EXPENSE), dao.allTxns().map { it.kind })
        assertEquals(emptyList(), dao.allRecurring())
        assertTrue(importMessage(result, 0).startsWith("Imported 1 (0 already present, 2 rows unreadable)"), importMessage(result, 0))
    }

    /** An expense's To account, which a hand-edited file can hold, is ignored, so the payment posts when it is due. */
    @Test fun aRegularExpenseWithAToAccountImportsWithoutOne() = runTest {
        ledger.ensureSeeded()
        val rent = RecurringSheetRow("Affitto", TxnKind.EXPENSE, 1_000, "Main", null, "Altro conto", null, "Casa", Frequency.MONTHLY, 1, day, null, 0, true)
        val result = ledger.import(ParsedWorkbook(emptyList(), emptyList(), Config(recurring = listOf(rent))))
        assertEquals(1, result.newRecurring)
        assertEquals(0, result.newAccounts, "no account is made for it")
        assertEquals(listOf(null), dao.allRecurring().map { it.toAccountId })
        assertEquals(1, ledger.postDueRecurring(day))
        assertEquals(listOf(TxnKind.EXPENSE), dao.allTxns().map { it.kind })
    }

    @Test fun duePaymentsArePostedOnce() = runTest {
        ledger.ensureSeeded()
        val main = dao.accounts().single().id
        dao.upsertRecurring(Recurring(
            name = "Affitto", kind = TxnKind.EXPENSE, amountCents = 1_000, accountId = main, categoryId = expenseCategory("Casa"),
            frequency = Frequency.MONTHLY, startDate = LocalDate(2026, 8, 15),
        ))
        assertEquals(3, ledger.postDueRecurring(LocalDate(2026, 10, 15)))
        assertEquals(0, ledger.postDueRecurring(LocalDate(2026, 10, 15)))
        assertEquals(3, dao.allRecurring().single().posted)
        assertEquals(listOf(LocalDate(2026, 10, 15), LocalDate(2026, 9, 15), LocalDate(2026, 8, 15)), dao.allTxns().map { it.date }.sortedDescending())
    }

    @Test fun anEditSavedAfterAPaymentPostedMeanwhileNeverPostsItAgain() = runTest {
        ledger.ensureSeeded()
        val main = dao.accounts().single().id
        val id = dao.upsertRecurring(Recurring(
            name = "Affitto", kind = TxnKind.EXPENSE, amountCents = 1_000, accountId = main, categoryId = expenseCategory("Casa"),
            frequency = Frequency.MONTHLY, startDate = LocalDate(2026, 10, 15),
        ))
        ledger.postDueRecurring(LocalDate(2026, 10, 15))
        val opened = dao.recurring(id)!!
        // The edit screen stays open until the app comes back on the day the next payment is due.
        assertEquals(1, ledger.postDueRecurring(LocalDate(2026, 11, 15)))
        ledger.saveRecurring(opened.copy(amountCents = 1_200))
        assertEquals(0, ledger.postDueRecurring(LocalDate(2026, 11, 15)))
        assertEquals(listOf(1_000L, 1_000L), dao.allTxns().map { it.amountCents })
        assertEquals(LocalDate(2026, 12, 15), dao.recurring(id)!!.nextDate)
    }

    @Test fun deletingAnAccountInUseHidesItAndPausesItsPayments() = runTest {
        ledger.ensureSeeded()
        val unused = ledger.saveAccount(Account(name = "Vuoto", color = 0))
        val used = ledger.saveAccount(Account(name = "Usato", color = 0))
        assertEquals(listOf("A1", "A2", "A3"), dao.accounts().map { it.code })
        dao.upsertRecurring(Recurring(
            name = "Palestra", kind = TxnKind.EXPENSE, amountCents = 3_000, accountId = used, categoryId = expenseCategory("Attività fisica"),
            frequency = Frequency.MONTHLY, startDate = LocalDate(2026, 1, 1),
        ))
        ledger.postDueRecurring(LocalDate(2026, 1, 1))
        ledger.deleteAccount(unused)
        ledger.deleteAccount(used)
        assertEquals(listOf("Main" to false, "Usato" to true), dao.accounts().map { it.name to it.deleted })
        assertFalse(dao.allRecurring().single().active)
    }

    private suspend fun total() = dao.balances().first().sumOf { it.balanceCents }

    private suspend fun tripInDebt(): Pair<Long, Long> {
        ledger.ensureSeeded()
        val main = dao.accounts().single().id
        val trip = ledger.saveAccount(Account(name = "Viaggio", color = 0))
        dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = 45_000, date = day, accountId = trip, categoryId = expenseCategory("Viaggi")))
        return main to trip
    }

    @Test fun closingAnAccountInDebtPaysItFromAnotherAndKeepsTheTotal() = runTest {
        val (main, trip) = tripInDebt()
        val before = total()
        ledger.deleteAccount(trip, Closing.Settle(main), day)
        assertEquals(mapOf("Main" to -45_000L, "Viaggio" to 0L), balances())
        assertEquals(before, total())
        assertTrue(dao.accounts().first { it.id == trip }.deleted)
        val paid = dao.allTxns().single { it.kind == TxnKind.TRANSFER }
        assertEquals(listOf(main, trip, 45_000L), listOf(paid.accountId, paid.toAccountId, paid.amountCents))
    }

    @Test fun closingAnAccountWithMoneyLeftMovesItToAnother() = runTest {
        ledger.ensureSeeded()
        val main = dao.accounts().single().id
        val jar = ledger.saveAccount(Account(name = "Salvadanaio", color = 0, initialCents = 3_000))
        ledger.deleteAccount(jar, Closing.Settle(main), day)
        assertEquals(mapOf("Main" to 3_000L, "Salvadanaio" to 0L), balances())
        assertEquals(jar, dao.allTxns().single().accountId)
    }

    @Test fun aBalanceLeftByAnEarlierDeleteCanBeWrittenOff() = runTest {
        val (_, trip) = tripInDebt()
        ledger.deleteAccount(trip)
        assertEquals(-45_000L, total(), "an account deleted with no closing keeps its balance in the Total")
        ledger.deleteAccount(trip, Closing.WriteOff, day)
        assertEquals(0L, total())
        assertEquals(mapOf("Main" to 0L, "Viaggio" to 0L), balances())
        assertTrue(dao.accounts().first { it.id == trip }.deleted)
        assertEquals(listOf(45_000L), dao.allTxns().map { it.amountCents }, "its expense stays in the history")
    }

    @Test fun mergingMovesEverythingAndDropsTheTransfersBetweenTheTwo() = runTest {
        val (main, trip) = tripInDebt()
        val card = ledger.saveAccount(Account(name = "Carta", color = 0))
        dao.upsertAccount(dao.accounts().first { it.id == trip }.copy(initialCents = 10_000))
        val salary = dao.categories().first { it.kind == CategoryKind.INCOME && it.name == "Stipendio" }.id
        dao.upsertTxn(Txn(kind = TxnKind.INCOME, amountCents = 5_000, date = day, accountId = trip, categoryId = salary))
        dao.upsertTxn(Txn(kind = TxnKind.TRANSFER, amountCents = 8_000, date = day, accountId = main, toAccountId = trip))
        dao.upsertTxn(Txn(kind = TxnKind.TRANSFER, amountCents = 2_000, date = day, accountId = trip, toAccountId = card))
        dao.upsertRecurring(Recurring(
            name = "Hotel", kind = TxnKind.EXPENSE, amountCents = 1_000, accountId = trip, categoryId = expenseCategory("Viaggi"),
            frequency = Frequency.MONTHLY, startDate = LocalDate(2027, 1, 1),
        ))
        dao.upsertRecurring(Recurring(
            name = "Ricarica", kind = TxnKind.TRANSFER, amountCents = 1_000, accountId = main, toAccountId = trip,
            frequency = Frequency.MONTHLY, startDate = LocalDate(2027, 1, 1),
        ))
        dao.upsertHolding(Holding(accountId = trip, symbol = "SPYY.DE", name = "SPDR ACWI", quantity = 1.0, investedCents = 1_000))
        val before = balances()
        val total = total()

        ledger.deleteAccount(trip, Closing.MergeInto(main), day)

        assertEquals(mapOf("Main" to before.getValue("Main") + before.getValue("Viaggio"), "Carta" to 2_000L), balances())
        assertEquals(total, total())
        assertEquals(listOf("Main", "Carta"), dao.accounts().map { it.name }, "the merged account goes")
        assertEquals(
            setOf(Triple(TxnKind.EXPENSE, main, null), Triple(TxnKind.INCOME, main, null), Triple(TxnKind.TRANSFER, main, card)),
            dao.allTxns().map { Triple(it.kind, it.accountId, it.toAccountId) }.toSet(),
        )
        assertEquals(listOf("Hotel" to main), dao.allRecurring().map { it.name to it.accountId })
        assertTrue(dao.allRecurring().single().active)
        assertEquals(main, dao.holdings().single().accountId)
    }

    @Test fun aSaleBooksFeeTaxAndGain() = runTest {
        ledger.ensureSeeded()
        val main = dao.accounts().single().id
        dao.upsertHolding(Holding(accountId = main, symbol = "SPYY.DE", name = "SPDR ACWI", quantity = 10.0, investedCents = 150_000))
        val holding = dao.holdings().single().id
        ledger.trade(holding, TradeSide.SELL, 4.0, 180.0, 100, 312, day)
        assertEquals(6.0, dao.holding(holding)!!.quantity, 1e-9)
        val booked = dao.allTxns().map { Triple(it.kind, it.amountCents, it.note) }.toSet()
        assertEquals(
            setOf(
                Triple(TxnKind.EXPENSE, 100L, "Sell SPDR ACWI"),
                Triple(TxnKind.EXPENSE, 312L, "Tax on SPDR ACWI"),
                Triple(TxnKind.INCOME, 12_000L, "Sold SPDR ACWI"),
            ),
            booked,
        )
        assertTrue(dao.categories().map { it.name }.containsAll(listOf("Commissioni", "Tasse", "Plusvalenze")))
        assertEquals(
            mapOf("Commissioni" to TradeRole.FEES, "Tasse" to TradeRole.TAX),
            dao.categories().filter { it.trade != null }.associate { it.name to it.trade },
        )
    }

    @Test fun tradesBookIntoTheirOwnCategoriesAndLeaveTheUsersAlone() = runTest {
        ledger.ensureSeeded()
        val main = dao.accounts().single().id
        val own = dao.upsertCategory(Category(name = "Commissioni", kind = CategoryKind.EXPENSE, color = 0, icon = "other"))
        dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = 200, date = day, accountId = main, categoryId = own, note = "Canone conto"))
        dao.upsertHolding(Holding(accountId = main, symbol = "SPYY.DE", name = "SPDR ACWI", quantity = 10.0, investedCents = 150_000))
        val holding = dao.holdings().single().id

        ledger.trade(holding, TradeSide.SELL, 4.0, 100.0, 100, 0, day)
        ledger.trade(holding, TradeSide.BUY, 1.0, 100.0, 50, 0, day)

        val fees = dao.categories().single { it.trade == TradeRole.FEES }
        assertEquals("Commissioni investimenti", fees.name)
        assertEquals(listOf(100L, 50L), dao.allTxns().filter { it.categoryId == fees.id }.map { it.amountCents }.sortedDescending())
        assertEquals(listOf(200L), dao.allTxns().filter { it.categoryId == own }.map { it.amountCents })
        val losses = dao.categories().single { it.trade == TradeRole.LOSSES }
        assertEquals("Minusvalenze", losses.name)
        assertEquals(setOf(fees.id, losses.id), Pillars.tradeCategories(dao.categories()), "the user's own Commissioni stays spending")
    }

    @Test fun aBackupFromBeforeTradeRolesGivesThemOnlyToCategoriesTradesAloneUsed() = runTest {
        ledger.ensureSeeded()
        val trades = listOf(
            SheetRow(TxnKind.EXPENSE, day, "Main", null, "Commissioni", 100, "Buy SPDR ACWI"),
            SheetRow(TxnKind.EXPENSE, day, "Main", null, "Commissioni", 120, "Sell SPDR ACWI"),
            SheetRow(TxnKind.EXPENSE, day, "Main", null, "Tasse", 312, "Tax on SPDR ACWI"),
            SheetRow(TxnKind.EXPENSE, day, "Main", null, "Tasse", 5_000, "IMU"),
            SheetRow(TxnKind.EXPENSE, day, "Main", null, "Minusvalenze", 9_000, "Sold SPDR ACWI"),
        )
        ledger.import(LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(trades, "EUR")))))
        assertEquals(
            mapOf("Commissioni" to TradeRole.FEES, "Minusvalenze" to TradeRole.LOSSES),
            dao.categories().filter { it.trade != null }.associate { it.name to it.trade },
            "Tasse also holds the user's own IMU, so it stays theirs",
        )
    }

    @Test fun aBackupsRegularPaymentKeepsItsCategoryTheUsers() = runTest {
        ledger.ensureSeeded()
        val tax = listOf(SheetRow(TxnKind.EXPENSE, day, "Main", null, "Tasse", 312, "Tax on SPDR ACWI"))
        val f24 = RecurringSheetRow("F24", TxnKind.EXPENSE, 10_000, "Main", null, null, null, "Tasse", Frequency.YEARLY, 1, day, null, 0, true)
        ledger.import(LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(tax, "EUR", Config(recurring = listOf(f24)))))))
        assertEquals(listOf(null), dao.categories().filter { it.name == "Tasse" }.map { it.trade })
    }

    @Test fun aBackupKeepsTheTradeRoleOfARenamedCategory() = runTest {
        ledger.ensureSeeded()
        dao.upsertCategory(Category(name = "Spese broker", kind = CategoryKind.EXPENSE, color = 0, icon = "other", trade = TradeRole.FEES))
        val backup = Xlsx.write(ledger.exportBook("EUR"))

        val restored = inMemoryLedger()
        try {
            restored.ensureSeeded()
            restored.import(LedgerSheets.read(Xlsx.read(backup)))
            assertEquals(listOf("Spese broker"), restored.dao.categories().filter { it.trade == TradeRole.FEES }.map { it.name })
        } finally {
            restored.close()
        }
    }

    @Test fun restoringABackupFromBeforeAMergeAndACategoryDeleteAddsNoRowTwice() = runTest {
        ledger.ensureSeeded()
        ledger.import(LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(rows, "EUR")))))
        val backup = Xlsx.write(ledger.exportBook("EUR"))
        val main = dao.accounts().first { it.name == "Main" }.id
        ledger.deleteAccount(dao.accounts().first { it.name == "Risparmi" }.id, Closing.MergeInto(main), day)
        ledger.deleteCategory(expenseCategory("Svago"), expenseCategory("Altro"))
        assertEquals(3, dao.allTxns().size, "the merge dropped the transfer between the two")

        val result = ledger.import(LedgerSheets.read(Xlsx.read(backup)))
        assertEquals(3, result.skipped, "the Svago expense, now in Main and Altro, among them")
        // The merged account comes back with the transfer the merge dropped, a limit left to fix by hand.
        assertEquals(1, result.added)
        assertEquals(1, dao.allTxns().count { it.kind == TxnKind.TRANSFER })
    }

    @Test fun aFileFromElsewhereKeepsRowsLikeTheOnesOnThePhone() = runTest {
        ledger.ensureSeeded()
        ledger.saveAccount(Account(name = "Contanti", color = 0))
        val phone = listOf(
            SheetRow(TxnKind.EXPENSE, day, "Main", null, "Alimentari", 2_000, ""),
            SheetRow(TxnKind.EXPENSE, day, "Main", null, "Caffè", 150, "caffè"),
        )
        ledger.import(LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(phone, "EUR")))))
        val cash = listOf(
            SheetRow(TxnKind.EXPENSE, day, "Main", null, "Svago", 2_000, ""),
            SheetRow(TxnKind.EXPENSE, day, "Contanti", null, "Caffè", 150, "caffè"),
        )
        val result = ledger.import(LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(cash, "EUR")))))
        assertEquals(2 to 0, result.added to result.skipped, "their category and account were on the phone already")
    }

    @Test fun twoRowsAlikeButForTheirAccountAreBothKept() = runTest {
        ledger.ensureSeeded()
        val coffee = SheetRow(TxnKind.EXPENSE, day, "Main", null, "Caffè", 150, "caffè")
        ledger.import(LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(listOf(coffee), "EUR")))))
        val result = ledger.import(LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(listOf(coffee, coffee.copy(account = "Risparmi")), "EUR")))))
        assertEquals(1 to 1, result.added to result.skipped)
        assertEquals(2, dao.allTxns().size)
    }

    @Test fun aBackupRestoresIntoAnEmptyLedger() = runTest {
        ledger.ensureSeeded()
        ledger.import(LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(rows, "EUR")))))
        val main = dao.accounts().first { it.name == "Main" }.id
        dao.upsertRecurring(Recurring(
            name = "Affitto", kind = TxnKind.EXPENSE, amountCents = 80_000, accountId = main, categoryId = expenseCategory("Casa"),
            frequency = Frequency.MONTHLY, startDate = LocalDate(2026, 1, 25), posted = 9,
        ))
        dao.upsertBudget(Budget(expenseCategory("Svago"), 20_000))
        val backup = Xlsx.write(ledger.exportBook("EUR", mapOf("currency" to "EUR")))

        val restored = inMemoryLedger()
        try {
            restored.ensureSeeded()
            val result = restored.import(LedgerSheets.read(Xlsx.read(backup)))
            assertTrue(result.fresh)
            assertEquals(balances(), restored.dao.balances().first().associate { it.name to it.balanceCents })
            assertEquals(listOf("Affitto" to 9), restored.dao.allRecurring().map { it.name to it.posted })
            assertEquals(listOf(20_000L), restored.dao.budgets().map { it.monthlyCents })
        } finally {
            restored.close()
        }
    }

    @Test fun aBackupRestoresAnAccountWithNoTransactions() = runTest {
        ledger.ensureSeeded()
        ledger.saveAccount(Account(name = "Savings", color = 0, initialCents = 500_000))
        val backup = Xlsx.write(ledger.exportBook("EUR"))

        val restored = inMemoryLedger()
        try {
            restored.ensureSeeded()
            restored.import(LedgerSheets.read(Xlsx.read(backup)))
            assertEquals(listOf("Main" to 0L, "Savings" to 500_000L), restored.dao.balances().first().map { it.name to it.balanceCents })
        } finally {
            restored.close()
        }
    }

    /** Savings in the emergency fund, an overnight fund left out and counted as cash, a world fund in planned expenses. */
    private suspend fun choosePillars() {
        ledger.ensureSeeded()
        ledger.saveAccount(Account(name = "Savings", color = 0, initialCents = 500_000))
        ledger.saveAccount(Account(name = "Broker", color = 0, initialCents = 300_000))
        val ids = dao.accounts().associate { it.name to it.id }
        dao.setAccountPillar(ids.getValue("Savings"), 2)
        dao.upsertHolding(Holding(0, ids.getValue("Broker"), "XEON.DE", "Overnight", 10.0, 100_000, pillar = 0))
        dao.upsertHolding(Holding(0, ids.getValue("Broker"), "SWDA.MI", "World", 2.0, 200_000, pillar = 3))
        ledger.setCashLike("XEON.DE", true)
    }

    @Test fun aFreshPhoneRestoringABackupGetsEveryPillarChoice() = runTest {
        choosePillars()
        val backup = Xlsx.write(ledger.exportBook("EUR"))

        val phone = inMemoryLedger()
        try {
            phone.ensureSeeded()
            phone.import(LedgerSheets.read(Xlsx.read(backup)))
            assertEquals(mapOf("Main" to null, "Savings" to 2, "Broker" to null), phone.dao.accounts().associate { it.name to it.pillar })
            assertEquals(mapOf("XEON.DE" to 0, "SWDA.MI" to 3), phone.dao.holdings().associate { it.symbol to it.pillar })
            assertEquals(TypedDetails(cashLike = true), phone.dao.fund("XEON.DE")!!.typed)
        } finally {
            phone.close()
        }
    }

    @Test fun aRestoreFillsOnlyThePillarChoicesThePhoneLeftAutomatic() = runTest {
        choosePillars()
        val backup = Xlsx.write(ledger.exportBook("EUR"))
        val ids = dao.accounts().associate { it.name to it.id }
        val holdings = dao.holdings().associate { it.symbol to it.id }
        dao.setAccountPillar(ids.getValue("Savings"), 1)
        dao.setHoldingPillar(holdings.getValue("SWDA.MI"), null)
        ledger.setCashLike("XEON.DE", false)

        ledger.import(LedgerSheets.read(Xlsx.read(backup)))
        assertEquals(1, dao.accounts().single { it.name == "Savings" }.pillar, "the phone's own choice stays")
        assertEquals(mapOf("XEON.DE" to 0, "SWDA.MI" to 3), dao.holdings().associate { it.symbol to it.pillar }, "the one on Auto takes the file's")
        assertEquals(false, dao.fund("XEON.DE")!!.typed.cashLike)
        assertEquals(2, dao.holdings().size, "nothing added twice")
    }

    @Test fun anAccountEditedFromItsBalanceRowKeepsItsPillar() = runTest {
        choosePillars()
        // The Accounts screen edits what the balances query gives it, as here.
        val savings = dao.balanceList().single { it.name == "Savings" }
        ledger.saveAccount(savings.toAccount().copy(name = "Rainy day", initialCents = 600_000))
        assertEquals(2, dao.accounts().single { it.name == "Rainy day" }.pillar)
    }

    @Test fun resetToAutomaticClearsEveryChoiceButTheFundDetails() = runTest {
        choosePillars()
        ledger.saveFundDetails("SWDA.MI", TypedDetails(0.2))
        ledger.resetPillarChoices()
        assertTrue(dao.accounts().all { it.pillar == null })
        assertTrue(dao.holdings().all { it.pillar == null })
        assertEquals(listOf("SWDA.MI" to TypedDetails(0.2), "XEON.DE" to TypedDetails()), dao.funds().map { it.symbol to it.typed }.sortedBy { it.first })
    }

    @Test fun theUsersFundDetailsAreSavedForTheSymbolAndChecked() = runTest {
        val yahoo = FundProfile(type = "ETF", yahooTerPct = 0.2, fetchedAt = 1)
        dao.upsertFund(Fund("SWDA.MI", yahoo))
        ledger.saveFundDetails("SWDA.MI", TypedDetails(0.12, "IE00B4L5Y983"))
        ledger.saveFundDetails("VWCE.DE", TypedDetails(0.19))
        assertEquals(
            listOf(Fund("SWDA.MI", yahoo, typed = TypedDetails(0.12, "IE00B4L5Y983")), Fund("VWCE.DE", typed = TypedDetails(0.19))),
            dao.funds(),
        )
        assertFailsWith<IllegalArgumentException> { ledger.saveFundDetails("SWDA.MI", TypedDetails(-0.1)) }
        assertFailsWith<IllegalArgumentException> { ledger.saveFundDetails("SWDA.MI", TypedDetails(250.0)) }
        assertFailsWith<IllegalArgumentException> { ledger.saveFundDetails("SWDA.MI", TypedDetails(0.1, "IE00B4L5Y984")) }
        assertEquals(TypedDetails(0.12, "IE00B4L5Y983"), dao.fund("SWDA.MI")!!.typed)
    }

    @Test fun anotherIsinDropsTheDataOfTheOldOne() = runTest {
        val look = LookThrough(name = "World", countries = mapOf("US" to 1.0), fetchedAt = 1)
        dao.upsertFund(Fund("SWDA.MI", extraEtf = look, matchedIsin = "IE00B4L5Y983"))
        ledger.saveFundDetails("SWDA.MI", TypedDetails(0.2, "IE00B4L5Y983"))
        assertEquals(look, dao.fund("SWDA.MI")!!.extraEtf, "the same ISIN keeps it")
        ledger.saveFundDetails("SWDA.MI", TypedDetails(0.2, "IE00BK5BQT80"))
        assertEquals(LookThrough(), dao.fund("SWDA.MI")!!.extraEtf)
        assertEquals("IE00BK5BQT80", dao.fund("SWDA.MI")!!.isin)
    }

    @Test fun theIsinPickedWhenAddingFillsInOnlyAnEmptyOne() = runTest {
        ledger.rememberIsin("VWCE.DE", " ie00bk5bqt80 ")
        assertEquals(TypedDetails(isin = "IE00BK5BQT80"), dao.fund("VWCE.DE")!!.typed)
        ledger.rememberIsin("VWCE.DE", "IE00B4L5Y983")
        ledger.rememberIsin("SWDA.MI", "not an isin")
        assertEquals(listOf(Fund("VWCE.DE", typed = TypedDetails(isin = "IE00BK5BQT80"))), dao.funds())
        dao.upsertFund(Fund("SWDA.MI", typed = TypedDetails(0.2), matchedIsin = "IE00BK5BQT80"))
        ledger.rememberIsin("SWDA.MI", "IE00B4L5Y983")
        assertEquals("IE00B4L5Y983", dao.fund("SWDA.MI")!!.isin, "a picked ISIN beats a matched one")
    }

    @Test fun aRestoredRejectionDropsTheSameMatch() = runTest {
        val look = LookThrough(name = "Hedged", countries = mapOf("US" to 1.0), fetchedAt = 1)
        dao.upsertFund(Fund("MWRD.MI", extraEtf = look, matchedIsin = "IE000H7PE775"))
        ledger.import(ParsedWorkbook(emptyList(), emptyList(), Config(funds = listOf(FundSheetRow("MWRD.MI", TypedDetails(rejectedIsin = "IE000H7PE775"))))))
        assertEquals(Fund("MWRD.MI", typed = TypedDetails(rejectedIsin = "IE000H7PE775")), dao.fund("MWRD.MI"))
    }

    @Test fun fundDetailsRestoreOnlyWhatThePhoneHasNotSet() = runTest {
        ledger.ensureSeeded()
        ledger.saveFundDetails("SWDA.MI", TypedDetails(0.2))
        ledger.saveFundDetails("VWCE.DE", TypedDetails(0.19, "IE00BK5BQT80"))
        dao.upsertFund(Fund("XDWD.DE", matchedIsin = "IE00BJ0KDQ92"))
        dao.upsertFund(Fund("ENEL.MI", FundProfile(type = "EQUITY", country = "Italy", fetchedAt = 1)))
        val backup = Xlsx.write(ledger.exportBook("EUR"))
        assertEquals(
            listOf(FundSheetRow("SWDA.MI", TypedDetails(0.2)), FundSheetRow("VWCE.DE", TypedDetails(0.19, "IE00BK5BQT80"))),
            LedgerSheets.read(Xlsx.read(backup)).config.funds,
            "the fetched data and a matched ISIN are found again, not backed up, so a restore never makes a match the user's",
        )

        val phone = inMemoryLedger()
        try {
            phone.ensureSeeded()
            phone.saveFundDetails("SWDA.MI", TypedDetails(0.12, "IE00B4L5Y983"))
            phone.saveFundDetails("VWCE.DE", TypedDetails(isin = "IE00B3RBWM25"))
            phone.import(LedgerSheets.read(Xlsx.read(backup)))
            assertEquals(
                listOf(
                    Fund("SWDA.MI", typed = TypedDetails(0.12, "IE00B4L5Y983")),
                    Fund("VWCE.DE", typed = TypedDetails(0.19, "IE00B3RBWM25")),
                ),
                phone.dao.funds(),
            )
        } finally {
            phone.close()
        }
    }

    @Test fun erasingLeavesAnEmptyLedgerThatSeedsAgain() = runTest {
        ledger.ensureSeeded()
        ledger.import(LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(rows, "EUR")))))
        ledger.saveFundDetails("SWDA.MI", TypedDetails(0.2))
        ledger.eraseAll()
        assertEquals(emptyList(), dao.allTxns())
        assertEquals(emptyList(), dao.funds())
        assertEquals(emptyList(), dao.accounts())
        ledger.ensureSeeded()
        assertEquals(listOf("Main"), dao.accounts().map { it.name })
    }
}
