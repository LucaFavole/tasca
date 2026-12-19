package app.tasca

import app.tasca.data.CategoryKind
import app.tasca.data.NetWorth
import app.tasca.data.TxnKind
import app.tasca.data.TypedDetails
import app.tasca.domain.Frequency
import app.tasca.domain.Period
import app.tasca.domain.PeriodKind
import app.tasca.io.AccountSheetRow
import app.tasca.io.BudgetSheetRow
import app.tasca.io.CategorySheetRow
import app.tasca.io.Config
import app.tasca.io.FundSheetRow
import app.tasca.io.GoalSheetRow
import app.tasca.io.HoldingSheetRow
import app.tasca.io.LedgerSheets
import app.tasca.io.PointSheetRow
import app.tasca.io.RecurringSheetRow
import app.tasca.io.SheetRow
import app.tasca.io.Xlsx
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals

/** The parts of [PinTest] that depend on the JVM: the default locale, and the exact bytes java.util.zip stores. */
class JvmPinTest {
    @Test fun periodLabelsInItalian() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.ITALY)
        try {
            val anchor = LocalDate(2026, 10, 11)
            assertEquals("5 ott – 11 ott", Period.of(PeriodKind.WEEK, anchor).label())
            assertEquals("Ottobre 2026", Period.of(PeriodKind.MONTH, anchor).label())
            assertEquals("Novembre 2026", Period.of(PeriodKind.MONTH, anchor).shift(1).label())
            assertEquals("28 dic – 3 gen", Period.of(PeriodKind.WEEK, LocalDate(2027, 1, 1)).label())
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test fun exportedWorkbookIsUnchanged() {
        val rows = listOf(
            SheetRow(TxnKind.EXPENSE, LocalDate(2026, 10, 9), "Main", null, "Attività fisica", 9000, "scarpe & <calze> \"x\" \u0001 tab\tnl\n€"),
            SheetRow(TxnKind.INCOME, LocalDate(2026, 9, 27), "risparmi", null, "Stipendio", 180000, "", "A2"),
            SheetRow(TxnKind.TRANSFER, LocalDate(2026, 9, 27), "risparmi", "TR investimenti", null, 50000, "inv", "A2", "A3"),
            SheetRow(TxnKind.EXPENSE, LocalDate(1999, 1, 1), "Main", null, "Altro", 1, "x"),
        )
        val config = Config(
            accounts = listOf(AccountSheetRow("Main", 120_000, false, "A1", 2), AccountSheetRow("Monaco", -5, true, pillar = 0)),
            holdings = listOf(HoldingSheetRow("TR investimenti", "SPYY.DE", "SPDR ACWI", 12.345678, 333_333, "A3", 4), HoldingSheetRow("Main", "X", "Y", 1e-7, 0)),
            recurring = listOf(
                RecurringSheetRow("Affitto", TxnKind.EXPENSE, 80_000, "Main", "A1", null, null, "Casa", Frequency.MONTHLY, 1, LocalDate(2026, 1, 25), null, 9, true),
                RecurringSheetRow("Data", TxnKind.TRANSFER, 20_000, "Main", "A1", "risparmi", "A2", null, Frequency.WEEKLY, 2, LocalDate(2026, 3, 1), LocalDate(2026, 12, 31), 15, false),
            ),
            categories = listOf(
                CategorySheetRow("Casa", CategoryKind.EXPENSE, 0xFF6C63FF.toInt(), "home"), CategorySheetRow("Zero", CategoryKind.INCOME, 0, "x"),
                CategorySheetRow("Neg", CategoryKind.EXPENSE, -1, "y"), CategorySheetRow("Small", CategoryKind.EXPENSE, 0x7F, "z"),
            ),
            budgets = listOf(BudgetSheetRow("Casa", 90_000)),
            settings = mapOf("currency" to "EUR", "theme" to "DARK", "taxRate" to "26.0", "reminder" to "true"),
            funds = listOf(
                FundSheetRow("SPYY.DE", TypedDetails(0.4, cashLike = false)),
                FundSheetRow("VWCE.DE", TypedDetails(0.19, cashLike = true)),
            ),
            points = listOf(PointSheetRow(LocalDate(2026, 12, 10), NetWorth(41_500, 333_333, -2_413))),
            goals = listOf(GoalSheetRow("Wedding", 1_200_000, YearMonth(2027, 9), 1, false), GoalSheetRow("Data", 80_050, YearMonth(2026, 3), 2, true)),
        )
        val hashes = mutableMapOf<String, String>()
        ZipInputStream(Xlsx.write(LedgerSheets.write(rows, "EUR", config)).inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                hashes[e.name] = MessageDigest.getInstance("SHA-256").digest(z.readBytes()).joinToString("") { "%02x".format(it) }
            }
        }
        assertEquals(
            mapOf(
                "[Content_Types].xml" to "d2ac6ed3c5f2b9e482ed3f819783c79560b1dba3c3b84a822bb1b5a30ade78b0",
                "_rels/.rels" to "f2f3948a1b6f661f2a5169a86b7029166acd4b79d7abfd37fa2b646fe302bfd6",
                "xl/workbook.xml" to "25b83032f6337ff156eb852f1cc2dafbf9faa47b20c9d5c01e6cb845bbee6b7a",
                "xl/_rels/workbook.xml.rels" to "2562d785c52aacd491858464f134155f135a1a3467404b15f3fdcc4a0e31c659",
                "xl/styles.xml" to "fa5a42d47b48ac5976c6bab5df25fedba21e6e043bbc65345760e178983c0323",
                "xl/worksheets/sheet1.xml" to "1770deaac980016200a77e6a16c1e72c5d8a994f4ea077419120c29f115fd40b",
                "xl/worksheets/sheet2.xml" to "89f4fa682d8bd73592c6e6f73fcdaccc468bbc4a44cc792dbed91a6adf1a977f",
                "xl/worksheets/sheet3.xml" to "bf139e93aab620be1be00853f1e752f3c7544b53f9c29b0712c28eabe652b164",
                "xl/worksheets/sheet4.xml" to "e838c2f0243fb0085987c5a582baabe77b0e766d70f3e4fe711eafea4b8f07b5",
                "xl/worksheets/sheet5.xml" to "e0fa9e9299179394fa48655289c6351061a89aa1dd3f8f311131ea761efeb1f4",
                "xl/worksheets/sheet6.xml" to "044f6a6067fa57c10f5f5e00474f646a0450d9ffdba2584f08d99ae97f42d003",
                "xl/worksheets/sheet7.xml" to "a5e50d4b3d5eb5eed967b9ac3fba500f529caceb71617d84a50bf3daed1c4752",
                "xl/worksheets/sheet8.xml" to "d84bd0947371f46dac6959b1094b204c0e29c5c9493665be8ad560445ca8cab6",
                "xl/worksheets/sheet9.xml" to "27d1c98e8368ac5481d0bbb2d97d839f6a9d24efefeac47c575ac6224a2d58bf",
                "xl/worksheets/sheet10.xml" to "be9fe7cb4b50a003f2ecb79f7a99788e9efdc1d55ef2783a7a0b8bf4af91ac0b",
                "xl/worksheets/sheet11.xml" to "e529c4cb0da34336bc80d745720f05bd4639d7a44126f114929ebbfd7be87dde",
                "xl/worksheets/sheet12.xml" to "7dd88fe3089abc62a59185f1d2eb5fe620757084bb0ef6c91a5831888bc7f0ab",
            ),
            hashes,
        )
    }
}
