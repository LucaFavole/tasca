package app.tasca.data

import androidx.room.AutoMigration
import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.DeleteColumn
import androidx.room.RenameColumn
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.TypeConverters
import androidx.room.immediateTransaction
import androidx.room.migration.AutoMigrationSpec
import androidx.room.useWriterConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.execSQL
import app.tasca.domain.Trade
import app.tasca.domain.TradeSide
import app.tasca.io.AccountSheetRow
import app.tasca.io.BudgetSheetRow
import app.tasca.io.CategorySheetRow
import app.tasca.io.Config
import app.tasca.io.FundSheetRow
import app.tasca.io.GoalSheetRow
import app.tasca.io.HoldingSheetRow
import app.tasca.io.LedgerSheets
import app.tasca.io.ParsedWorkbook
import app.tasca.io.PointSheetRow
import app.tasca.io.ExtraEtfClient
import app.tasca.io.FundName
import app.tasca.io.Http
import app.tasca.io.NoResponse
import app.tasca.io.OnvistaClient
import app.tasca.io.RecurringSheetRow
import app.tasca.io.SheetRow
import app.tasca.io.SourceUnavailable
import app.tasca.io.YahooClient
import app.tasca.io.httpGet
import app.tasca.domain.AssetClass
import app.tasca.domain.Isin
import app.tasca.domain.alreadyPosted
import app.tasca.domain.today
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

@Database(
    entities = [
        Account::class, Category::class, Txn::class, Recurring::class, Budget::class, Holding::class, Quote::class, Fund::class,
        NetWorthPoint::class, Goal::class,
    ],
    version = 9,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2, spec = AppDb.TotalIsEverything::class),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4, spec = AppDb.AccountCodes::class),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9, spec = AppDb.TradeCategories::class),
    ],
)
@TypeConverters(Converters::class)
@ConstructedBy(AppDbConstructor::class)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): LedgerDao

    @DeleteColumn(tableName = "account", columnName = "includeInTotal")
    @RenameColumn(tableName = "account", fromColumnName = "archived", toColumnName = "deleted")
    class TotalIsEverything : AutoMigrationSpec

    class AccountCodes : AutoMigrationSpec {
        override fun onPostMigrate(connection: SQLiteConnection) = connection.execSQL("UPDATE account SET code = 'A' || id")
    }

    /** Gives each trade role to the category trades booked into until now, found by its name. */
    class TradeCategories : AutoMigrationSpec {
        override fun onPostMigrate(connection: SQLiteConnection) {
            for (role in TradeRole.entries) connection.prepare(FLAG_TRADE_CATEGORY).use { statement ->
                listOf(role.name, role.defaultName.lowercase(), role.booked, role.alsoBooked).forEachIndexed { i, value -> statement.bindText(i + 1, value) }
                statement.step()
            }
        }
    }
}

@Suppress("KotlinNoActualForExpect")
expect object AppDbConstructor : RoomDatabaseConstructor<AppDb> {
    override fun initialize(): AppDb
}

/**
 * [keptAccounts]: accounts already in use whose opening balance, state or investments in the file were ignored.
 * [fresh]: the phone had no transactions before, so the file's settings may replace the current ones.
 * [newPoints], [replacedPoints] and [unchangedPoints]: the file's net worth days that the phone didn't have, those it had
 * with other figures, which the file's replaced, and those it had just the same.
 * [newGoals] and [replacedGoals]: the file's goals the phone didn't have, and those it had by name with other figures.
 * [rejected]: the file's transfers and regular payments left out because both their accounts are the same one, such as
 * one named and another found by its code.
 */
data class ImportResult(
    val added: Int, val skipped: Int, val newAccounts: Int, val newCategories: Int, val keptAccounts: Int,
    val newRecurring: Int = 0, val newBudgets: Int = 0, val fresh: Boolean = false,
    val newPoints: Int = 0, val replacedPoints: Int = 0, val unchangedPoints: Int = 0,
    val newGoals: Int = 0, val replacedGoals: Int = 0, val rejected: Int = 0,
)

/** What deleting an account does with its balance, so a deleted account does not leave it in the Total. */
sealed interface Closing {
    /** A transfer with [accountId] brings the balance to zero: that account pays a debt or receives what is left. The Total doesn't change. */
    data class Settle(val accountId: Long) : Closing

    /** The balance goes to zero with no transaction, so the Total changes by it. Its transactions stay in the history. */
    data object WriteOff : Closing

    /**
     * Every transaction, regular payment and investment, and the opening balance, move to [accountId], and the
     * account goes. Transfers between the two disappear, since they would go from an account to itself. The Total doesn't change.
     */
    data class MergeInto(val accountId: Long) : Closing
}

