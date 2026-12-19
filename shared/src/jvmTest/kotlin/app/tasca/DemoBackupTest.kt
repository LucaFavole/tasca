package app.tasca

import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import app.tasca.data.Holding
import app.tasca.data.Ledger
import app.tasca.data.NetWorth
import app.tasca.data.NetWorthPoint
import app.tasca.data.Recurring
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.Frequency
import app.tasca.domain.MonthRecap
import app.tasca.domain.Recap
import app.tasca.domain.RentChoice
import app.tasca.domain.Trade
import app.tasca.domain.TradeSide
import app.tasca.domain.lossCategory
import app.tasca.domain.rentCategory
import app.tasca.domain.today
import app.tasca.io.LedgerSheets
import app.tasca.io.Xlsx
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import java.io.File
import kotlin.math.PI
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * tasca-demo.xlsx: a made-up backup for trying Tasca on a phone that must never hold real data, and for the full iPhone
 * check (`.github/workflows/ios-full.yml`), which imports it through the Files app. Its dates follow the day it is made,
 * and last month is the quiet one, so the month recap has a good month to show on any day. The file is written only
 * with -Pscreenshots=<folder>, where it goes; the rest is checked on every run.
 */
class DemoBackupTest {
    @Test fun lastMonthIsAGoodMonthWhateverTheMonth() = runBlocking {
        for (month in 1..12) {
            val today = LocalDate(2027, month, 1)
            val ledger = DemoBackup(today).build()
            assertIs<Recap.Good>(ledger.recapOfMonthBefore(today), "the recap of the month before $today")
            ledger.close()
        }
    }

    @Test fun theDemoBackupRoundTrips() = runBlocking {
        val today = today()
        val ledger = DemoBackup(today).build()
        val bytes = Xlsx.write(ledger.exportBook("EUR", mapOf("currency" to "EUR")))
        val file = shots?.let { File(it, "tasca-demo.xlsx").apply { writeBytes(bytes) } }

        // As a fresh install imports it.
        val fresh = inMemoryLedger()
        fresh.ensureSeeded()
        val parsed = LedgerSheets.read(Xlsx.read(bytes))
        assertEquals(emptyList(), parsed.problems)
        val result = fresh.import(parsed)
        assertEquals(ledger.summary(), fresh.summary())
        val recap = fresh.recapOfMonthBefore(today)
        assertIs<Recap.Good>(recap)

        val txns = fresh.dao.allTxns()
        println("DEMO file: ${file?.absolutePath ?: "not written"} (${bytes.size} bytes), made on $today")
        println("DEMO txns ${txns.size}, from ${txns.minOf { it.date }} to ${txns.maxOf { it.date }}")
        println("DEMO import $result")
        println("DEMO last month's recap $recap")
        ledger.close()
        fresh.close()
    }

    /** What an import must bring over: the counts, the balances, the holdings, the regular payments and the last point. */
    private suspend fun Ledger.summary() = listOf(
        dao.allTxns().size, dao.accounts().size, dao.holdings().size, dao.allRecurring().size, dao.points().size,
        dao.balanceList().associate { it.name to it.balanceCents }, dao.holdings().associate { it.symbol to (it.quantity to it.investedCents) },
        dao.allRecurring().associate { it.name to it.posted }, dao.points().last(),
    )

    /** The recap's verdict on the month before [today], as the app judges it. */
    private suspend fun Ledger.recapOfMonthBefore(today: LocalDate): Recap? {
        val month = today.yearMonth.minus(1, DateTimeUnit.MONTH)
        val (from, to) = MonthRecap.window(month)
        val cats = dao.categories()
        return MonthRecap.judge(month, dao.categoryMonths(from, to, null).first(), rentCategory(RentChoice.Guessed, cats), lossCategory(cats))?.recap
    }
}

/**
 * Two years of invented expenses, pay, rent and savings up to [today], three ETF holdings bought over time, and a net
 * worth point a day. The same [today] always gives the same ledger.
 */
private class DemoBackup(private val today: LocalDate) {
    private val start = today.yearMonth.minus(24, DateTimeUnit.MONTH).firstDay
    private val lastMonth = today.yearMonth.minus(1, DateTimeUnit.MONTH)
    private val random = Random(2026)

    /**
     * How much each month's day-to-day spending is of an ordinary one, from the first month to this one: some above, some
     * below, and last month, the quiet one, well under.
     */
    private val factors = listOf(
        1.10, 0.90, 0.95, 1.00, 1.15, 1.00, 0.90, 1.05, 1.10, 1.00, 0.95, 1.00,
        1.15, 0.85, 0.95, 1.05, 1.00, 1.10, 0.95, 1.25, 1.10, 0.90, 1.20, 0.70, 1.00,
    )

    private val names = mapOf(
        "SWDA.MI" to "iShares Core MSCI World UCITS ETF",
        "EIMI.MI" to "iShares Core MSCI EM IMI UCITS ETF",
        "EONR.MI" to "Euro Overnight Return UCITS ETF",
    )

