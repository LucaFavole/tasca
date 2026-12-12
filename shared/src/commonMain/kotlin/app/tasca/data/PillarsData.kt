package app.tasca.data

import app.tasca.domain.Pillars
import app.tasca.domain.PillarsInput
import app.tasca.domain.PillarPrefs
import app.tasca.domain.Spending
import app.tasca.domain.PillarsResult
import app.tasca.domain.rentCategory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/**
 * The four pillars on [today], worked out again whenever what they read changes: every account's balance in the
 * order of the list, the holdings with their prices and fund data, the goals, and the spending over
 * [Pillars.spendingWindow], without the categories a trade books into, as Settings' [prefs] say: the rent the spending
 * averages, the everyday account, the targets, and a typed monthly spending, which replaces the one from the expenses.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun LedgerDao.pillars(today: kotlinx.datetime.LocalDate, prefs: PillarPrefs): Flow<PillarsResult> {
    val (from, to) = Pillars.spendingWindow(today)
    return categoriesFlow().map { Pillars.tradeCategories(it) to rentCategory(prefs.rent, it)?.id }.distinctUntilChanged().flatMapLatest { (trade, rentId) ->
        combine(
            categoryMonths(from, to, null),
            balances(),
            holdingsFlow(),
            combine(quotesFlow(), fundsFlow(), ::Pair),
            goalsFlow(),
        ) { months, accounts, holdings, (quotes, funds), goals ->
            Pillars.of(
                PillarsInput(
                    accounts, holdings, quotes.associateBy { it.symbol }, funds.associateBy { it.symbol },
                    prefs.spendingCents?.let { Spending(it, 0, typed = true) } ?: Pillars.spending(months, trade, today, rentId), today,
                    goals = goals, defaultAccount = prefs.defaultExpenseAccount, targets = prefs.targets,
                ),
            )
        }
    }
}