/**
 * A price refresh got no price for any held symbol. [answered] is whether Yahoo answered at least one request, such
 * as with "no such symbol", rather than the network giving no response at all.
 */
class NoPrices(val answered: Boolean, cause: Throwable) : Exception("No price for any held symbol", cause)

/** Where fund data comes from. */
enum class FundSource(val label: String) { YAHOO("Yahoo Finance"), EXTRA_ETF("extraETF"), ONVISTA("onvista") }

/**
 * What one fund data update did. [updated] of the [held] symbols got new data from at least one source, or lost an
 * ISIN match that no longer holds. [needIsin] are the funds still without an ISIN, whose countries stay unknown
 * until the user gives one, leaving out funds whose Yahoo data says they hold no stocks;
 * [unknownIsin] the funds whose ISIN extraETF has no data for. [unavailable] are the sources that did not answer and
 * were not asked again. [lastFetchedAt] is when the newest stored fund data of a held symbol was fetched.
 */
data class FundRefresh(
    val updated: Int,
    val held: Int,
    val needIsin: List<String>,
    val unknownIsin: List<String>,
    val unavailable: Set<FundSource>,
    val lastFetchedAt: Long?,
)

/** The single entry point for reading and changing the user's money data; every market request goes through [http]. */
class Ledger(private val db: AppDb, http: Http = ::httpGet) {
    val dao = db.dao()
    val yahoo = YahooClient(http)
    private val extraEtf = ExtraEtfClient(http)
    private val onvista = OnvistaClient(http)

    suspend fun ensureSeeded() = transaction {
        if (dao.accounts().isEmpty() && dao.categories().isEmpty()) {
            saveAccount(Defaults.account("Main", 0))
            Defaults.categories().forEach { dao.upsertCategory(it) }
        }
    }

    /** Posts every due occurrence of every active recurring payment. Safe to call any number of times. */
    suspend fun postDueRecurring(today: LocalDate = today()): Int = transaction {
        var count = 0
        for (r in dao.activeRecurring()) {
            var cur = r
            while (!cur.finished && cur.nextDate <= today) {
                dao.upsertTxn(cur.toTxn())
                cur = cur.copy(posted = cur.posted + 1)
                count++
            }
            if (cur != r) dao.upsertRecurring(cur)
        }
        count
    }

    /**
     * Saves a regular payment, counting the payments it has already posted from the row as stored now, not from the copy
     * an edit screen read when it opened: a payment posted meanwhile, as the app comes back, is never posted twice.
     */
    suspend fun saveRecurring(r: Recurring): Long = transaction {
        dao.upsertRecurring(r.copy(posted = alreadyPosted(dao.recurring(r.id), r)))
    }

    /** Inserts or updates an account, giving a new one the next free code. */
    suspend fun saveAccount(a: Account): Long = transaction {
        dao.upsertAccount(if (a.code.isEmpty()) a.copy(code = nextCode(dao.accounts())) else a)
    }

    private fun nextCode(accounts: List<Account>) =
        "A" + ((accounts.mapNotNull { it.code.removePrefix("A").toIntOrNull() }.maxOrNull() ?: 0) + 1)

    /**
     * Removes an unused account; an account with history is hidden instead, so its history stays intact.
     * [closing] first deals with what it holds; without one, its balance stays in the Total. An account already
     * deleted can be closed again this way, which is how a balance left in the Total is settled later.
     */
    suspend fun deleteAccount(id: Long, closing: Closing? = null, date: LocalDate = today()) = transaction {
        when (closing) {
            null -> Unit
            is Closing.Settle -> {
                val balance = dao.balance(id)
                if (balance != 0L) dao.upsertTxn(Txn(
                    kind = TxnKind.TRANSFER, amountCents = kotlin.math.abs(balance), date = date,
                    accountId = if (balance > 0) id else closing.accountId,
                    toAccountId = if (balance > 0) closing.accountId else id,
                    note = "Account closed",
                ))
            }
            Closing.WriteOff -> dao.addToOpening(id, -dao.balance(id))
            is Closing.MergeInto -> {
                val to = closing.accountId
                dao.deleteTransfersBetween(id, to)
                dao.deleteRecurringTransfersBetween(id, to)
                dao.moveTxns(id, to)
                dao.moveRecurring(id, to)
                dao.moveHoldings(id, to)
                dao.addToOpening(to, dao.accounts().first { it.id == id }.initialCents)
            }
        }
        if (dao.accountUsage(id) == 0 && dao.holdingCount(id) == 0) dao.removeAccount(id)
        else {
            dao.hideAccount(id)
            dao.pauseRecurringOf(id)
        }
    }