    /** The buys, the last one three months ago: the day, the ETF, the shares. */
    private val buys = listOf(
        Triple(date(1, 15), "SWDA.MI", 20.0), Triple(date(2, 17), "EONR.MI", 15.0), Triple(date(3, 17), "EIMI.MI", 60.0),
        Triple(date(6, 16), "SWDA.MI", 15.0), Triple(date(11, 17), "SWDA.MI", 15.0), Triple(date(14, 16), "EIMI.MI", 40.0),
        Triple(date(16, 15), "SWDA.MI", 10.0), Triple(date(18, 15), "EONR.MI", 10.0), Triple(date(21, 15), "SWDA.MI", 10.0),
    )

    /** Day [day] of the month [months] after the first. */
    private fun date(months: Int, day: Int) = start.plus(months, DateTimeUnit.MONTH).plus(day - 1, DateTimeUnit.DAY)

    /** An invented price path in euros for each ETF, from the first day to today. */
    private fun price(symbol: String, day: LocalDate): Double {
        val t = start.daysUntil(day).toDouble() / start.daysUntil(today)
        val p = when (symbol) {
            "SWDA.MI" -> 92.0 + 14.0 * t + 3.0 * sin(t * 2 * PI * 3)
            "EIMI.MI" -> 30.5 + 4.0 * t + 1.2 * sin(t * 2 * PI * 2.5 + 1)
            else -> 50.0 + 1.5 * t
        }
        return (p * 100).roundToLong() / 100.0
    }

    private fun cents(from: Int, to: Int, step: Int = 50) = (random.nextInt(from / step, to / step + 1) * step).toLong()

    /** A day of [month] up to today. */
    private fun dayIn(month: YearMonth): LocalDate {
        val last = minOf(month.lastDay, today)
        return month.firstDay.plus(random.nextInt(0, month.firstDay.daysUntil(last) + 1), DateTimeUnit.DAY)
    }

