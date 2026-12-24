package app.tasca

import app.tasca.data.CategoryKind
import app.tasca.data.TradeRole
import app.tasca.data.TxnKind
import app.tasca.data.TypedDetails
import app.tasca.domain.Frequency
import app.tasca.io.AccountSheetRow
import app.tasca.io.BudgetSheetRow
import app.tasca.io.CategorySheetRow
import app.tasca.io.Cell
import app.tasca.io.Config
import app.tasca.io.FundSheetRow
import app.tasca.io.GoalSheetRow
import app.tasca.io.HoldingSheetRow
import app.tasca.io.LedgerSheets
import app.tasca.io.RecurringSheetRow
import app.tasca.io.Sheet
import app.tasca.io.SheetRow
import app.tasca.io.Xlsx
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

class ExcelTest {
    private val rows = listOf(
        SheetRow(TxnKind.EXPENSE, LocalDate(2026, 10, 9), "Main", null, "Attività fisica", 9000, "scarpe & <calze>"),
        SheetRow(TxnKind.EXPENSE, LocalDate(2026, 10, 9), "Main", null, "Attività fisica", 9000, "scarpe & <calze>"),
        SheetRow(TxnKind.INCOME, LocalDate(2026, 9, 27), "risparmi", null, "Stipendio", 180000, ""),
        SheetRow(TxnKind.TRANSFER, LocalDate(2026, 9, 27), "risparmi", "TR investimenti", null, 50000, "inv"),
    )