    /**
     * Fetches today's price of every held symbol, plus the exchange rates into [appCurrency]. Returns the symbols that
     * failed, which keep their last price; throws [NoPrices] when none got a price.
     */
    suspend fun refreshQuotes(appCurrency: String): List<String> {
        val rates = HashMap<String, Double>()
        val failed = mutableListOf<String>()
        var lastError: Throwable? = null
        var answered = false
        val symbols = dao.heldSymbols()
        val quotes = symbols.mapNotNull { symbol ->
            runCatching {
                val p = yahoo.price(symbol)
                answered = true
                val rate = rates.getOrPut(p.currency) { yahoo.rate(p.currency, appCurrency) }
                Quote(symbol, p.price, p.previousClose, p.currency, rate, Clock.System.now().toEpochMilliseconds())
            }.onFailure {
                failed += symbol
                lastError = it
                if (it !is NoResponse) answered = true
            }.getOrNull()
        }
        if (symbols.isNotEmpty() && quotes.isEmpty()) throw NoPrices(answered, lastError!!)
        dao.upsertQuotes(quotes)
        return failed
    }

    /**
     * Stores [day]'s net worth point, the figures on top of Accounts at the prices stored now. A day keeps the first
     * point stored for it, and nothing is stored while there is nothing to show: no transaction, no holding and no
     * opening balance. Returns whether it stored the point.
     */
    suspend fun storePoint(day: LocalDate): Boolean = transaction {
        if (dao.hasPoint(day) || !dao.holdsAnything()) return@transaction false
        val portfolio = Portfolio.of(dao.holdings(), dao.quotes().associateBy { it.symbol })
        dao.insertPoints(listOf(NetWorthPoint(day, NetWorth.of(dao.balanceList(), portfolio))))
        true
    }

    /**
     * Fetches what every held symbol is made of, when the user asks for it. Yahoo gives a stock's country, sector and
     * size, and a fund's asset mix, sectors and TER. With an ISIN, extraETF gives a fund's countries, sectors, sizes,
     * currencies and largest positions; an ISIN the user set is always asked for, whatever Yahoo's type. A stock, a
     * cryptocurrency or the like, and a symbol Yahoo has never answered for, are not looked up.
     * A fund without an ISIN the user set is matched again on every update: onvista must find exactly one fund with
     * the holding's name, and extraETF's name for that ISIN must be the holding's too. Otherwise the fund keeps no
     * matched ISIN and asks the user for one; only when onvista or extraETF can't be asked does the stored match stay.
     * Each source replaces only its own part of a fund row, and only with data: a failed, unknown or empty answer
     * keeps what is stored, and an answer that lacks a part, such as the countries, keeps that part as stored. A
     * source that does not answer is not asked again in this update.
     */
    suspend fun refreshFunds(now: Long = Clock.System.now().toEpochMilliseconds()): FundRefresh {
        val symbols = dao.heldSymbols()
        val names = dao.holdings().groupBy { it.symbol }.mapValues { it.value.first().name }
        val unavailable = mutableSetOf<FundSource>()
        val usdRates = HashMap<String, Double?>()
        val needIsin = mutableListOf<String>()
        val unknownIsin = mutableListOf<String>()
        var updated = 0

        fun <T> ask(source: FundSource, request: () -> T): T? {
            if (source in unavailable) return null
            return try {
                request()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SourceUnavailable) {
                unavailable += source
                null
            } catch (e: Exception) {
                null
            }
        }

        for (symbol in symbols) {
            val stored = dao.fund(symbol) ?: Fund(symbol)
            val name = names[symbol].orEmpty()
            val userIsin = stored.typed.isin
            val answer = ask(FundSource.YAHOO) { yahoo.fundProfile(symbol) }
            val profile = answer?.takeUnless { it.isEmpty }?.let { inUsd(it, usdRates) }?.copy(fetchedAt = now)
            val known = profile?.over(stored.yahoo) ?: stored.yahoo
            var matched = stored.matchedIsin
            var look: LookThrough? = null
            when {
                userIsin != null -> ask(FundSource.EXTRA_ETF) { extraEtf.fund(userIsin) }?.let {
                    if (it.isEmpty) unknownIsin += symbol else look = it
                }
                answer == null && known.isEmpty || known.isStock || known.isOther -> Unit
                else -> {
                    var searched = false
                    val onvistaIsin = ask(FundSource.ONVISTA) { onvista.findIsin(symbol, name).also { searched = true } }
                        ?.takeUnless { it == stored.typed.rejectedIsin }
                    val candidate = if (searched) onvistaIsin else stored.matchedIsin
                    if (searched) matched = null
                    if (candidate != null) {
                        val found = ask(FundSource.EXTRA_ETF) { extraEtf.fund(candidate) }
                        when {
                            found == null -> matched = stored.matchedIsin
                            !found.isEmpty && FundName.same(found.name, name) -> { matched = candidate; look = found }
                            else -> matched = null
                        }
                    }
                    if (matched == null && (known.assets.isEmpty() || (known.assets[AssetClass.STOCKS] ?: 0.0) > 0)) needIsin += symbol
                }
            }
            if (profile == null && look == null && matched == stored.matchedIsin) continue
            transaction {
                val current = dao.fund(symbol) ?: Fund(symbol)
                var next = current.copy(yahoo = profile?.over(current.yahoo) ?: current.yahoo)
                if (current.typed.isin == userIsin) {
                    next = next.copy(matchedIsin = matched?.takeUnless { it == current.typed.rejectedIsin })
                    if (next.isin != current.isin) next = next.copy(extraEtf = LookThrough())
                    if (next.isin == (userIsin ?: matched)) look?.let { next = next.copy(extraEtf = it.copy(fetchedAt = now).over(next.extraEtf)) }
                }
                dao.upsertFund(next)
            }
            updated++
        }
        val lastFetchedAt = dao.funds().filter { it.symbol in symbols }
            .maxOfOrNull { maxOf(it.yahoo.fetchedAt, it.extraEtf.fetchedAt) }?.takeIf { it > 0 }
        return FundRefresh(updated, symbols.size, needIsin, unknownIsin, unavailable, lastFetchedAt)
    }

