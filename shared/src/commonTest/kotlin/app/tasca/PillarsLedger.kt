package app.tasca

import app.tasca.data.Account
import app.tasca.data.CategoryKind
import app.tasca.data.Fund
import app.tasca.data.Goal
import app.tasca.data.Holding
import app.tasca.data.Ledger
import app.tasca.data.LookThrough
import app.tasca.data.Quote
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.AssetClass
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth

/**
 * The pillars plan's worked example, made up, in a seeded ledger on [today]. Over the 6 complete months before
 * [today]'s, Main pays 17 expenses of 97,50 € a month and Savings 3 (1.657,50 € and 292,50 € of 1.950 €), and
 * 300 € moves from Main to Savings each month. Main ends with 4.200 € and Savings with [savings]. Broker's cash is all
 * in a money market ETF worth 6.000 €, a World ETF worth 18.500 € and an Emerging ETF worth 4.300 €, with extraETF's
 * mixes. No expense is in a category the month recap would take for rent. With [goals], the Wedding, 12.000 € in 9
 * months, then a new car, 9.000 € in 18 months ([WEDDING_IN] and [CAR_IN]).
 */
internal suspend fun Ledger.seedPillars(today: LocalDate, savings: Long = 14_800_00, goals: Boolean = false) {
    ensureSeeded()
    val categories = dao.categories().filter { it.kind == CategoryKind.EXPENSE }
    val (food, outings) = listOf("Alimentari", "Svago").map { name -> categories.single { it.name == name }.id }
    val main = dao.accounts().first()
    saveAccount(main.copy(name = "Main", initialCents = 4_200_00 + 6 * (17 * 97_50 + 300_00)))
    val saving = saveAccount(Account(name = "Savings", color = 0, initialCents = savings + 6 * (3 * 97_50 - 300_00)))
    val broker = saveAccount(Account(name = "Broker", color = 0, initialCents = 25_000_00))
    dao.insertTxns(
        (1..6).flatMap { m ->
            val date = today.yearMonth.minus(m, DateTimeUnit.MONTH).firstDay.let { LocalDate(it.year, it.month, 3) }
            List(17) { Txn(kind = TxnKind.EXPENSE, amountCents = 97_50, date = date, accountId = main.id, categoryId = food) } +
                List(3) { Txn(kind = TxnKind.EXPENSE, amountCents = 97_50, date = date, accountId = saving, categoryId = outings) } +
                Txn(kind = TxnKind.TRANSFER, amountCents = 300_00, date = date, accountId = main.id, toAccountId = saving)
        },
    )
    for ((symbol, name, cost, value) in listOf(
        Held("MM", "Money market ETF", 6_000_00, 6_000_00),
        Held("WORLD", "World ETF", 15_000_00, 18_500_00),
        Held("EM", "Emerging ETF", 4_000_00, 4_300_00),
    )) {
        dao.upsertHolding(Holding(accountId = broker, symbol = symbol, name = name, quantity = 100.0, investedCents = cost))
        dao.upsertQuotes(listOf(Quote(symbol, value / 10_000.0, null, "EUR", 1.0, 1)))
        val mix = if (symbol == "MM") mapOf(AssetClass.CASH to 1.0) else mapOf(AssetClass.STOCKS to 0.99, AssetClass.CASH to 0.01)
        dao.upsertFund(Fund(symbol, extraEtf = LookThrough(assets = mix, fetchedAt = 1)))
    }
    if (goals) {
        saveGoal(Goal(name = "Wedding", amountCents = 12_000_00, due = today.yearMonth.plus(WEDDING_IN, DateTimeUnit.MONTH)))
        saveGoal(Goal(name = "New car", amountCents = 9_000_00, due = today.yearMonth.plus(CAR_IN, DateTimeUnit.MONTH)))
    }
}

/** How many months ahead [seedPillars]'s goals are due. */
internal const val WEDDING_IN = 9
internal const val CAR_IN = 18

private data class Held(val symbol: String, val name: String, val cost: Long, val value: Long)
