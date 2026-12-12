package app.tasca.data

import app.tasca.domain.Pillars
import app.tasca.domain.PillarsInput
import app.tasca.domain.PillarsResult
import app.tasca.domain.RentChoice
import app.tasca.domain.rentCategory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/**
 * The four pillars on [today], worked out again whenever what they read changes: every account's balance, the
 * holdings with their prices and fund data, the spending over [Pillars.spendingWindow] and the accounts' habits over
 * [Pillars.habitWindow], both without the categories a trade books into. The spending averages the category [rent]
 * picks, as the month recap leaves it out.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun LedgerDao.pillars(today: kotlinx.datetime.LocalDate, rent: RentChoice): Flow<PillarsResult> {
    val (from, to) = Pillars.spendingWindow(today)
    val (habitsFrom, habitsTo) = Pillars.habitWindow(today)
    return categoriesFlow().map { Pillars.tradeCategories(it) to rentCategory(rent, it)?.id }.distinctUntilChanged().flatMapLatest { (trade, rentId) ->
        combine(
            categoryMonths(from, to, null),
            accountHabits(habitsFrom, habitsTo, trade.toList()),
            balances(),
            holdingsFlow(),
            combine(quotesFlow(), fundsFlow(), ::Pair),
        ) { months, habits, accounts, holdings, (quotes, funds) ->
            Pillars.of(
                PillarsInput(
                    accounts, habits, holdings, quotes.associateBy { it.symbol }, funds.associateBy { it.symbol },
                    Pillars.spending(months, trade, today, rentId), today,
                ),
            )
        }
    }
}