    suspend fun build(): Ledger = inMemoryLedger().also { ledger ->
        ledger.ensureSeeded()
        val main = ledger.dao.accounts().single()
        ledger.saveAccount(main.copy(initialCents = 320_000))
        val savings = ledger.saveAccount(Defaults.account("Risparmi", 1).copy(initialCents = 640_000))
        val cats = ledger.dao.categories()
        fun expense(name: String) = cats.first { it.kind == CategoryKind.EXPENSE && it.name == name }.id
        fun income(name: String) = cats.first { it.kind == CategoryKind.INCOME && it.name == name }.id

        // Regular payments, posted up to today by the app's own rule.
        fun monthly(name: String, kind: TxnKind, cents: Long, category: Long?, first: LocalDate, every: Int = 1, to: Long? = null) =
            Recurring(name = name, kind = kind, amountCents = cents, accountId = main.id, toAccountId = to, categoryId = category,
                frequency = Frequency.MONTHLY, every = every, startDate = first)
        listOf(
            monthly("Affitto", TxnKind.EXPENSE, 78_000, expense("Casa"), date(0, 1)),
            monthly("Luce e gas", TxnKind.EXPENSE, 8_500, expense("Bollette"), date(0, 20), every = 2),
            monthly("Streaming", TxnKind.EXPENSE, 1_299, expense("Abbonamenti"), date(0, 5)),
            monthly("Palestra", TxnKind.EXPENSE, 3_900, expense("Attività fisica"), date(0, 10)),
            monthly("Risparmio", TxnKind.TRANSFER, 30_000, null, date(0, 28), to = savings),
        ).forEach { ledger.dao.upsertRecurring(it) }
        ledger.postDueRecurring(today)

        val txns = mutableListOf<Txn>()
        fun spend(month: YearMonth, category: String, cents: Long, note: String) {
            txns += Txn(kind = TxnKind.EXPENSE, amountCents = cents, date = dayIn(month), accountId = main.id, categoryId = expense(category), note = note)
        }
        var month = start.yearMonth
        var index = 0
        while (month <= today.yearMonth) {
            val f = factors[index]
            fun scaled(cents: Long) = ((cents * f).roundToLong() / 10) * 10
            val calendarMonth = month.month.ordinal + 1
            // The quiet month has none of the one-offs: a trip or Christmas would make it a usual month, or more.
            val quiet = month == lastMonth
            repeat(random.nextInt(10, 15)) { spend(month, "Caffè", listOf(120L, 130L, 150L, 180L, 250L, 320L).random(random), listOf("caffè", "cappuccino", "cornetto e caffè", "caffè al bar").random(random)) }
            repeat(random.nextInt(7, 10)) { spend(month, "Alimentari", scaled(cents(1_500, 6_500)), listOf("spesa", "spesa settimanale", "frutta e verdura", "panetteria", "supermercato").random(random)) }
            repeat(random.nextInt(2, 5)) { spend(month, "Svago", scaled(cents(1_000, 6_000, 100)), listOf("pizza", "cinema", "aperitivo", "concerto", "libro", "sushi").random(random)) }
            repeat(2) { spend(month, "Trasporti", scaled(cents(4_500, 6_000, 100)), "benzina") }
            repeat(random.nextInt(0, 3)) { spend(month, "Trasporti", scaled(cents(800, 2_500)), listOf("treno", "parcheggio", "autobus").random(random)) }
            if (random.nextInt(3) > 0) spend(month, "Salute", scaled(cents(800, 2_500)), "farmacia")
            if (!quiet) {
                if (random.nextInt(3) == 0 || calendarMonth in listOf(3, 10)) spend(month, "Roba da vestire", scaled(cents(3_000, 9_000, 100)), listOf("maglione", "scarpe", "jeans", "giacca").random(random))
                if (random.nextInt(4) == 0) spend(month, "Famiglia", scaled(cents(2_000, 5_000, 100)), "cena di famiglia")
                if (random.nextInt(3) == 0) spend(month, "Altro", scaled(cents(1_000, 3_000, 100)), "varie")
                if (calendarMonth in listOf(4, 7)) spend(month, "Regali", scaled(cents(2_500, 4_000, 100)), "regalo compleanno")
                if (calendarMonth == 12) repeat(3) { spend(month, "Regali", cents(2_000, 6_000, 100), "regali di Natale") }
                if (calendarMonth == 8) {
                    spend(month, "Viaggi", 12_000, "treno vacanze")
                    spend(month, "Viaggi", cents(30_000, 40_000, 1_000), "hotel")
                }
                if (index == 4) spend(month, "Viaggi", 15_000, "weekend al mare")
                if (index == 9) spend(month, "Istruzione", 12_000, "corso di inglese")
                if (random.nextInt(6) == 0) spend(month, "Istruzione", scaled(cents(1_500, 4_000, 100)), "libri")
            }

            val pay = month.firstDay.plus(26, DateTimeUnit.DAY)
            if (pay <= today) txns += Txn(kind = TxnKind.INCOME, amountCents = 215_000, date = pay, accountId = main.id, categoryId = income("Stipendio"), note = "stipendio")
            val thirteenth = month.firstDay.plus(14, DateTimeUnit.DAY)
            if (calendarMonth == 12 && thirteenth <= today) {
                txns += Txn(kind = TxnKind.INCOME, amountCents = 215_000, date = thirteenth, accountId = main.id, categoryId = income("Stipendio"), note = "tredicesima")
            }
            if (month.lastDay <= today) {
                txns += Txn(kind = TxnKind.INCOME, amountCents = cents(400, 900, 10), date = month.lastDay, accountId = savings, categoryId = income("Interessi"), note = "interessi conto")
            }
            if (random.nextInt(5) == 0) txns += Txn(kind = TxnKind.INCOME, amountCents = cents(2_000, 6_000, 100), date = dayIn(month), accountId = main.id, categoryId = income("Rimborsi"), note = "rimborso spese")
            month = month.plus(1, DateTimeUnit.MONTH)
            index++
        }
        ledger.dao.insertTxns(txns)

        // The ETFs, in the savings account, bought over time through the app's own trade, with its fee.
        for (symbol in names.keys) ledger.dao.upsertHolding(Holding(accountId = savings, symbol = symbol, name = names.getValue(symbol), quantity = 0.0, investedCents = 0))
        val ids = ledger.dao.holdings().associate { it.symbol to it.id }
        for ((day, symbol, shares) in buys) ledger.trade(ids.getValue(symbol), TradeSide.BUY, shares, price(symbol, day), 295, 0, day)

        ledger.dao.insertPoints(points(ledger))
    }

    /**
     * A net worth point a day from the first day to today, from the ledger's own transactions and the buys: cash is the
     * accounts' total less what was invested, invested is the buys' cost, and the gain is their value at the invented
     * prices less that cost.
     */
    private suspend fun points(ledger: Ledger): List<NetWorthPoint> {
        val opening = ledger.dao.accounts().sumOf { it.initialCents }
        val byDay = ledger.dao.allTxns().groupBy { it.date }
        val out = ArrayList<NetWorthPoint>()
        var total = opening
        var day = start
        while (day <= today) {
            for (t in byDay[day].orEmpty()) total += when (t.kind) {
                TxnKind.INCOME -> t.amountCents
                TxnKind.EXPENSE -> -t.amountCents
                TxnKind.TRANSFER -> 0
            }
            val held = buys.filter { it.first <= day }
            val invested = held.sumOf { (d, s, n) -> Trade.cents(n, price(s, d)) }
            val value = held.groupBy { it.second }.entries.sumOf { (s, b) -> Trade.cents(b.sumOf { it.third }, price(s, day)) }
            out += NetWorthPoint(day, NetWorth(total - invested, invested, value - invested))
            day = day.plus(1, DateTimeUnit.DAY)
        }
        return out
    }
}