    /** [profile] with its market cap in USD, the rate fetched once per currency; as it was when there is no rate. */
    private fun inUsd(profile: FundProfile, rates: HashMap<String, Double?>): FundProfile {
        val cap = profile.marketCap ?: return profile
        val currency = profile.marketCapCurrency
        if (currency == "USD") return profile
        if (currency !in rates) rates[currency] = runCatching { yahoo.rate(currency, "USD") }.getOrNull()
        val rate = rates[currency] ?: return profile
        return profile.copy(marketCap = cap * rate, marketCapCurrency = "USD")
    }

    /**
     * Saves what the user typed for [symbol], for every account holding it; the fetched data stays as it is, except
     * that a [TypedDetails.rejectedIsin] equal to the matched ISIN drops that match and the data that came with it.
     */
    suspend fun saveFundDetails(symbol: String, typed: TypedDetails) = transaction {
        require(typed.isValid) { "The TER must be between 0 and 20% and the ISIN must be valid" }
        val old = dao.fund(symbol) ?: Fund(symbol)
        // The fund details screen doesn't show the pillars' answer, so it keeps the one the fund has.
        dao.upsertFund(old.withTyped(typed.copy(cashLike = old.typed.cashLike)))
    }

    /** Whether [symbol] counts as cash for the pillars, once for every account holding it: null to go by its fund data. */
    suspend fun setCashLike(symbol: String, cashLike: Boolean?) = transaction {
        val old = dao.fund(symbol) ?: Fund(symbol)
        dao.upsertFund(old.copy(typed = old.typed.copy(cashLike = cashLike)))
    }

    /** Puts every account, holding and fund back to sorting itself in the pillars. */
    suspend fun resetPillarChoices() = transaction {
        dao.clearAccountPillars()
        dao.clearHoldingPillars()
        dao.clearCashLike()
    }

    /**
     * Keeps the ISIN the user picked when adding [symbol] through an ISIN search. It fills in only a symbol with no
     * ISIN the user set; anything that isn't a valid ISIN is ignored.
     */
    suspend fun rememberIsin(symbol: String, isin: String) = transaction {
        val valid = Isin.parse(isin) ?: return@transaction
        val fund = dao.fund(symbol) ?: Fund(symbol)
        if (fund.typed.isin == null) dao.upsertFund(fund.withTyped(fund.typed.copy(isin = valid)))
    }

