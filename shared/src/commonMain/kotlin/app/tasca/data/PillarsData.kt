package app.tasca.data

import app.tasca.domain.Pillars
import app.tasca.domain.PillarsInput
import app.tasca.domain.PillarTargets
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
 * The four pillars on [today], worked out again whenever what they read changes: every account's balance in the
 * order of the list, the holdings with their prices and fund data, and the spending over [Pillars.spendingWindow],
 * without the categories a trade books into. The spending averages the category [rent] picks, which the month recap
 * leaves out. The everyday account is [defaultAccount], the default account for expenses picked in Settings, if any,
 * and the first three pillars aim at [targets].
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun LedgerDao.pillars(
    today: kotlinx.datetime.LocalDate, rent: RentChoice, defaultAccount: Long?, targets: PillarTargets = PillarTargets(),
): Flow<PillarsResult> {
    val (from, to) = Pillars.spendingWindow(today)
    return categoriesFlow().map { Pillars.tradeCategories(it) to rentCategory(rent, it)?.id }.distinctUntilChanged().flatMapLatest { (trade, rentId) ->
        combine(
            categoryMonths(from, to, null),
            balances(),
            holdingsFlow(),
            combine(quotesFlow(), fundsFlow(), ::Pair),
        ) { months, accounts, holdings, (quotes, funds) ->
            Pillars.of(
                PillarsInput(
                    accounts, holdings, quotes.associateBy { it.symbol }, funds.associateBy { it.symbol },
                    Pillars.spending(months, trade, today, rentId), today, defaultAccount = defaultAccount, targets = targets,
                ),
            )
        }
    }
}
