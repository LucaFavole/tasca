package app.tasca

import androidx.room.Room
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import app.tasca.data.AppDb
import app.tasca.data.Fund
import app.tasca.data.Goal
import app.tasca.data.Ledger
import app.tasca.data.NetWorth
import app.tasca.data.TradeRole
import app.tasca.data.TypedDetails
import app.tasca.domain.AssetClass
import app.tasca.domain.Frequency
import app.tasca.domain.TradeSide
import app.tasca.io.LedgerSheets
import app.tasca.io.Xlsx
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The phone already holds a version 4 tasca.db written by Room 2.6 on Android's own SQLite.
 * These tests build such files from the exported schemas and open them the way the app now does.
 */
class UpgradeTest {
    private val dir = File.createTempFile("tasca", "").let { it.delete(); it.mkdirs(); it }

    @AfterTest fun cleanUp() { dir.deleteRecursively() }

    private fun schema(version: Int) = Json.parseToJsonElement(File("schemas/app.tasca.data.AppDb/$version.json").readText()).jsonObject.getValue("database").jsonObject

    /**
     * A database file as Room left it at [version]: its tables, Room's identity hash and Android's own metadata table
     * in the main file, and the rows [fill] writes still in the WAL file, as when the update kills the app.
     */
    private fun oldDatabase(version: Int, fill: SQLiteConnection.() -> Unit): File {
        val written = File(dir, "old/tasca.db").apply { parentFile.mkdirs() }
        val schema = schema(version)
        val connection = BundledSQLiteDriver().open(written.path)
        connection.execSQL("PRAGMA journal_mode = WAL")
        for (entity in schema.getValue("entities").jsonArray.map { it.jsonObject }) {
            val table = entity.getValue("tableName").jsonPrimitive.content
            connection.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            for (index in entity["indices"]?.jsonArray.orEmpty()) {
                connection.execSQL(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            }
        }
        for (query in schema.getValue("setupQueries").jsonArray) connection.execSQL(query.jsonPrimitive.content)
        connection.execSQL("CREATE TABLE android_metadata (locale TEXT)")
        connection.execSQL("INSERT INTO android_metadata VALUES ('it_IT')")
        connection.execSQL("PRAGMA user_version = $version")
        connection.execSQL("PRAGMA wal_checkpoint(TRUNCATE)")
        connection.fill()
        val file = File(dir, "tasca.db")
        for (suffix in listOf("", "-wal")) File(written.path + suffix).copyTo(File(file.path + suffix))
        connection.close()
        check(File(file.path + "-wal").length() > 0) { "the copied WAL file holds the rows" }
        return file
    }

    private fun SQLiteConnection.single(sql: String): String = prepare(sql).use { it.step(); it.getText(0) }

    @Test fun aVersion4DatabaseKeepsItsDataAndGetsTheFundTable() = runTest {
        val file = oldDatabase(4) {
            execSQL("INSERT INTO account (id, name, color, icon, initialCents, deleted, code) VALUES (1, 'Main', 0, 'wallet', 10000, 0, 'A1'), (2, 'Risparmi', 0, 'savings', 0, 0, 'A2')")
            execSQL("INSERT INTO category (id, name, kind, color, icon) VALUES (1, 'Casa', 'EXPENSE', 0, 'home'), (2, 'Stipendio', 'INCOME', 0, 'work')")
            execSQL("INSERT INTO txn (kind, amountCents, date, accountId, toAccountId, categoryId, note, recurringId, createdAt) VALUES " +
                "('EXPENSE', 80000, ${LocalDate(2026, 9, 25).toEpochDays()}, 1, NULL, 1, 'Affitto', 1, 0), " +
                "('INCOME', 250000, ${LocalDate(2026, 9, 27).toEpochDays()}, 1, NULL, 2, '', NULL, 0), " +
                "('TRANSFER', 50000, ${LocalDate(2026, 9, 28).toEpochDays()}, 1, 2, NULL, '', NULL, 0)")
            execSQL("INSERT INTO recurring (id, name, kind, amountCents, accountId, toAccountId, categoryId, frequency, every, startDate, endDate, posted, active) " +
                "VALUES (1, 'Affitto', 'EXPENSE', 80000, 1, NULL, 1, 'MONTHLY', 1, ${LocalDate(2026, 1, 25).toEpochDays()}, NULL, 9, 1)")
            execSQL("INSERT INTO budget (categoryId, monthlyCents) VALUES (1, 90000)")
            execSQL("INSERT INTO holding (id, accountId, symbol, name, quantity, investedCents) VALUES (1, 2, 'SPYY.DE', 'SPDR ACWI', 12.345678, 333333)")
            execSQL("INSERT INTO quote (symbol, price, previousClose, currency, rateToApp, fetchedAt) VALUES ('SPYY.DE', 250.5, NULL, 'EUR', 1.0, 0)")
        }
        val ledger = Ledger.open(Room.databaseBuilder<AppDb>(name = file.path))
        try {
            assertEquals(listOf("Main" to 130_000L, "Risparmi" to 50_000L), ledger.dao.balances().first().map { it.name to it.balanceCents })
            val rent = ledger.dao.allRecurring().single()
            assertEquals(Frequency.MONTHLY to LocalDate(2026, 10, 25), rent.frequency to rent.nextDate)
            assertEquals(LocalDate(2026, 9, 25), ledger.dao.allTxns().first { it.note == "Affitto" }.date)
            assertEquals(12.345678, ledger.dao.holdings().single().quantity, 0.0)
            assertEquals(0, ledger.postDueRecurring(LocalDate(2026, 10, 24)))
            val exported = LedgerSheets.read(Xlsx.read(Xlsx.write(ledger.exportBook("EUR"))))
            assertEquals(3, exported.rows.size)
            assertEquals(listOf(90_000L), exported.config.budgets.map { it.monthlyCents })
            assertEquals(emptyList(), ledger.dao.funds())
            ledger.saveFundDetails("SPYY.DE", TypedDetails(0.4))
            assertEquals(listOf(Fund("SPYY.DE", typed = TypedDetails(0.4))), ledger.dao.funds())
        } finally {
            ledger.close()
        }
        assertUpgraded(file)
    }

    @Test fun aVersion5DatabaseKeepsItsDataAndGetsTheNetWorthTable() = runTest {
        val file = oldDatabase(5) {
            execSQL("INSERT INTO account (id, name, color, icon, initialCents, deleted, code) VALUES (1, 'Main', 0, 'wallet', 100000, 0, 'A1')")
            execSQL("INSERT INTO holding (id, accountId, symbol, name, quantity, investedCents) VALUES (1, 1, 'SPYY.DE', 'SPDR ACWI', 2.0, 50000)")
            execSQL("INSERT INTO quote (symbol, price, previousClose, currency, rateToApp, fetchedAt) VALUES ('SPYY.DE', 300.0, NULL, 'EUR', 1.0, 0)")
        }
        val ledger = Ledger.open(Room.databaseBuilder<AppDb>(name = file.path))
        try {
            assertEquals(listOf(100_000L), ledger.dao.balances().first().map { it.balanceCents })
            assertEquals(emptyList(), ledger.dao.points())
            assertTrue(ledger.storePoint(LocalDate(2026, 12, 10)))
            assertEquals(listOf(NetWorth(50_000, 50_000, 10_000)), ledger.dao.points().map { it.figures })
        } finally {
            ledger.close()
        }
        assertUpgraded(file)
    }

    @Test fun aVersion6DatabaseKeepsItsDataAndGetsTheGoalTable() = runTest {
        val file = oldDatabase(6) {
            execSQL("INSERT INTO account (id, name, color, icon, initialCents, deleted, code) VALUES (1, 'Main', 0, 'wallet', 100000, 0, 'A1')")
            execSQL("INSERT INTO net_worth_point (date, cashCents, investedCents, gainCents) VALUES (${LocalDate(2026, 12, 10).toEpochDays()}, 100000, 0, 0)")
        }
        val ledger = Ledger.open(Room.databaseBuilder<AppDb>(name = file.path))
        try {
            assertEquals(listOf(100_000L), ledger.dao.balances().first().map { it.balanceCents })
            assertEquals(listOf(NetWorth(100_000, 0, 0)), ledger.dao.points().map { it.figures })
            assertEquals(emptyList(), ledger.dao.goals())
            assertTrue(ledger.saveGoal(Goal(name = "Wedding", amountCents = 1_200_000, due = YearMonth(2027, 9))))
            assertEquals(listOf(Goal(1, "Wedding", 1_200_000, YearMonth(2027, 9))), ledger.dao.goals())
        } finally {
            ledger.close()
        }
        assertUpgraded(file)
    }

    @Test fun aVersion7DatabaseKeepsItsGoalsAndGetsThePillarChoices() = runTest {
        val file = oldDatabase(7) {
            execSQL("INSERT INTO account (id, name, color, icon, initialCents, deleted, code) VALUES (1, 'Main', 0, 'wallet', 100000, 0, 'A1')")
            execSQL("INSERT INTO holding (id, accountId, symbol, name, quantity, investedCents) VALUES (1, 1, 'SPYY.DE', 'SPDR ACWI', 2.0, 50000)")
            execSQL("INSERT INTO goal (id, name, amountCents, due, position, done) VALUES (1, 'Wedding', 1200000, '2027-09', 0, 0)")
            execSQL(
                "INSERT INTO fund (symbol, matchedIsin, yahoo_type, yahoo_assets, yahoo_sectors, yahoo_country, yahoo_marketCapCurrency, " +
                    "yahoo_fetchedAt, etf_name, etf_assets, etf_countries, etf_sectors, etf_sizes, etf_currencies, etf_top, etf_fetchedAt, " +
                    "user_terPct, user_isin) VALUES ('SPYY.DE', NULL, 'ETF', 'STOCKS=1.0', '', '', '', 1, '', '', '', '', '', '', '[]', 0, " +
                    "0.12, 'IE00B4L5Y983')",
            )
        }
        val ledger = Ledger.open(Room.databaseBuilder<AppDb>(name = file.path))
        try {
            assertEquals(listOf(Goal(1, "Wedding", 1_200_000, YearMonth(2027, 9))), ledger.dao.goals())
            assertEquals(listOf(100_000L), ledger.dao.balances().first().map { it.balanceCents })
            assertEquals(listOf<Int?>(null), ledger.dao.balances().first().map { it.pillar }, "every account sorts itself")
            assertEquals(listOf<Int?>(null), ledger.dao.holdings().map { it.pillar })
            val fund = ledger.dao.fund("SPYY.DE")!!
            assertEquals(TypedDetails(0.12, "IE00B4L5Y983"), fund.typed, "the fund's details are kept and its answer reads as none")
            assertEquals(null, fund.typed.cashLike)
            assertEquals(mapOf(AssetClass.STOCKS to 1.0), fund.yahoo.assets)
            ledger.dao.setAccountPillar(1, 2)
            ledger.dao.setHoldingPillar(1, 0)
            assertEquals(listOf<Int?>(2), ledger.dao.balances().first().map { it.pillar })
            assertEquals(listOf<Int?>(0), ledger.dao.holdings().map { it.pillar })
            ledger.setCashLike("SPYY.DE", false)
            ledger.saveFundDetails("SPYY.DE", TypedDetails(0.3))
            assertEquals(TypedDetails(0.3, cashLike = false), ledger.dao.fund("SPYY.DE")!!.typed, "the fund's details keep the pillars' answer")
        } finally {
            ledger.close()
        }
        assertUpgraded(file)
    }

    @Test fun aVersion8DatabaseGivesTradeRolesOnlyToTheCategoriesTradesAloneUsed() = runTest {
        val day = LocalDate(2026, 12, 1).toEpochDays()
        val file = oldDatabase(8) {
            execSQL("INSERT INTO account (id, name, color, icon, initialCents, deleted, code, pillar) VALUES (1, 'Main', 0, 'wallet', 100000, 0, 'A1', NULL)")
            execSQL(
                "INSERT INTO category (id, name, kind, color, icon) VALUES (1, 'Commissioni', 'EXPENSE', 0, 'other'), " +
                    "(2, 'Tasse', 'EXPENSE', 0, 'other'), (3, 'Minusvalenze', 'EXPENSE', 0, 'other'), (4, 'Plusvalenze', 'INCOME', 0, 'other')",
            )
            execSQL(
                "INSERT INTO txn (kind, amountCents, date, accountId, toAccountId, categoryId, note, recurringId, createdAt) VALUES " +
                    "('EXPENSE', 100, $day, 1, NULL, 1, 'Buy SPDR ACWI', NULL, 0), ('EXPENSE', 120, $day, 1, NULL, 1, 'Sell SPDR ACWI', NULL, 0), " +
                    "('EXPENSE', 312, $day, 1, NULL, 2, 'Tax on SPDR ACWI', NULL, 0), " +
                    "('EXPENSE', 900, $day, 1, NULL, 3, 'Sold SPDR ACWI', NULL, 0), ('EXPENSE', 4000, $day, 1, NULL, 3, 'Perdita fondo', NULL, 0), " +
                    "('INCOME', 700, $day, 1, NULL, 4, 'Sold SPDR ACWI', NULL, 0)",
            )
            // Tasse holds only a trade's tax, but a regular payment of the user's goes into it too.
            execSQL(
                "INSERT INTO recurring (id, name, kind, amountCents, accountId, toAccountId, categoryId, frequency, every, startDate, endDate, posted, active) " +
                    "VALUES (1, 'F24', 'EXPENSE', 10000, 1, NULL, 2, 'YEARLY', 1, $day, NULL, 1, 1)",
            )
            execSQL("INSERT INTO holding (id, accountId, symbol, name, quantity, investedCents, pillar) VALUES (1, 1, 'SPYY.DE', 'SPDR ACWI', 2.0, 50000, NULL)")
        }
        val ledger = Ledger.open(Room.databaseBuilder<AppDb>(name = file.path))
        try {
            assertEquals(mapOf("Commissioni" to TradeRole.FEES), ledger.dao.categories().filter { it.trade != null }.associate { it.name to it.trade })
            assertEquals(6, ledger.dao.allTxns().size)
            ledger.trade(1, TradeSide.SELL, 1.0, 300.0, 50, 25, LocalDate(2026, 12, 2))
            val booked = ledger.dao.allTxns().filter { it.note == "Sell SPDR ACWI" || it.note == "Tax on SPDR ACWI" }
                .map { it.amountCents to ledger.dao.categories().single { c -> c.id == it.categoryId }.name }
            assertEquals(
                setOf(120L to "Commissioni", 50L to "Commissioni", 312L to "Tasse", 25L to "Tasse investimenti"),
                booked.toSet(),
                "the user's Tasse stays theirs",
            )
        } finally {
            ledger.close()
        }
        assertUpgraded(file)
    }

    /** [file] is now at the current version, with Room's identity hash for it, and Android's own table is still there. */
    private fun assertUpgraded(file: File) {
        val connection = BundledSQLiteDriver().open(file.path)
        try {
            assertEquals(CURRENT.toString(), connection.single("PRAGMA user_version"))
            assertEquals(schema(CURRENT).getValue("identityHash").jsonPrimitive.content, connection.single("SELECT identity_hash FROM room_master_table WHERE id = 42"))
            assertEquals("it_IT", connection.single("SELECT locale FROM android_metadata"))
        } finally {
            connection.close()
        }
    }

    private companion object {
        /** The version `AppDb` is at. */
        const val CURRENT = 9
    }

    @Test fun aVersion3DatabaseGetsAccountCodes() = runTest {
        val file = oldDatabase(3) {
            execSQL("INSERT INTO account (id, name, color, icon, initialCents, deleted) VALUES (1, 'Main', 0, 'wallet', 0, 0), (7, 'Risparmi', 0, 'savings', 0, 1)")
        }
        val ledger = Ledger.open(Room.databaseBuilder<AppDb>(name = file.path))
        try {
            assertEquals(listOf("A1", "A7"), ledger.dao.accounts().sortedBy { it.id }.map { it.code })
        } finally {
            ledger.close()
        }
    }
}