    /**
     * Buys or sells shares of a holding inside its account. The money moves between the account's cash and the
     * holding, so the balance is unchanged; only the fee and, on a sale, the realised result become transactions.
     */
    suspend fun trade(holdingId: Long, side: TradeSide, shares: Double, unitPrice: Double, feeCents: Long, taxCents: Long, date: LocalDate) =
        transaction {
            val h = dao.holding(holdingId) ?: error("Holding not found")
            val p = Trade.apply(side, h.quantity, h.investedCents, shares, unitPrice)
            if (p.quantity == 0.0) dao.deleteHolding(h.id) else dao.upsertHolding(h.copy(quantity = p.quantity, investedCents = p.investedCents))
            val verb = if (side == TradeSide.BUY) "Buy" else "Sell"
            if (feeCents > 0) {
                dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = feeCents, date = date, accountId = h.accountId,
                    categoryId = tradeCategoryId(TradeRole.FEES), note = "$verb ${h.name}"))
            }
            if (taxCents > 0) {
                dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = taxCents, date = date, accountId = h.accountId,
                    categoryId = tradeCategoryId(TradeRole.TAX), note = "Tax on ${h.name}"))
            }
            if (p.realizedCents != 0L) {
                val gain = p.realizedCents > 0
                dao.upsertTxn(Txn(
                    kind = if (gain) TxnKind.INCOME else TxnKind.EXPENSE, amountCents = kotlin.math.abs(p.realizedCents), date = date,
                    accountId = h.accountId,
                    categoryId = if (gain) categoryId(Defaults.GAINS, CategoryKind.INCOME) else tradeCategoryId(TradeRole.LOSSES),
                    note = "Sold ${h.name}",
                ))
            }
        }

    private suspend fun categoryId(name: String, kind: CategoryKind): Long =
        dao.category(kind, name)?.id ?: dao.upsertCategory(Defaults.category(name, kind, dao.categories().size))

    /**
     * The category [role]'s bookings go into, made when there is none. It takes the role's default name, or, when the
     * user already has a category called that, the name with "investimenti" after it, so their own stays theirs.
     */
    private suspend fun tradeCategoryId(role: TradeRole): Long {
        val categories = dao.categories()
        categories.firstOrNull { it.trade == role }?.let { return it.id }
        val taken = categories.filter { it.kind == CategoryKind.EXPENSE }.map { it.name.trim().lowercase() }.toSet()
        val name = (sequenceOf(role.defaultName, "${role.defaultName} investimenti") + generateSequence(2) { it + 1 }.map { "${role.defaultName} investimenti $it" })
            .first { it.lowercase() !in taken }
        return dao.upsertCategory(Defaults.category(name, CategoryKind.EXPENSE, categories.size).copy(trade = role))
    }

    suspend fun deleteCategory(id: Long, replacementId: Long?) = transaction {
        if (replacementId != null) dao.moveCategory(id, replacementId)
        dao.deleteCategory(id)
    }

    suspend fun eraseAll() = transaction {
        dao.clearHoldings(); dao.clearTxns(); dao.clearRecurring(); dao.clearBudgets(); dao.clearAccounts(); dao.clearCategories()
        dao.clearFunds(); dao.clearPoints(); dao.clearGoals()
    }

    /**
     * Saves [goal] with its name trimmed. A new goal, with id 0, goes after every other; a stored one keeps its place;
     * a deleted one that Undo puts back takes the place it had. Returns false, saving nothing, when another goal already
     * has that name in any case.
     */
    suspend fun saveGoal(goal: Goal): Boolean = transaction {
        val name = goal.name.trim()
        val goals = dao.goals()
        if (goals.any { it.id != goal.id && it.name.equals(name, ignoreCase = true) }) return@transaction false
        val position = goals.firstOrNull { it.id == goal.id }?.position
            ?: if (goal.id != 0L) goal.position else (goals.maxOfOrNull { it.position } ?: -1) + 1
        dao.upsertGoal(goal.copy(name = name, position = position))
        true
    }

    /**
     * Puts the goals not done in the order of [ids]. Done goals keep their places among them, so one marked not done
     * comes back where it was. A goal not in [ids] keeps its order after those that are.
     */
    suspend fun moveGoals(ids: List<Long>) = transaction {
        val goals = dao.goals()
        val rank = ids.withIndex().associate { (i, id) -> id to i }
        val open = goals.filter { !it.done }.sortedBy { rank[it.id] ?: Int.MAX_VALUE }.iterator()
        goals.map { if (it.done) it else open.next() }.forEachIndexed { i, g -> if (g.position != i) dao.setGoalPosition(g.id, i) }
    }

    /**
     * Adds the rows of an imported workbook. Accounts are matched by code, or by name in files without codes
     * (the old app's), preferring an account that isn't deleted; categories by name. Missing ones are created.
     * A row identical to one already stored is skipped, so importing the same file twice adds nothing,
     * while genuine same-day duplicates inside one file are all kept. Restoring a backup made before a merge, or before
     * a category was deleted with its rows moved, doesn't add those rows twice: one stored with the same type, day,
     * amount and note under the account or category that took over from one the restore made again counts as the same.
     * The account or category itself comes back.
     * Opening balances, deleted state and investments from the file apply only to accounts that were still empty,
     * so restoring an old backup never overwrites what changed on the phone since. Likewise categories keep their
     * look, a trade role goes only to a category without one while no other has it, a regular payment already present
     * (same name, type, account and start) is skipped, and a budget is only set on a category without one. A restored
     * regular payment keeps its posted count, so the occurrences already in the file are not posted again. A trade
     * role still unheld goes, as in the update to version 9, to the category of its name that only trades booked into,
     * as in a backup from before categories had them. Fund details belong to a symbol, not an account: the file's TER and
     * ISIN each fill in only a symbol the phone has none set for yet. Net worth points come in by day: a day in the file
     * replaces the phone's point for it, so that a corrected history can be loaded, while a day not in the file stays
     * and nothing is ever deleted. A backup of the app's own carries the points the phone recorded, so importing it
     * again changes nothing. Goals come in by name, in any case: one the phone has takes the file's amount, month and
     * done but keeps its place, so reordering since isn't undone; the others go after, in the file's order. Where the
     * user put an account or a holding in the pillars, and whether a fund counts as cash, fill in only one the phone
     * has none for, so a fresh phone gets them all and a choice made here is never replaced.
     */
    suspend fun import(book: ParsedWorkbook): ImportResult = transaction {
        val rows = book.rows
        val accounts = dao.accounts().toMutableList()
        val empty = accounts.filter { dao.accountUsage(it.id) == 0 && dao.holdingCount(it.id) == 0 }.map { it.id }.toMutableSet()
        val config = book.config
        val phoneCategories = dao.categories()
        val categories = phoneCategories.associateBy { it.kind to it.name.lowercase() }.toMutableMap()
        val heldRoles = phoneCategories.mapNotNullTo(mutableSetOf()) { it.trade }
        // The accounts and categories this restore makes, such as one a merge or a delete removed from the phone.
        val madeAccounts = mutableSetOf<Long>()
        val madeCategories = mutableSetOf<Long>()
        var newAccounts = 0
        var newCategories = 0
        for (c in config.categories) {
            val key = c.kind to c.name.lowercase()
            val here = categories.getOrPut(key) {
                newCategories++
                val made = Category(name = c.name, kind = c.kind, color = c.color, icon = c.icon)
                made.copy(id = dao.upsertCategory(made)).also { madeCategories += it.id }
            }
            // The file's trade role goes to a category with none, while no category on the phone has that role yet.
            val role = c.trade
            if (role != null && c.kind == CategoryKind.EXPENSE && here.trade == null && heldRoles.add(role)) {
                categories[key] = here.copy(trade = role).also { dao.upsertCategory(it) }
            }
        }

        suspend fun account(name: String, code: String?): Long {
            val found = if (code != null) accounts.firstOrNull { it.code == code }
            else accounts.filter { it.name.equals(name, ignoreCase = true) }.minByOrNull { it.deleted }
            if (found != null) return found.id
            newAccounts++
            val a = Defaults.account(name, accounts.size).copy(code = code ?: nextCode(accounts))
            return a.copy(id = dao.upsertAccount(a)).also { accounts += it; empty += it.id; madeAccounts += it.id }.id
        }

        suspend fun category(name: String, kind: CategoryKind): Long = categories.getOrPut(kind to name.lowercase()) {
            newCategories++
            val c = Defaults.category(name, kind, categories.size)
            c.copy(id = dao.upsertCategory(c)).also { madeCategories += it.id }
        }.id

        val phoneRows = dao.allTxns()
        val exact = phoneRows.groupingBy(::dedupeKey).eachCount().toMutableMap()
        val fresh = phoneRows.isEmpty()
        val unmatched = mutableListOf<Txn>()
        var skipped = 0
        var rejected = 0
        for (row in rows) {
            val accountId = account(row.account, row.accountCode)
            val toAccountId = row.toAccount?.let { account(it, row.toAccountCode) }
            // A transfer from an account to itself can't be stored, and would abort the whole import.
            if (toAccountId == accountId) {
                rejected++
                continue
            }
            val txn = Txn(
                kind = row.kind,
                amountCents = row.amountCents,
                date = row.date,
                accountId = accountId,
                toAccountId = toAccountId,
                categoryId = row.category?.let {
                    category(it, if (row.kind == TxnKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE)
                },
                note = row.note,
            )
            if (exact.take(dedupeKey(txn))) skipped++ else unmatched += txn
        }
        // After a merge, or a category deleted with its rows moved, the phone holds the file's row under the account or
        // category that took it over, and this restore made the file's one again. So a row with no exact match takes a
        // phone row left without one, with its type, day, amount and note, that differs only where the file's account
        // or category was just made. A row whose account or category was changed by hand still comes back.
        val leftOver = HashMap<List<Any?>, MutableList<Txn>>()
        for (t in phoneRows) if (exact.take(dedupeKey(t))) leftOver.getOrPut(looseKey(t)) { mutableListOf() } += t
        fun tookOver(file: Long?, phone: Long?, made: Set<Long>) = file == phone || (file != null && file in made)
        val toInsert = unmatched.filterNot { f ->
            val candidates = leftOver[looseKey(f)].orEmpty()
            val i = candidates.indexOfFirst { p ->
                tookOver(f.accountId, p.accountId, madeAccounts) && tookOver(f.toAccountId, p.toAccountId, madeAccounts) &&
                    tookOver(f.categoryId, p.categoryId, madeCategories)
            }
            if (i >= 0) leftOver.getValue(looseKey(f)).removeAt(i)
            i >= 0
        }
        skipped += unmatched.size - toInsert.size
        val kept = mutableSetOf<Long>()
        for (a in config.accounts) {
            val id = account(a.name, a.code)
            val current = accounts.first { it.id == id }
            // Where the user put the account in the pillars fills one that has none, and never replaces one set here.
            val pillar = current.pillar ?: a.pillar
            if (current.id in empty) dao.upsertAccount(current.copy(name = a.name, initialCents = a.openingCents, deleted = a.deleted, pillar = pillar))
            else {
                if (current.initialCents != a.openingCents || current.deleted != a.deleted) kept += current.id
                if (pillar != current.pillar) dao.setAccountPillar(current.id, pillar)
            }
        }
        val phoneHoldings = dao.holdings()
        for (h in config.holdings) {
            val accountId = account(h.account, h.accountCode)
            if (accountId in empty) dao.upsertHolding(Holding(0, accountId, h.symbol, h.name, h.quantity, h.investedCents, h.pillar))
            else {
                kept += accountId
                // The holding the phone has of the same fund in that account takes the file's pillar only if it has none.
                val here = phoneHoldings.firstOrNull { it.accountId == accountId && it.symbol == h.symbol }
                if (here != null && here.pillar == null && h.pillar != null) dao.setHoldingPillar(here.id, h.pillar)
            }
        }
        // The file's day wins, the last row of it when the file has more than one.
        val filePoints = config.points.associate { it.day to it.figures }
        val stored = dao.points().associate { it.date to it.figures }
        dao.upsertPoints(filePoints.map { (day, figures) -> NetWorthPoint(day, figures) })
        dao.insertTxns(toInsert)

        val recurring = dao.allRecurring().map { listOf(it.name.lowercase(), it.kind, it.accountId, it.startDate) }.toMutableSet()
        var newRecurring = 0
        for (r in config.recurring) {
            val accountId = account(r.account, r.accountCode)
            // Only a transfer goes to an account: a To account on another kind would make it fail each time it is due.
            val toAccountId = r.toAccount?.takeIf { r.kind == TxnKind.TRANSFER }?.let { account(it, r.toAccountCode) }
            // Its transfers could never be stored.
            if (toAccountId == accountId) {
                rejected++
                continue
            }
            if (!recurring.add(listOf(r.name.lowercase(), r.kind, accountId, r.start))) continue
            dao.upsertRecurring(Recurring(
                name = r.name, kind = r.kind, amountCents = r.amountCents, accountId = accountId,
                toAccountId = toAccountId,
                categoryId = r.category?.takeIf { r.kind != TxnKind.TRANSFER }?.let {
                    category(it, if (r.kind == TxnKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE)
                },
                frequency = r.frequency, every = r.every, startDate = r.start, endDate = r.end, posted = r.posted, active = r.active,
            ))
            newRecurring++
        }
        // A backup from before categories had trade roles: they go where the update to version 9 put them, now that the
        // file's regular payments are in, since one in a category keeps it the user's.
        val held = dao.categories().mapNotNull { it.trade }
        for (role in TradeRole.entries - held.toSet()) dao.flagTradeCategory(role.name, role.defaultName.lowercase(), role.booked, role.alsoBooked)
        for (f in config.funds) {
            val old = dao.fund(f.symbol) ?: Fund(f.symbol)
            val merged = old.withTyped(old.typed.orElse(f.typed))
            if (merged != old) dao.upsertFund(merged)
        }
        val budgeted = dao.budgets().map { it.categoryId }.toMutableSet()
        var newBudgets = 0
        for (b in config.budgets) {
            val id = category(b.category, CategoryKind.EXPENSE)
            if (budgeted.add(id)) { dao.upsertBudget(Budget(id, b.monthlyCents)); newBudgets++ }
        }
        val goals = dao.goals().associateBy { it.name.lowercase() }
        var position = (goals.values.maxOfOrNull { it.position } ?: -1) + 1
        var newGoals = 0
        var replacedGoals = 0
        // A name the file has twice takes its last row, in the place of its first.
        for (g in config.goals.sortedBy { it.order }.associateBy { it.name.lowercase() }.values) {
            val old = goals[g.name.lowercase()]
            val goal = old?.copy(amountCents = g.amountCents, due = g.due, done = g.done)
                ?: Goal(name = g.name, amountCents = g.amountCents, due = g.due, position = position++, done = g.done)
            if (goal == old) continue
            dao.upsertGoal(goal)
            if (old == null) newGoals++ else replacedGoals++
        }
        ImportResult(
            toInsert.size, skipped, newAccounts, newCategories, kept.size, newRecurring, newBudgets, fresh,
            newPoints = filePoints.keys.count { it !in stored },
            replacedPoints = filePoints.count { (day, figures) -> day in stored && stored[day] != figures },
            unchangedPoints = filePoints.count { (day, figures) -> stored[day] == figures },
            newGoals = newGoals, replacedGoals = replacedGoals, rejected = rejected,
        )
    }

    /** The whole ledger as a workbook; [settings] are the app settings to carry along, by key. */
    suspend fun exportBook(currency: String, settings: Map<String, String> = emptyMap()): List<app.tasca.io.Sheet> {
        val accounts = dao.accounts()
        val byId = accounts.associateBy { it.id }
        val categories = dao.categories()
        val categoryById = categories.associateBy { it.id }
        return LedgerSheets.write(
            exportRows(), currency,
            Config(
                accounts = accounts.map { AccountSheetRow(it.name, it.initialCents, it.deleted, it.code, it.pillar) },
                holdings = dao.holdings().map {
                    val a = byId.getValue(it.accountId)
                    HoldingSheetRow(a.name, it.symbol, it.name, it.quantity, it.investedCents, a.code, it.pillar)
                },
                recurring = dao.allRecurring().map {
                    val a = byId.getValue(it.accountId)
                    val to = it.toAccountId?.let(byId::getValue)
                    RecurringSheetRow(
                        it.name, it.kind, it.amountCents, a.name, a.code, to?.name, to?.code, it.categoryId?.let { id -> categoryById.getValue(id).name },
                        it.frequency, it.every, it.startDate, it.endDate, it.posted, it.active,
                    )
                },
                categories = categories.sortedWith(compareBy({ it.kind }, { it.name.lowercase() }))
                    .map { CategorySheetRow(it.name, it.kind, it.color, it.icon, it.trade) },
                budgets = dao.budgets().map { BudgetSheetRow(categoryById.getValue(it.categoryId).name, it.monthlyCents) },
                settings = settings,
                funds = dao.funds().filter { !it.typed.isEmpty }.map { FundSheetRow(it.symbol, it.typed) },
                points = dao.points().map { PointSheetRow(it.date, it.figures) },
                goals = dao.goals().mapIndexed { i, g -> GoalSheetRow(g.name, g.amountCents, g.due, i + 1, g.done) },
            ),
        )
    }

    suspend fun exportRows(): List<SheetRow> {
        val accounts = dao.accounts().associateBy { it.id }
        val categories = dao.categories().associateBy { it.id }
        return dao.allTxns().sortedWith(compareByDescending<Txn> { it.date }.thenByDescending { it.id }).map {
            val to = it.toAccountId?.let(accounts::getValue)
            SheetRow(
                kind = it.kind,
                date = it.date,
                account = accounts.getValue(it.accountId).name,
                toAccount = to?.name,
                category = it.categoryId?.let { id -> categories.getValue(id).name },
                amountCents = it.amountCents,
                note = it.note,
                accountCode = accounts.getValue(it.accountId).code,
                toAccountCode = to?.code,
            )
        }
    }

    private fun dedupeKey(t: Txn): List<Any?> = listOf(t.kind, t.date, t.amountCents, t.accountId, t.toAccountId, t.categoryId, t.note.trim())

    private fun looseKey(t: Txn): List<Any?> = listOf(t.kind, t.date, t.amountCents, t.note.trim())

    /** Uses up one of the rows counted under [key], if one is left. */
    private fun MutableMap<List<Any?>, Int>.take(key: List<Any?>): Boolean {
        val left = this[key] ?: 0
        if (left > 0) this[key] = left - 1
        return left > 0
    }

    internal fun close() = db.close()

    /** Runs [block] in one write transaction; DAO calls inside it join the transaction. */
    private suspend fun <R> transaction(block: suspend () -> R): R =
        db.useWriterConnection { it.immediateTransaction { block() } }

    companion object {
        /** The ledger in [builder]'s database, opened the same way on every platform. */
        fun open(builder: RoomDatabase.Builder<AppDb>, http: Http = ::httpGet): Ledger =
            Ledger(builder.setDriver(sqliteDriver()).setQueryCoroutineContext(Dispatchers.IO).build(), http)
    }
}

/** Android keeps the phone's own SQLite, which wrote the existing databases; iOS and tests bundle one. */
internal expect fun sqliteDriver(): SQLiteDriver