    @Test fun exportThenImportGivesBackTheSameRows() {
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(rows, "EUR"))))
        assertEquals(emptyList(), parsed.problems)
        assertEquals(rows.sortedBy { it.toString() }, parsed.rows.sortedBy { it.toString() })
    }

    @Test fun backupKeepsOpeningBalancesAndInvestments() {
        val accounts = listOf(AccountSheetRow("Main", 120_000, false), AccountSheetRow("Monaco", 0, true))
        val holdings = listOf(HoldingSheetRow("TR investimenti", "SPYY.DE", "SPDR ACWI", 12.345678, 333_333))
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(rows, "EUR", Config(accounts, holdings)))))
        assertEquals(accounts, parsed.config.accounts)
        assertEquals(holdings, parsed.config.holdings)
        assertEquals(rows.size, parsed.rows.size)
    }

    @Test fun backupKeepsWhereEachAccountAndHoldingCountsInThePillars() {
        val accounts = listOf(
            AccountSheetRow("Main", 0, false, "A1"), AccountSheetRow("Savings", 0, false, "A2", 2), AccountSheetRow("Card", 0, false, "A3", 0),
        )
        val holdings = listOf(
            HoldingSheetRow("Broker", "XEON.DE", "Xeon", 1.0, 15_000, "A4", 1),
            HoldingSheetRow("Broker", "SWDA.MI", "World", 1.0, 15_000, "A4", 4),
            HoldingSheetRow("Broker", "VWCE.DE", "All-World", 1.0, 15_000, "A4"),
        )
        val sheets = LedgerSheets.write(rows, "EUR", Config(accounts, holdings))
        val accountSheet = sheets.single { it.name == "Accounts" }
        assertEquals(listOf("Account", "Opening balance", "Deleted", "Code", "Pillar"), accountSheet.rows[1].map { (it as Cell.Text).value })
        assertEquals(listOf("", "Emergency fund", "Leave out"), accountSheet.rows.drop(2).map { (it[4] as Cell.Text).value })
        assertEquals(listOf("Liquidity", "Long-term", ""), sheets.single { it.name == "Investments" }.rows.drop(2).map { (it[6] as Cell.Text).value })
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(sheets)))
        assertEquals(accounts, parsed.config.accounts)
        assertEquals(holdings, parsed.config.holdings)
    }

    @Test fun aPillarAnAccountCantTakeOrAWordNotKnownIsReportedAndReadsAsAutomatic() {
        val sheet = Sheet(
            "Accounts",
            listOf(
                listOf(Cell.Text("accounts")),
                listOf("Account", "Opening balance", "Deleted", "Code", "Pillar").map { Cell.Text(it) },
                listOf(Cell.Text("Main"), Cell.Num(0.0), Cell.Text(""), Cell.Text("A1"), Cell.Text("Long-term")),
                listOf(Cell.Text("Savings"), Cell.Num(0.0), Cell.Text(""), Cell.Text("A2"), Cell.Text(" planned EXPENSES ")),
                listOf(Cell.Text("Card"), Cell.Num(0.0), Cell.Text(""), Cell.Text("A3"), Cell.Text("Pillar 2")),
                // A row as files from before the pillars have it, four cells long.
                listOf(Cell.Text("Old"), Cell.Num(0.0), Cell.Text(""), Cell.Text("A4")),
            ),
        )
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(rows, "EUR").filterNot { it.name == "Accounts" } + sheet)))
        assertEquals(listOf("Accounts row 3: pillar unreadable", "Accounts row 5: pillar unreadable"), parsed.problems)
        assertEquals(listOf(null, 3, null, null), parsed.config.accounts.map { it.pillar }, "account cash is never long-term")
        assertEquals(listOf("Main", "Savings", "Card", "Old"), parsed.config.accounts.map { it.name }, "the rows are kept")
    }

    @Test fun accountCodesKeepSameNamedAccountsApart() {
        val coded = listOf(
            SheetRow(TxnKind.EXPENSE, LocalDate(2026, 10, 9), "Main", null, "Spesa", 1000, "", "A1"),
            SheetRow(TxnKind.EXPENSE, LocalDate(2026, 10, 9), "Main", null, "Spesa", 2000, "", "A7"),
            SheetRow(TxnKind.TRANSFER, LocalDate(2026, 10, 8), "Main", "Main", null, 500, "", "A7", "A1"),
        )
        val accounts = listOf(AccountSheetRow("Main", 0, false, "A1"), AccountSheetRow("Main", 100, true, "A7"))
        val holdings = listOf(HoldingSheetRow("Main", "XEON.DE", "Xeon", 1.0, 15_000, "A7"))
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(coded, "EUR", Config(accounts, holdings)))))
        assertEquals(coded.toSet(), parsed.rows.toSet())
        assertEquals(accounts, parsed.config.accounts)
        assertEquals(holdings, parsed.config.holdings)
    }

    @Test fun backupKeepsRegularPaymentsCategoriesBudgetsAndSettings() {
        val config = Config(
            recurring = listOf(
                RecurringSheetRow("Affitto", TxnKind.EXPENSE, 80_000, "Main", "A1", null, null, "Casa",
                    Frequency.MONTHLY, 1, LocalDate(2026, 1, 25), null, 9, true),
                RecurringSheetRow("Data", TxnKind.TRANSFER, 20_000, "Main", "A1", "risparmi", "A2", null,
                    Frequency.WEEKLY, 2, LocalDate(2026, 3, 1), LocalDate(2026, 12, 31), 15, false),
            ),
            categories = listOf(
                CategorySheetRow("Casa", CategoryKind.EXPENSE, 0xFF6C63FF.toInt(), "home"),
                CategorySheetRow("Spese broker", CategoryKind.EXPENSE, 0, "invest", TradeRole.FEES),
            ),
            budgets = listOf(BudgetSheetRow("Casa", 90_000)),
            settings = mapOf("currency" to "EUR", "theme" to "DARK", "taxRate" to "26.0", "reminder" to "true"),
        )
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(rows, "EUR", config))))
        assertEquals(emptyList(), parsed.problems)
        assertEquals(config, parsed.config)
        assertEquals(rows.size, parsed.rows.size, "a payment named Data is not read as a transaction")
    }

    private val funds = listOf(
        FundSheetRow("SWDA.MI", TypedDetails(0.2, "IE00B4L5Y983")),
        FundSheetRow("VWCE.DE", TypedDetails(0.19)),
        FundSheetRow("XDWD.DE", TypedDetails(isin = "IE00BJ0KDQ92")),
        FundSheetRow("MWRD.MI", TypedDetails(rejectedIsin = "IE000H7PE775")),
        FundSheetRow("XEON.DE", TypedDetails(cashLike = true)),
        FundSheetRow("IBGS.DE", TypedDetails(0.07, cashLike = false)),
    )

    @Test fun theFundDetailsSheetHasALiteralHeader() {
        val sheet = LedgerSheets.write(rows, "EUR", Config(funds = funds)).single { it.name == "Fund details" }
        assertEquals(listOf("Symbol", "ISIN", "TER %", "Rejected ISIN", "Cash-like"), sheet.rows[1].map { (it as Cell.Text).value })
        assertEquals(listOf(Cell.Text("SWDA.MI"), Cell.Text("IE00B4L5Y983"), Cell.Num(0.2), Cell.Text(""), Cell.Text("")), sheet.rows[2])
        assertEquals(listOf(Cell.Text("MWRD.MI"), Cell.Text(""), Cell.Empty, Cell.Text("IE000H7PE775"), Cell.Text("")), sheet.rows[5])
        assertEquals(listOf("yes", "no"), sheet.rows.drop(6).map { (it[4] as Cell.Text).value })
    }

    @Test fun backupKeepsFundDetails() {
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(rows, "EUR", Config(funds = funds)))))
        assertEquals(emptyList(), parsed.problems)
        assertEquals(funds, parsed.config.funds)
        assertEquals(rows.size, parsed.rows.size)
    }

    @Test fun aFileWithoutFundDetailsReadsAsBefore() {
        val config = Config(holdings = listOf(HoldingSheetRow("Main", "SWDA.MI", "World", 2.0, 20_000)), funds = funds)
        val old = LedgerSheets.write(rows, "EUR", config).filterNot { it.name == "Fund details" }
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(old)))
        assertEquals(emptyList(), parsed.problems)
        assertEquals(config.copy(funds = emptyList()), parsed.config)
        assertEquals(rows.size, parsed.rows.size)
    }

    @Test fun aFileFromBeforeTheRejectedIsinReadsAsBefore() {
        val old = Sheet(
            "Fund details",
            listOf(
                listOf(Cell.Text("fund details")),
                listOf("Symbol", "ISIN", "TER %").map { Cell.Text(it) },
                listOf(Cell.Text("SWDA.MI"), Cell.Text("IE00B4L5Y983"), Cell.Num(0.2)),
            ),
        )
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(rows, "EUR").filterNot { it.name == "Fund details" } + old)))
        assertEquals(emptyList(), parsed.problems)
        assertEquals(listOf(FundSheetRow("SWDA.MI", TypedDetails(0.2, "IE00B4L5Y983"))), parsed.config.funds)
    }

    @Test fun theCashLikeColumnTakesTrueAndFalseAndReportsAWordItDoesntKnow() {
        val sheet = Sheet(
            "Fund details",
            listOf(
                listOf(Cell.Text("fund details")),
                listOf("Symbol", "ISIN", "TER %", "Rejected ISIN", "Cash like").map { Cell.Text(it) },
                listOf(Cell.Text("XEON.DE"), Cell.Text(""), Cell.Empty, Cell.Text(""), Cell.Text("TRUE")),
                listOf(Cell.Text("IBGS.DE"), Cell.Text(""), Cell.Num(0.07), Cell.Text(""), Cell.Text("false")),
                listOf(Cell.Text("SWDA.MI"), Cell.Text(""), Cell.Num(0.2), Cell.Text(""), Cell.Text("maybe")),
            ),
        )
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(rows, "EUR").filterNot { it.name == "Fund details" } + sheet)))
        assertEquals(listOf("Fund details row 5: cash-like unreadable"), parsed.problems)
        assertEquals(
            listOf(
                FundSheetRow("XEON.DE", TypedDetails(cashLike = true)), FundSheetRow("IBGS.DE", TypedDetails(0.07, cashLike = false)),
                FundSheetRow("SWDA.MI", TypedDetails(0.2)),
            ),
            parsed.config.funds,
            "the fund's other details are kept",
        )
    }

    @Test fun aFileWithTheOldRegionColumnsReadsItsTer() {
        val old = Sheet(
            "Fund details",
            listOf(
                listOf(Cell.Text("fund details")),
                listOf("Symbol", "TER %", "North America %", "Europe %", "Japan %", "Asia-Pacific developed %", "Emerging markets %")
                    .map { Cell.Text(it) },
                listOf(Cell.Text("SWDA.MI"), Cell.Num(0.2), Cell.Num(72.4), Cell.Num(15.1), Cell.Num(5.5), Cell.Num(3.0), Cell.Num(4.0)),
                listOf(Cell.Text("VWCE.DE"), Cell.Num(0.19), Cell.Empty, Cell.Empty, Cell.Empty, Cell.Empty, Cell.Empty),
            ),
        )
        val book = LedgerSheets.write(rows, "EUR").filterNot { it.name == "Fund details" } + old
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(book)))
        assertEquals(emptyList(), parsed.problems)
        assertEquals(listOf(FundSheetRow("SWDA.MI", TypedDetails(0.2)), FundSheetRow("VWCE.DE", TypedDetails(0.19))), parsed.config.funds)
    }

    @Test fun anIsinIsReadInCapitalsAndAWrongOneIsReported() {
        val sheet = Sheet(
            "Fund details",
            listOf(
                listOf(Cell.Text("fund details")),
                listOf("Symbol", "ISIN", "TER %").map { Cell.Text(it) },
                listOf(Cell.Text("SWDA.MI"), Cell.Text(" ie00b4l5y983"), Cell.Empty),
                listOf(Cell.Text("VWCE.DE"), Cell.Text("IE00BK5BQT81"), Cell.Num(0.19)),
            ),
        )
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(rows, "EUR").filterNot { it.name == "Fund details" } + sheet)))
        assertEquals(listOf("Fund details row 4: unreadable"), parsed.problems)
        assertEquals(listOf(FundSheetRow("SWDA.MI", TypedDetails(isin = "IE00B4L5Y983"))), parsed.config.funds)
    }

    @Test fun aTerOutsideZeroToTwentyPercentIsReported() {
        val sheet = Sheet(
            "Fund details",
            listOf(
                listOf(Cell.Text("fund details")),
                listOf("Symbol", "ISIN", "TER %").map { Cell.Text(it) },
                listOf(Cell.Text("VWCE.DE"), Cell.Empty, Cell.Text("1e400")),
                listOf(Cell.Text("SWDA.MI"), Cell.Empty, Cell.Num(20.5)),
                listOf(Cell.Text("XDWD.DE"), Cell.Empty, Cell.Num(20.0)),
            ),
        )
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(rows, "EUR").filterNot { it.name == "Fund details" } + sheet)))
        assertEquals(listOf("Fund details row 3: unreadable", "Fund details row 4: unreadable"), parsed.problems)
        assertEquals(listOf(FundSheetRow("XDWD.DE", TypedDetails(20.0))), parsed.config.funds)
    }

    @Test fun headersAreReadInAnyCaseAndSpacingAndAnUnreadableTerIsReported() {
        val sheet = Sheet(
            "Fund details",
            listOf(
                listOf(Cell.Text("fund details")),
                listOf("symbol", " isin ", "TER%").map { Cell.Text(it) },
                listOf(Cell.Text("SWDA.MI"), Cell.Text("IE00B4L5Y983"), Cell.Num(0.2)),
                listOf(Cell.Text("VWCE.DE"), Cell.Empty, Cell.Text("about 0.2")),
            ),
        )
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(rows, "EUR").filterNot { it.name == "Fund details" } + sheet)))
        assertEquals(listOf("Fund details row 4: unreadable"), parsed.problems)
        assertEquals(listOf(FundSheetRow("SWDA.MI", TypedDetails(0.2, "IE00B4L5Y983"))), parsed.config.funds)
    }

    @Test fun aNegativeTerIsReported() {
        val bad = listOf(FundSheetRow("SWDA.MI", TypedDetails(-0.2)), funds[1])
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(rows, "EUR", Config(funds = bad)))))
        assertEquals(listOf("Fund details row 3: unreadable"), parsed.problems)
        assertEquals(listOf(funds[1]), parsed.config.funds)
    }

    @Test fun theGoalsSheetHasALiteralHeaderAndItsMonthAsText() {
        val goals = listOf(GoalSheetRow("Wedding", 1_200_000, YearMonth(2027, 9), 1, false), GoalSheetRow("Sofa", 80_050, YearMonth(2026, 3), 2, true))
        val sheet = LedgerSheets.write(rows, "EUR", Config(goals = goals)).single { it.name == "Goals" }
        assertEquals(listOf("Name", "Amount", "By", "Order", "Done"), sheet.rows[1].map { (it as Cell.Text).value })
        assertEquals(listOf(Cell.Text("Sofa"), Cell.Num(800.5), Cell.Text("2026-03"), Cell.Num(2.0), Cell.Text("yes")), sheet.rows[3])
    }

    @Test fun backupKeepsGoalsAndAGoalNamedDateIsNoTransaction() {
        val goals = listOf(GoalSheetRow("Date", 1_200_000, YearMonth(2027, 9), 1, false), GoalSheetRow("Sofa", 80_050, YearMonth(2026, 3), 2, true))
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(LedgerSheets.write(rows, "EUR", Config(goals = goals)))))
        assertEquals(emptyList(), parsed.problems)
        assertEquals(goals, parsed.config.goals)
        assertEquals(rows.size, parsed.rows.size)
    }

    @Test fun aGoalsMonthIsReadFromADateAndARowWithoutAnOrderGoesWhereItIs() {
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(listOf(Sheet(
            "Goals",
            listOf(
                listOf(Cell.Text("Name"), Cell.Text("Amount"), Cell.Text("By"), Cell.Text("Order"), Cell.Text("Done")),
                listOf(Cell.Text("Car"), Cell.Num(9_000.0), Cell.Date(LocalDate(2028, 6, 1)), Cell.Num(2.0)),
                listOf(Cell.Text("Bike"), Cell.Text("1200,50"), Cell.Text("15/03/2029")),
            ),
        )))))
        assertEquals(emptyList(), parsed.problems, "a file of goals alone has nothing missing")
        assertEquals(
            listOf(GoalSheetRow("Car", 900_000, YearMonth(2028, 6), 2, false), GoalSheetRow("Bike", 120_050, YearMonth(2029, 3), 2, false)),
            parsed.config.goals,
        )
    }

    @Test fun aGoalWithoutANameAnAmountAboveZeroOrAMonthIsReported() {
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(listOf(Sheet(
            "Goals",
            listOf(
                listOf(Cell.Text("goals")),
                listOf(Cell.Text("Name"), Cell.Text("Amount"), Cell.Text("By"), Cell.Text("Order"), Cell.Text("Done")),
                listOf(Cell.Text(""), Cell.Num(100.0), Cell.Text("2027-01")),
                listOf(Cell.Text("Zero"), Cell.Num(0.0), Cell.Text("2027-01")),
                listOf(Cell.Text("Soon"), Cell.Num(100.0), Cell.Text("soon")),
                listOf(Cell.Text("Fine"), Cell.Num(100.0), Cell.Text("2027-01"), Cell.Num(1.0), Cell.Text("yes")),
            ),
        )))))
        assertEquals(listOf("Goals row 3: unreadable", "Goals row 4: unreadable", "Goals row 5: unreadable"), parsed.problems)
        assertEquals(listOf(GoalSheetRow("Fine", 10_000, YearMonth(2027, 1), 1, true)), parsed.config.goals)
    }

    @Test fun aYearTypedAloneIsUnreadableAndAnAmountAndDoneReadAsTyped() {
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(listOf(Sheet(
            "Goals",
            listOf(
                listOf(Cell.Text("goals")),
                listOf(Cell.Text("Name"), Cell.Text("Amount"), Cell.Text("By"), Cell.Text("Order"), Cell.Text("Done")),
                listOf(Cell.Text("Year"), Cell.Num(100.0), Cell.Num(2027.0)),
                listOf(Cell.Text("Italian"), Cell.Text("1.200,50"), Cell.Text("2027-01"), Cell.Num(1.0), Cell.Text("TRUE")),
                listOf(Cell.Text("Euro"), Cell.Text("€ 6000"), Cell.Text("2027-02"), Cell.Num(2.0), Cell.Text("Yes")),
                listOf(Cell.Text("Serial"), Cell.Num(500.0), Cell.Num(46_388.0), Cell.Num(3.0), Cell.Text("no")),
            ),
        )))))
        assertEquals(listOf("Goals row 3: unreadable"), parsed.problems)
        assertEquals(
            listOf(
                GoalSheetRow("Italian", 120_050, YearMonth(2027, 1), 1, true),
                GoalSheetRow("Euro", 600_000, YearMonth(2027, 2), 2, true),
                GoalSheetRow("Serial", 50_000, YearMonth(2027, 1), 3, false),
            ),
            parsed.config.goals,
        )
    }

    /** [name] with a title row, [header], then [rows], as a person might type them, amounts as text. */
    private fun sheet(name: String, header: List<String>, vararg rows: List<Cell>) =
        Sheet(name, listOf(listOf(Cell.Text(name.lowercase())), header.map { Cell.Text(it) }) + rows)

    private fun text(vararg cells: String) = cells.map { Cell.Text(it) }

    @Test fun amountsWrittenAsTextGroupThousandsAsATypedAmountDoes() {
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(listOf(
            sheet("Expenses", listOf("Date", "Category", "Account", "Amount"), text("09/10/2026", "Casa", "Main", "1.200"), text("10/10/2026", "Casa", "Main", "12,5")),
            sheet("Accounts", listOf("Account", "Opening balance"), text("Main", "-1.234,56")),
            sheet("Investments", listOf("Account", "Symbol", "Name", "Shares", "Total paid"), text("Main", "VWCE.DE", "All-World", "1,5", "5.000")),
            sheet("Budgets", listOf("Category", "Monthly budget"), text("Casa", "1.200")),
            sheet("Net worth by day", listOf("Day", "Cash not invested", "Invested at cost", "Gain or loss"), text("2026-12-10", "1.200", "5.000", "-50")),
        ))))
        assertEquals(emptyList(), parsed.problems)
        assertEquals(listOf(120_000L, 1_250L), parsed.rows.map { it.amountCents })
        assertEquals(listOf(-123_456L), parsed.config.accounts.map { it.openingCents })
        assertEquals(listOf(1.5 to 500_000L), parsed.config.holdings.map { it.quantity to it.investedCents }, "shares stay a plain number")
        assertEquals(listOf(120_000L), parsed.config.budgets.map { it.monthlyCents })
        assertEquals(listOf(listOf(120_000L, 500_000L, -5_000L)), parsed.config.points.map { listOf(it.figures.cashCents, it.figures.investedCents, it.figures.gainCents) })
    }

    @Test fun anAmountOfABillionOrMoreIsUnreadableRatherThanACrash() {
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(listOf(
            sheet("Expenses", listOf("Date", "Category", "Account", "Amount"),
                listOf(Cell.Text("09/10/2026"), Cell.Text("Casa"), Cell.Text("Main"), Cell.Num(1e18)),
                text("09/10/2026", "Casa", "Main", "123456789012345678"),
                text("09/10/2026", "Casa", "Main", "5"),
            ),
        ))))
        assertEquals(listOf(500L), parsed.rows.map { it.amountCents })
        assertEquals(2, parsed.problems.count { "unreadable amount" in it }, parsed.problems.toString())
    }

    @Test fun aSettingsRowWhoseAmountCantBeReadIsAProblemNotASilentSkip() {
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(listOf(
            sheet("Expenses", listOf("Date", "Category", "Account", "Amount"), text("09/10/2026", "Casa", "Card", "5")),
            sheet("Accounts", listOf("Account", "Opening balance"), text("Main", "12,345"), text("Card", "-50")),
            sheet("Investments", listOf("Account", "Symbol", "Name", "Shares", "Total paid"), text("Main", "VWCE.DE", "All-World", "2", "abc")),
            sheet("Budgets", listOf("Category", "Monthly budget"), text("Casa", "1.234.56"), text("Spesa", "300")),
        ))))
        assertEquals(
            listOf("Accounts row 3: unreadable amount", "Investments row 3: unreadable amount", "Budgets row 3: unreadable amount"),
            parsed.problems,
        )
        assertEquals(listOf("Card" to -5_000L), parsed.config.accounts.map { it.name to it.openingCents })
        assertEquals(emptyList(), parsed.config.holdings)
        assertEquals(listOf(30_000L), parsed.config.budgets.map { it.monthlyCents })
    }

    @Test fun aNegativeAmountOnASheetNamedForItsKindIsSkippedAndReported() {
        val header = listOf("Date", "Category", "Account", "Amount")
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(listOf(
            sheet("Expenses", header, text("09/10/2026", "Casa", "Main", "-5"), text("10/10/2026", "Casa", "Main", "7")),
            sheet("Income", header, text("09/10/2026", "Stipendio", "Main", "-3")),
            sheet("Movements", header, text("11/10/2026", "Casa", "Main", "-4")),
        ))))
        assertEquals(listOf("Expenses row 3: negative amount skipped", "Income row 3: negative amount skipped"), parsed.problems)
        assertEquals(
            listOf(TxnKind.EXPENSE to 700L, TxnKind.EXPENSE to 400L), parsed.rows.map { it.kind to it.amountCents },
            "a sheet with no kind in its name still reads one from the sign",
        )
    }

    @Test fun sharesWrittenAsTextReadAsTheSharesFieldDoesAndOnesThatCantAreReported() {
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(listOf(
            sheet("Expenses", listOf("Date", "Category", "Account", "Amount"), text("09/10/2026", "Casa", "Main", "5")),
            sheet("Investments", listOf("Account", "Symbol", "Name", "Shares", "Total paid"),
                text("Main", "VWCE.DE", "All-World", "1.234,5", "5.000"),
                text("Main", "SWDA.MI", "World", "abc", "100"),
                text("Main", "XEON.DE", "Xeon", "0", "abc"),
            ),
        ))))
        assertEquals(listOf("Investments row 4: unreadable shares", "Investments row 5: unreadable shares"), parsed.problems)
        assertEquals(listOf(1234.5), parsed.config.holdings.map { it.quantity })
    }

    @Test fun aDateTypedAsEightDigitsIsThatDayAndANumberPastTheYear2999IsUnreadable() {
        fun row(date: Double) = listOf(Cell.Num(date), Cell.Text("Casa"), Cell.Text("Main"), Cell.Text("5"))
        val serial = Xlsx.dateToSerial(LocalDate(2026, 10, 9)).toDouble()
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(listOf(
            sheet("Expenses", listOf("Date", "Category", "Account", "Amount"), row(20_261_009.0), row(serial), row(20_261_340.0), row(500_000.0)),
        ))))
        assertEquals(listOf(LocalDate(2026, 10, 9), LocalDate(2026, 10, 9)), parsed.rows.map { it.date })
        assertEquals(listOf("Expenses row 5: unreadable date", "Expenses row 6: unreadable date"), parsed.problems)
    }

    /** A date typed past 2999 is unreadable too, rather than stored and then lost when the backup that holds it is read back. */
    @Test fun aDateTypedPastTheYear2999IsUnreadableAsAnyBackupWouldReadIt() {
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(listOf(
            sheet("Expenses", listOf("Date", "Category", "Account", "Amount"), text("09/10/3026", "Casa", "Main", "5"), text("09/10/2026", "Casa", "Main", "5")),
        ))))
        assertEquals(listOf(LocalDate(2026, 10, 9)), parsed.rows.map { it.date })
        assertEquals(listOf("Expenses row 3: unreadable date"), parsed.problems)
    }
}
