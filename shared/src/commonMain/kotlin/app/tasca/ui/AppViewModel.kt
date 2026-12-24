package app.tasca.ui

import androidx.compose.material3.SnackbarDuration
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tasca.Features
import app.tasca.data.Account
import app.tasca.data.AccountBalance
import app.tasca.data.Budget
import app.tasca.data.Category
import app.tasca.data.Closing
import app.tasca.data.Fund
import app.tasca.data.FundRefresh
import app.tasca.data.FundSource
import app.tasca.data.Goal
import app.tasca.data.Holding
import app.tasca.data.ImportResult
import app.tasca.data.Ledger
import app.tasca.data.Recurring
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.data.TxnRow
import app.tasca.data.TypedDetails
import app.tasca.data.pillars
import app.tasca.domain.CategoryGuesser
import app.tasca.domain.LearnedGuesser
import app.tasca.domain.InsightsCalc
import app.tasca.domain.MonthRecap
import app.tasca.domain.NetWorthLine
import app.tasca.domain.NetWorthRange
import app.tasca.domain.Biggest
import app.tasca.domain.MonthReview
import app.tasca.domain.monthReview
import app.tasca.domain.RentChoice
import app.tasca.domain.lossCategory
import app.tasca.domain.PastExpense
import app.tasca.domain.Pillar
import app.tasca.domain.PillarPrefs
import app.tasca.domain.Pillars
import app.tasca.domain.PillarTargets
import app.tasca.domain.Target
import app.tasca.domain.PillarsResult
import app.tasca.domain.StatsRange
import app.tasca.domain.Money
import app.tasca.domain.Spoken
import app.tasca.domain.SpokenParser
import app.tasca.domain.TradeSide
import app.tasca.domain.Period
import app.tasca.domain.historyMonths
import app.tasca.domain.PeriodKind
import app.tasca.domain.isoCurrency
import app.tasca.domain.today
import app.tasca.io.LedgerSheets
import app.tasca.io.SymbolHit
import app.tasca.io.Xlsx
import app.tasca.ui.screens.hasFetched
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.yearMonth
import kotlin.time.Clock
import kotlin.time.Instant

enum class HomeView { CATEGORIES, TRANSACTIONS }

/** The pages of Stats, picked on the segmented control at its top. */
enum class StatsPage(val label: String) {
    SPENDING("Spending"), NET_WORTH("Net worth"), PILLARS("Pillars");

    /** Whether the page shows: Net worth while the chart is on, Pillars while the four pillars are on ([pillarsOn]). */
    fun shows(pillarsOn: Boolean): Boolean = when (this) {
        SPENDING -> true
        NET_WORTH -> Features.netWorthChart
        PILLARS -> Features.pillars && pillarsOn
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(private val ledger: Ledger, private val settings: Settings) : ViewModel() {
    private val dao = ledger.dao
    // Read before the first frame, so a chosen theme never starts as the system one.
    private val stored = runBlocking { settings.current() }

    private val _theme = MutableStateFlow(stored.theme)
    val theme = _theme.asStateFlow()
    private val _colors = MutableStateFlow(stored.colors)
    val colors = _colors.asStateFlow()
    private val _currency = MutableStateFlow(stored.currency)
    val currency = _currency.asStateFlow()
    private val _reminder = MutableStateFlow(stored.reminder)
    val reminder = _reminder.asStateFlow()
    private val _reminderMinutes = MutableStateFlow(stored.reminderMinutes)
    /** When the daily reminder arrives, in minutes after midnight. */
    val reminderMinutes = _reminderMinutes.asStateFlow()
    private val _amountsHidden = MutableStateFlow(if (REMEMBER_HIDDEN_AMOUNTS) stored.hideAmounts else true)
    /** Whether what you have and earn is hidden; the eye in a tab's top bar and Settings switch it. */
    val amountsHidden = _amountsHidden.asStateFlow()
    private val _vibration = MutableStateFlow(stored.vibration)
    val vibration = _vibration.asStateFlow()
    private val _defaultAccounts = MutableStateFlow(stored.defaultAccounts)
    val defaultAccounts = _defaultAccounts.asStateFlow()
    private val _monthRecap = MutableStateFlow(stored.monthRecap)
    /** Whether the month recap opens by itself on the 1st; Settings › Month recap switches it. */
    val monthRecap = _monthRecap.asStateFlow()
    private val _recapClosed = MutableStateFlow(stored.recapClosed)
    private val _rentChoice = MutableStateFlow(stored.rent)
    /** The month whose recap already played its confetti; read and written on the main thread only. */
    private var celebrated = stored.recapCelebrated

    val messages = MutableSharedFlow<Message>(extraBufferCapacity = 4)

    private fun <T> kotlinx.coroutines.flow.Flow<T>.state(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    val balances = dao.balances().state(emptyList())
    val categories = dao.categoriesFlow().state(emptyList())

    val rentCategoryKnown = Known()
    /**
     * The category the month recap leaves out as rent, for Settings. From the database's categories, not [categories],
     * which starts empty: until [rentCategoryKnown], null means only that it isn't known yet.
     */
    val rentCategory = rentCategoryKnown.track(
        combine(_rentChoice, dao.categoriesFlow()) { choice, cats -> app.tasca.domain.rentCategory(choice, cats) },
    ).state(null)

    /**
     * Today, as the app last saw it ([newDay]): the month Home, Stats and the budgets start on, and the one before it,
     * which the month recap is about.
     */
    private val recapDay = MutableStateFlow(today())

    val lastRecapKnown = Known()

    /**
     * The full-screen recap of the month before [recapDay], whether or not it was seen: null while it has nothing to
     * say, and, until [lastRecapKnown], also while it isn't known yet.
     */
    val lastRecap: StateFlow<MonthReview?> = lastRecapKnown.track(
        recapDay.map { it.yearMonth.minus(1, DateTimeUnit.MONTH) }.distinctUntilChanged().flatMapLatest(::review).flowOn(Dispatchers.Default),
    ).state(null)

    private val _recapHeld = MutableStateFlow(false)

    /**
     * True from a link, a widget's screen or a quick add until the app next comes back on its own: the recap doesn't
     * open by itself beneath what the user came to do, nor spend a good month's confetti out of sight.
     */
    val recapHeld = _recapHeld.asStateFlow()

    /** Holds the recap back: the app was opened to do something else. */
    fun holdRecap() {
        _recapHeld.value = true
    }

    /** Lets the recap open again: the app came back from the background with nothing to do but show Home. */
    fun releaseRecap() {
        _recapHeld.value = false
    }

    /**
     * The month whose recap opens by itself over Home: last month, while the recap is on, not yet seen, and has
     * something to say. Off or seen, the recap's queries don't run for it.
     */
    val recapDue: StateFlow<YearMonth?> = combine(recapDay, _monthRecap, _recapClosed) { day, on, closed ->
        day.yearMonth.minus(1, DateTimeUnit.MONTH).takeIf { on && it != closed }
    }.distinctUntilChanged().flatMapLatest { month ->
        if (month == null) flowOf(null) else lastRecap.map { review -> review?.month?.takeIf { it == month } }
    }.distinctUntilChanged().state(null)

    /**
     * Whether [month]'s recap is still to open by itself, read now: [recapDue] follows a close a moment later, so
     * Home coming back under a recap just closed must not open it again.
     */
    fun recapStillDue(month: YearMonth): Boolean = _monthRecap.value && _recapClosed.value != month && !_recapHeld.value

    /** [month]'s recap, from all accounts, as the database changes. */
    private fun review(month: YearMonth): Flow<MonthReview?> {
        val (from, to) = MonthRecap.window(month)
        // The categories straight from the database: the categories StateFlow starts empty, which would judge the month
        // once with rent counted before they arrive, and that verdict could set off the confetti.
        return combine(dao.categoriesFlow(), _rentChoice, ::Pair).flatMapLatest { (cats, choice) ->
            val rent = app.tasca.domain.rentCategory(choice, cats)
            val losses = lossCategory(cats)
            combine(
                combine(dao.categoryMonths(from, to, null), dao.monthTotals(from, to, null), ::Pair),
                dao.pointsFlow(),
                dao.biggestExpense(month.firstDay, month.lastDay, listOfNotNull(rent?.id, losses?.id)),
                dao.spendingDays(month.firstDay, month.lastDay, listOfNotNull(losses?.id)),
            ) { (rows, totals), points, biggest, days ->
                val big = biggest?.let { Biggest(it.note.ifBlank { it.categoryName }, it.categoryName, it.color, it.icon, it.date, it.amountCents) }
                monthReview(month, rows, totals, points, big, days, rent, losses)
            }
        }
    }
    val recurringKnown = Known()
    val recurring = recurringKnown.track(dao.recurringFlow()).state(emptyList())
    val budgetsKnown = Known()
    val budgets = budgetsKnown.track(dao.budgetsFlow()).state(emptyList())
    val goalsKnown = Known()
    /** Every goal, done ones too, the most important first. */
    val goals = goalsKnown.track(dao.goalsFlow()).state(emptyList())

    private val _categoryGuesser = MutableStateFlow(LearnedGuesser(CategoryGuesser(), 0))

    /**
     * Suggests a new transaction's category from the ones already saved. It learns each change on its own; only the
     * first load, or a change of many expenses at once such as an import, builds it afresh in the background.
     */
    val categoryGuesser = _categoryGuesser.asStateFlow()

    init {
        viewModelScope.launch {
            var known = emptyMap<Long, PastExpense>()
            dao.categorizedFlow()
                .map { txns ->
                    txns.mapNotNull { t -> t.categoryId?.let { PastExpense(t.note, t.amountCents, t.date, it, t.id) } }
                        .associateBy { it.id }
                }
                .flowOn(Dispatchers.Default)
                .collect { now ->
                    val gone = known.filter { (id, e) -> now[id] != e }.values
                    val new = now.filter { (id, e) -> known[id] != e }.values
                    val current = _categoryGuesser.value
                    val guesser = if (gone.size + new.size > REBUILD_AFTER) {
                        // Built off the main thread, and only read once handed over.
                        withContext(Dispatchers.Default) {
                            CategoryGuesser(now.values.sortedWith(compareBy({ it.date }, { it.id })))
                        }
                    } else {
                        current.guesser.also { g ->
                            gone.forEach(g::remove)
                            new.sortedWith(compareBy({ it.date }, { it.id })).forEach(g::add)
                        }
                    }
                    known = now
                    _categoryGuesser.value = LearnedGuesser(guesser, current.version + 1)
                }
        }
    }

    /** Home and Stats look at one account or, when null, the total of all accounts counted in the total. */
    val selectedAccount = MutableStateFlow<Long?>(null)
    val homePeriod = MutableStateFlow(Period.of(PeriodKind.MONTH, recapDay.value))
    val homeKind = MutableStateFlow(TxnKind.EXPENSE)
    val homeView = MutableStateFlow(HomeView.CATEGORIES)
    /** Narrows the transaction list to one category; set by tapping the category. */
    val homeCategory = MutableStateFlow<Long?>(null)
    val homeQuery = MutableStateFlow("")
    /** In the transaction list, only expenses or only income; null shows everything, transfers included. */
    val homeListKind = MutableStateFlow<TxnKind?>(null)

    val homeRowsKnown = Known()
    val homeRows = homeRowsKnown.track(
        combine(selectedAccount, homePeriod, homeCategory, homeQuery) { acc, p, cat, q ->
            dao.txnRows(p.start, p.end, acc, cat, q.trim(), 2000)
        }.flatMapLatest { it },
    ).state(emptyList())

    /**
     * The account a new transaction of [kind] starts on: the one chosen in Settings, else "Main" for expenses and
     * "Risparmi" for income when such accounts exist, else the first account.
     */
    fun defaultAccount(kind: TxnKind): Long? = defaultAccount(_defaultAccounts.value, balances.value, kind)

    fun setDefaultAccount(kind: TxnKind, id: Long) {
        save { it.copy(defaultAccounts = it.defaultAccounts.with(kind, id)) }
        _defaultAccounts.value = _defaultAccounts.value.with(kind, id)
    }

    /** Whether Home shows anything other than its default: all accounts, this month, categories. */
    val homeNarrowed = combine(
        combine(selectedAccount, homePeriod, ::Pair), homeView, homeCategory, homeListKind, recapDay,
    ) { (acc, p), v, cat, k, day ->
        acc != null || p != Period.of(PeriodKind.MONTH, day) || v != HomeView.CATEGORIES || cat != null || k != null
    }.state(false)

    /**
     * Tells the app what day it is, each time it or Home comes back. When the month has changed, Home's month moves to
     * the new one where Home, or the search that widened it, was on the old one, and so does the month picked in
     * Stats; Stats' last few months move on by one. A period or range picked by hand stays.
     */
    fun newDay(day: LocalDate = today()) {
        val old = Period.of(PeriodKind.MONTH, recapDay.value)
        val new = Period.of(PeriodKind.MONTH, day)
        if (new != old) {
            if (homePeriod.value == old) homePeriod.value = new
            if (periodBeforeSearch == old) periodBeforeSearch = new
            statsRange.value.preset?.let { statsRange.value = StatsRange.last(it, day.yearMonth) }
            if (statsMonth.value == recapDay.value.yearMonth) statsMonth.value = day.yearMonth
        }
        recapDay.value = day
    }

    /** Undoes the narrowest Home filter, so Back steps out of filters one at a time before leaving the app. */
    fun homeBack() {
        when {
            homeCategory.value != null -> homeCategory.value = null
            homeListKind.value != null -> homeListKind.value = null
            homeView.value != HomeView.CATEGORIES -> homeView.value = HomeView.CATEGORIES
            else -> {
                selectedAccount.value = null
                setHomePeriod(Period.of(PeriodKind.MONTH, recapDay.value))
            }
        }
    }

    /** The period Home had when "Search all time" widened its search, to give back when the search ends. */
    private var periodBeforeSearch: Period? = null

    /**
     * Widens Home's search to all time; clearing or closing the search ([clearHomeSearch]) gives back the period Home
     * had, unless one was picked since ([setHomePeriod]). A category with no search has no search to end, so it stays
     * on all time.
     */
    fun searchAllTime() {
        if (homeQuery.value.isNotBlank()) periodBeforeSearch = homePeriod.value
        homePeriod.value = Period.of(PeriodKind.ALL)
    }

    /** Clears Home's search and gives back the period it had before "Search all time" widened it. */
    fun clearHomeSearch() {
        homeQuery.value = ""
        periodBeforeSearch?.let { homePeriod.value = it }
        periodBeforeSearch = null
    }

    /** Sets Home's period, which an ending search then keeps instead of giving back the one before "Search all time". */
    fun setHomePeriod(period: Period) {
        periodBeforeSearch = null
        homePeriod.value = period
    }

    /** Shows one account's whole history as a list, as "See transactions" on Accounts asks. */
    fun showTransactions(accountId: Long) {
        selectedAccount.value = accountId
        setHomePeriod(Period.of(PeriodKind.ALL))
        homeCategory.value = null
        homeQuery.value = ""
        homeListKind.value = null
        homeView.value = HomeView.TRANSACTIONS
    }

    /** Set when a breakdown widget opens the app; Investments switches to Breakdown and clears it. */
    val breakdownAsked = MutableStateFlow(false)

    /** The donut a breakdown widget was showing when it was tapped; the dashboard opens it large and clears this. */
    val chartAskedLarge = MutableStateFlow<BreakdownChart?>(null)

    val homeTotalsKnown = Known()
    val homeTotals = homeTotalsKnown.track(
        combine(selectedAccount, homePeriod, homeKind, ::Triple)
            .flatMapLatest { (acc, p, kind) -> dao.categoryTotals(kind, p.start, p.end, acc) },
    ).state(emptyList())

    val homeSummary = combine(selectedAccount, homePeriod, ::Pair)
        .flatMapLatest { (acc, p) -> dao.monthTotals(p.start, p.end, acc) }
        .state(emptyList())

    /** The month the app is in, as [newDay] last said. */
    private val currentMonth = recapDay.map { it.yearMonth }.distinctUntilChanged()

    /** What each category cost this month on every account, for the budgets, which count all spending. */
    val monthBudgetSpend = currentMonth
        .flatMapLatest { m -> dao.categoryTotals(TxnKind.EXPENSE, m.firstDay, m.lastDay, null) }
        .state(emptyList())

    /** The daily net worth points, oldest first, for the chart in Stats. */
    val netWorthKnown = Known()
    val netWorthPoints = netWorthKnown.track(dao.pointsFlow()).state(emptyList())

    private val _netWorthLines = MutableStateFlow(stored.netWorthLines)
    /** The lines the net worth chart draws, kept in Settings; never empty. */
    val netWorthLines = _netWorthLines.asStateFlow()

    /** Turns [line] on or off, unless it is the only line on, which stays. */
    fun toggleNetWorthLine(line: NetWorthLine) {
        val lines = _netWorthLines.value
        val next = if (line in lines) lines - line else lines + line
        if (next.isEmpty()) return
        _netWorthLines.value = next
        save { it.copy(netWorthLines = next) }
    }

    private val _netWorthRange = MutableStateFlow(stored.netWorthRange)
    /** The range picked for the net worth chart, kept in Settings. */
    val netWorthRange = _netWorthRange.asStateFlow()

    fun setNetWorthRange(range: NetWorthRange) {
        _netWorthRange.value = range
        save { it.copy(netWorthRange = range) }
    }

    private val _statsPage = MutableStateFlow(stored.statsPage)
    /** The Stats page last shown, kept in Settings so that Stats opens on it again. */
    val statsPage = _statsPage.asStateFlow()

    fun setStatsPage(page: StatsPage) {
        if (_statsPage.value == page) return
        _statsPage.value = page
        save { it.copy(statsPage = page) }
    }

    private val _pillarsOn = MutableStateFlow(stored.pillars)
    /** Whether the four pillars are on, as Settings › Four pillars sets them: Stats then has a Pillars page. */
    val pillarsOn = _pillarsOn.asStateFlow()

    fun setPillars(on: Boolean) {
        save { it.copy(pillars = on) }
        _pillarsOn.value = on
    }

    private val _pillarTargets = MutableStateFlow(stored.pillarTargets)
    /** The first three pillars' targets and margins, kept in Settings. */
    val pillarTargets = _pillarTargets.asStateFlow()

    /** Keeps [targets], each one a pillar can't take replaced by its default and each margin within range. */
    fun setPillarTargets(targets: PillarTargets) {
        val valid = targets.valid()
        save { it.copy(pillarTargets = valid) }
        _pillarTargets.value = valid
    }

    private val _pillarSpending = MutableStateFlow(stored.pillarSpending)
    /** The monthly spending typed for the pillars; null while it comes from the expenses. */
    val pillarSpending = _pillarSpending.asStateFlow()

    /**
     * Keeps the typed monthly spending; null, nothing above zero, or more than [Target.MAX_AMOUNT], whose months would
     * overflow, goes back to the one from the expenses.
     */
    fun setPillarSpending(cents: Long?) {
        val typed = cents?.takeIf { it in 1..Target.MAX_AMOUNT }
        save { it.copy(pillarSpending = typed) }
        _pillarSpending.value = typed
    }

    /** Puts an account's cash in a pillar, 1 to 3, leaves it out (0), or lets it sort itself (null). */
    fun setAccountPillar(id: Long, pillar: Int?) = io { dao.setAccountPillar(id, pillar?.takeIf { it in Pillars.LEAVE_OUT..3 }) }

    /** Puts a holding in a pillar, 1 to 4, leaves it out (0), or lets it sort itself (null). */
    fun setHoldingPillar(id: Long, pillar: Int?) = io { dao.setHoldingPillar(id, pillar?.takeIf { it in Pillars.LEAVE_OUT..4 }) }

    /** Whether the fund [symbol] counts as cash in the pillars, for every account holding it; null to go by its fund data. */
    fun setCashLike(symbol: String, cashLike: Boolean?) = io { ledger.setCashLike(symbol, cashLike) }

    /** Every account, holding and fund back to sorting itself, and the monthly spending back to the expenses'. */
    fun resetPillarChoices() {
        setPillarSpending(null)
        io { ledger.resetPillarChoices() }
    }

    private val _pillarAlerts = MutableStateFlow(stored.pillarAlerts)
    /** Whether the daily reminder also says when a pillar is out of its range. */
    val pillarAlerts = _pillarAlerts.asStateFlow()

    fun setPillarAlerts(on: Boolean) {
        save { it.copy(pillarAlerts = on) }
        _pillarAlerts.value = on
    }

    val pillarsKnown = Known()
    /**
     * The four pillars, worked out only while the Pillars page, its settings or the goals show them, and again when what
     * they read changes.
     * Null, until [pillarsKnown], only means they aren't known yet.
     */
    val pillars: StateFlow<PillarsResult?> = pillarsKnown.track(
        combine(recapDay, combine(_rentChoice, _defaultAccounts, _pillarTargets, _pillarSpending) { rent, defaults, targets, spending ->
            PillarPrefs(rent, defaults.expense, targets, spending)
        }, ::Pair).flatMapLatest { (day, prefs) -> dao.pillars(day, prefs) }.flowOn(Dispatchers.Default),
    ).state(null)

    /** How many complete months the Stats averages look back over. */
    val statsRange = MutableStateFlow(StatsRange.last(6))
    val statsTotals = combine(selectedAccount, statsRange, ::Pair)
        .flatMapLatest { (acc, r) -> dao.monthTotals(r.from.firstDay, r.to.lastDay, acc) }
        .state(emptyList())

    val insights = combine(selectedAccount, statsRange, recapDay, ::Triple)
        .flatMapLatest { (acc, r, day) ->
            val now = day.yearMonth
            val from = minOf(r.from, now).firstDay
            val to = maxOf(r.to, now).lastDay
            combine(
                dao.monthTotals(from, to, acc),
                dao.categoryMonths(from, to, acc),
                dao.balances(),
                dao.holdingsFlow(),
            ) { months, cats, balances, holdings ->
                val liquid = if (acc == null) balances.sumOf { it.balanceCents } - holdings.sumOf { it.investedCents } else null
                InsightsCalc.compute(
                    day, r.completeMonths(now),
                    months.filter { it.kind == TxnKind.INCOME }.associate { it.month to it.totalCents },
                    months.filter { it.kind == TxnKind.EXPENSE }.associate { it.month to it.totalCents },
                    cats, liquid,
                )
            }
        }
        .state(null)

    /** The month picked in a Stats chart: Stats lists its categories, and a category's page opens on it. */
    val statsMonth = MutableStateFlow(today().yearMonth)

    /** What each category cost in each month of the Stats range and of [historyMonths]. */
    val statsCategories = combine(selectedAccount, statsRange, currentMonth, ::Triple)
        .flatMapLatest { (acc, r, month) ->
            val history = historyMonths(month.firstDay)
            dao.categoryMonths(minOf(r.from, history.first()).firstDay, maxOf(r.to, history.last()).lastDay, acc)
        }
        .state(emptyList())

    /** The category's transactions in [month], on the account Stats looks at. */
    fun categoryTxns(categoryId: Long, month: YearMonth): Flow<List<TxnRow>> = selectedAccount
        .flatMapLatest { acc -> dao.txnRows(month.firstDay, month.lastDay, acc, categoryId, "", 2000) }

    val holdingsKnown = Known()
    val holdings = holdingsKnown.track(dao.holdingsFlow()).state(emptyList())
    val quotes = dao.quotesFlow().state(emptyList())
    val funds = dao.fundsFlow().state(emptyList())
    val refreshing = MutableStateFlow(false)

    /** Fetches prices for every held symbol. Called on opening the Investments page and from its refresh button. */
    fun refreshQuotes() {
        if (refreshing.value) return
        refreshing.value = true
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { ledger.refreshQuotes(_currency.value) } }
                .onSuccess { failed -> if (failed.isNotEmpty()) say("No price for ${failed.joinToString()}") }
                .onFailure { say("Couldn't reach Yahoo Finance. Showing the last prices.") }
            refreshing.value = false
        }
    }

    val updatingFunds = MutableStateFlow(false)

    /** What the last fund data update did, for the dashboard to keep showing after the snackbar goes. */
    val fundUpdate = MutableStateFlow<String?>(null)

    /** Fetches what every held symbol is made of, only when the user asks for it and the investment breakdown is on. */
    fun refreshFunds() {
        if (!Features.investmentBreakdown || updatingFunds.value) return
        updatingFunds.value = true
        viewModelScope.launch {
            val now = Clock.System.now().toEpochMilliseconds()
            val text = runCatching {
                withContext(Dispatchers.IO) {
                    val r = ledger.refreshFunds(now)
                    val held = dao.heldSymbols().toSet()
                    fundRefreshMessage(r, dao.funds().filter { it.symbol in held }, now, ::day)
                }
            }.getOrElse { "Couldn't update the fund data." }
            fundUpdate.value = text
            messages.tryEmit(Message(text, long = true))
            updatingFunds.value = false
        }
    }

    private fun day(epochMillis: Long) =
        formatDate(Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.currentSystemDefault()), "d MMM yyyy")

    suspend fun searchSymbols(query: String): List<SymbolHit> = withContext(Dispatchers.IO) { ledger.yahoo.search(query) }

    /** Saves [h] as edited; where the user put it in the pillars is set apart ([setHoldingPillar]), so it stays. */
    fun saveHolding(h: Holding) {
        io { dao.upsertHolding(h.copy(pillar = dao.holding(h.id)?.pillar)) }.invokeOnCompletion { refreshQuotes() }
    }
    fun deleteHolding(id: Long) = io { dao.deleteHolding(id) }

    /** The TER and ISIN typed for [symbol], shared by every account holding it. */
    fun saveFundDetails(symbol: String, typed: TypedDetails) = io {
        ledger.saveFundDetails(symbol, typed)
        say("Fund details saved")
    }

    /** The ISIN picked when adding [symbol] through an ISIN search; it never replaces one the user set. */
    fun rememberIsin(symbol: String, isin: String) = io { ledger.rememberIsin(symbol, isin) }

    /** Capital gains tax rate used to prefill sales; 26% is the usual Italian rate on ETFs and stocks. */
    var taxRatePct: Double = stored.taxRatePct
        set(v) {
            field = v.toFloat().toDouble()
            save { it.copy(taxRatePct = v) }
        }

    fun trade(holdingId: Long, side: TradeSide, shares: Double, unitPrice: Double, feeCents: Long, taxCents: Long = 0) =
        io {
            ledger.trade(holdingId, side, shares, unitPrice, feeCents, taxCents, today())
            say(if (side == TradeSide.BUY) "Purchase recorded" else "Sale recorded")
        }

    suspend fun livePrice(symbol: String): Pair<Double, String>? = withContext(Dispatchers.IO) {
        runCatching {
            val p = ledger.yahoo.price(symbol)
            p.price * ledger.yahoo.rate(p.currency, _currency.value) to p.currency
        }.getOrNull()
    }

    init {
        Money.currency = _currency.value
        viewModelScope.launch {
            ledger.ensureSeeded()
            ledger.postDueRecurring()
        }
    }

    fun setTheme(mode: ThemeMode) {
        save { it.copy(theme = mode) }
        _theme.value = mode
    }

    fun setColors(colors: ColorTheme) {
        save { it.copy(colors = colors) }
        _colors.value = colors
    }

    fun setCurrency(code: String) {
        val c = isoCurrency(code) ?: return say("Unknown currency $code")
        save { it.copy(currency = c) }
        Money.currency = c
        _currency.value = c
    }

    fun setReminder(on: Boolean) {
        save { it.copy(reminder = on) }
        _reminder.value = on
    }

    fun setReminderMinutes(minutes: Int) {
        save { it.copy(reminderMinutes = minutes) }
        _reminderMinutes.value = minutes
    }

    fun setAmountsHidden(on: Boolean) {
        save { it.copy(hideAmounts = on) }
        _amountsHidden.value = on
    }

    fun setVibration(on: Boolean) {
        save { it.copy(vibration = on) }
        _vibration.value = on
    }

    fun setMonthRecap(on: Boolean) {
        save { it.copy(monthRecap = on) }
        _monthRecap.value = on
    }

    fun setRentChoice(choice: RentChoice) {
        save { it.copy(rent = choice) }
        _rentChoice.value = choice
    }

    /** Marks [month]'s recap as seen, so it doesn't open by itself again. Only one month is remembered, so the next month's opens on its 1st. */
    fun closeRecap(month: YearMonth) {
        save { it.copy(recapClosed = month) }
        _recapClosed.value = month
    }

    /** True only the first time it is asked for [month], also across restarts: a good month's confetti plays once. Main thread only. */
    fun celebrate(month: YearMonth): Boolean {
        if (celebrated == month) return false
        celebrated = month
        save { it.copy(recapCelebrated = month) }
        return true
    }

    /** True only the first time: the launch prompt for notifications is shown once. */
    suspend fun firstNotificationPrompt(): Boolean = !settings.update { it.copy(askedNotifications = true) }.askedNotifications

    private fun save(change: (Prefs) -> Prefs) {
        viewModelScope.launch { settings.update(change) }
    }

    private fun say(msg: String) { messages.tryEmit(Message(msg)) }

    private fun io(block: suspend () -> Unit) = viewModelScope.launch {
        runCatching { withContext(Dispatchers.IO) { block() } }.onFailure { say(it.message ?: "Something went wrong") }
    }

    /** A sentence heard by the voice button, read by the keypad when it opens. */
    var spoken: Spoken? = null

    /** Shows [m] once the screens are there to show it: voice entry from a widget can fail before the app has drawn. */
    fun sayOnceShown(m: Message) {
        viewModelScope.launch {
            messages.subscriptionCount.first { it > 0 }
            messages.emit(m)
        }
    }

    suspend fun prepareSpoken(text: String) {
        spoken = withContext(Dispatchers.IO) { SpokenParser.parse(text, dao.categories(), today()) }
    }

    suspend fun txn(id: Long): Txn? = withContext(Dispatchers.IO) { dao.txn(id) }
    suspend fun recurringById(id: Long): Recurring? = withContext(Dispatchers.IO) { dao.recurring(id) }

    /**
     * The transaction just added, for Home to show where it landed; null again after [SAVED_TXN_MILLIS]. An edit, or
     * a deleted transaction that Undo puts back, keeps its id and is not shown as new.
     */
    val savedTxn = MutableStateFlow<Long?>(null)

    fun saveTxn(t: Txn) = io {
        val id = dao.upsertTxn(t)
        if (t.id == 0L) {
            savedTxn.value = id
            viewModelScope.launch {
                delay(SAVED_TXN_MILLIS)
                savedTxn.compareAndSet(id, null)
            }
        }
    }
    fun deleteTxn(id: Long) = io { dao.deleteTxn(id); say("Deleted") }

    /** Deletes from a swipe, offering Undo, which puts the same transaction back. */
    fun deleteTxnUndoable(id: Long) = io {
        val t = dao.txn(id) ?: return@io
        dao.deleteTxn(id)
        messages.tryEmit(Message("Deleted", "Undo") { saveTxn(t) })
    }

    fun saveAccount(a: Account) = io { ledger.saveAccount(a) }
    fun deleteAccount(id: Long, closing: Closing? = null) = io {
        ledger.deleteAccount(id, closing)
        if (selectedAccount.value == id) selectedAccount.value = null
    }

    fun saveCategory(c: Category) = io {
        if (categories.value.any { it.id != c.id && it.kind == c.kind && it.name.equals(c.name, true) }) {
            say("A category called ${c.name} already exists")
        } else dao.upsertCategory(c)
    }
    suspend fun categoryUsage(id: Long): CategoryUsage =
        withContext(Dispatchers.IO) { CategoryUsage(dao.categoryUsage(id), dao.categoryRecurring(id)) }
    fun deleteCategory(id: Long, replacement: Long?) = io {
        ledger.deleteCategory(id, replacement)
        // Home's list stops showing only a category that is gone.
        if (homeCategory.value == id) homeCategory.value = null
    }

    fun saveRecurring(r: Recurring) = io {
        ledger.saveRecurring(r)
        val n = ledger.postDueRecurring()
        if (n > 0) say("Recorded $n payment${if (n == 1) "" else "s"} due up to today")
    }
    fun deleteRecurring(id: Long) = io { dao.deleteRecurring(id) }

    fun setBudget(categoryId: Long, cents: Long?) = io {
        if (cents == null || cents <= 0) dao.deleteBudget(categoryId) else dao.upsertBudget(Budget(categoryId, cents))
    }

    fun saveGoal(g: Goal) = io { if (!ledger.saveGoal(g)) say("A goal called ${g.name.trim()} already exists") }

    /** Puts the goals not done in the order of [ids]; done goals keep their places among them. */
    fun moveGoals(ids: List<Long>) = io { ledger.moveGoals(ids) }

    /** Deletes [g], offering Undo, which puts it back in its place unless another goal has taken its name meanwhile. */
    fun deleteGoal(g: Goal) = io {
        dao.deleteGoal(g.id)
        messages.tryEmit(Message("Deleted", "Undo") { saveGoal(g) })
    }

    fun eraseAll() = io {
        ledger.eraseAll()
        ledger.ensureSeeded()
        selectedAccount.value = null
        homeCategory.value = null
        say("All data erased")
    }

    fun importExcel(read: () -> ByteArray) = io {
        val sheets = Xlsx.read(read())
        val parsed = LedgerSheets.read(sheets)
        val r = ledger.import(parsed)
        if (r.fresh) applySettings(parsed.config.settings)
        say(importMessage(r, parsed.problems.size))
    }

    /** [write] returns false when the user backed out of saving. */
    fun exportExcel(write: suspend (ByteArray) -> Boolean) = io {
        // The default accounts by code, which a restore keeps, not by id; one deleted since counts as none, as on the phone.
        val accounts = dao.accounts().filter { !it.deleted }
        fun code(id: Long?) = accounts.firstOrNull { it.id == id }?.code.orEmpty()
        val settings = mapOf(
            "currency" to _currency.value, "theme" to _theme.value.name, "colors" to _colors.value.name, "taxRate" to taxRatePct.toString(),
            "reminder" to _reminder.value.toString(), "reminderMinutes" to _reminderMinutes.value.toString(),
            "pillars" to _pillarsOn.value.toString(),
            "pillarSpending" to _pillarSpending.value?.toString().orEmpty(),
            "pillarTargetLiquidity" to _pillarTargets.value.liquidity.encode(),
            "pillarTargetEmergency" to _pillarTargets.value.emergency.encode(),
            "pillarTargetPlanned" to _pillarTargets.value.planned.encode(),
            "pillarMargins" to PillarTargets.TARGETED.joinToString(",") { _pillarTargets.value.margin(it).toString() },
            "pillarAlerts" to _pillarAlerts.value.toString(),
            "rent" to _rentChoice.value.encode(dao.categories()),
            "defaultExpenseAccount" to code(_defaultAccounts.value.expense),
            "defaultIncomeAccount" to code(_defaultAccounts.value.income),
        )
        val book = ledger.exportBook(_currency.value, settings)
        if (write(Xlsx.write(book))) say("Exported ${book.take(3).sumOf { it.rows.size - 2 }} transactions, with accounts, regular payments, budgets, goals and settings")
    }

    /** Settings restored from a backup onto a phone that had no data yet; unknown or broken values are skipped. */
    private suspend fun applySettings(settings: Map<String, String>) = withContext(Dispatchers.Main) {
        settings["currency"]?.let(::setCurrency)
        settings["theme"]?.let { t -> ThemeMode.entries.firstOrNull { it.name == t } }?.let(::setTheme)
        settings["colors"]?.let { t -> ColorTheme.entries.firstOrNull { it.name == t } }?.let(::setColors)
        settings["taxRate"]?.toDoubleOrNull()?.takeIf { it in 0.0..100.0 }?.let { taxRatePct = it }
        settings["reminder"]?.toBooleanStrictOrNull()?.let(::setReminder)
        settings["reminderMinutes"]?.toIntOrNull()?.takeIf { it in 0 until 24 * 60 }?.let(::setReminderMinutes)
        settings["pillars"]?.toBooleanStrictOrNull()?.let(::setPillars)
        settings["pillarSpending"]?.toLongOrNull()?.let(::setPillarSpending)
        // Each target and margin on its own, as Settings reads them: one a pillar can't take keeps its default.
        val margins = settings["pillarMargins"]?.split(',').orEmpty()
        val current = _pillarTargets.value
        fun target(p: Pillar, key: String) = settings[key]?.let(Target::decode)?.takeIf { PillarTargets.allows(p, it) } ?: current.of(p)!!
        setPillarTargets(
            PillarTargets(
                target(Pillar.LIQUIDITY, "pillarTargetLiquidity"), target(Pillar.EMERGENCY, "pillarTargetEmergency"),
                target(Pillar.PLANNED, "pillarTargetPlanned"),
                PillarTargets.TARGETED.withIndex().associate { (i, p) ->
                    p to (margins.getOrNull(i)?.trim()?.toIntOrNull()?.takeIf { it in 0..PillarTargets.MAX_MARGIN } ?: current.margin(p))
                },
            ),
        )
        settings["pillarAlerts"]?.toBooleanStrictOrNull()?.let(::setPillarAlerts)
        // The rent category by name and the default accounts by code, among those the restore has just made here.
        settings["rent"]?.let { RentChoice.decode(it, dao.categories()) }?.let(::setRentChoice)
        val accounts = dao.accounts().filter { !it.deleted }
        for ((kind, key) in listOf(TxnKind.EXPENSE to "defaultExpenseAccount", TxnKind.INCOME to "defaultIncomeAccount")) {
            settings[key]?.let { code -> accounts.firstOrNull { it.code == code } }?.let { setDefaultAccount(kind, it.id) }
        }
    }

    fun exportFileName(): String = "tasca_${today()}.xlsx"
}

/** What deleting a category touches: [txns] must move elsewhere, [recurring] payments are deleted with it. */
data class CategoryUsage(val txns: Int, val recurring: Int)

/** The default account of [kind] among [accounts]; the balance widget uses it too, so both agree. */
fun defaultAccount(chosen: DefaultAccounts, accounts: List<AccountBalance>, kind: TxnKind): Long? {
    val active = accounts.filter { !it.deleted }
    fun named(name: String) = active.firstOrNull { it.name.equals(name, ignoreCase = true) }?.id
    val picked = chosen.of(kind)?.takeIf { id -> active.any { it.id == id } }
    val expense = named("Main") ?: active.firstOrNull()?.id
    return picked ?: if (kind == TxnKind.INCOME) named("Risparmi") ?: expense else expense
}

/** What an Excel import did; [unreadable] is the number of problems found reading the file, to which the rows it left out add. */
internal fun importMessage(r: ImportResult, unreadable: Int): String {
    val bad = unreadable + r.rejected
    val extra = if (bad == 0) "" else ", ${count(bad, "row")} unreadable"
    val kept = if (r.keptAccounts == 0) "" else
        ". ${count(r.keptAccounts, "account")} already in use kept ${if (r.keptAccounts == 1) "its" else "their"} current balance and investments"
    val config = listOfNotNull(
        count(r.newRecurring, "regular payment").takeIf { r.newRecurring > 0 },
        count(r.newBudgets, "budget").takeIf { r.newBudgets > 0 },
    ).joinToString("") { ", $it" }
    val points = listOf(r.newPoints to "added", r.replacedPoints to "replaced", r.unchangedPoints to "unchanged")
        .filter { (n, _) -> n > 0 }
        .mapIndexed { i, (n, what) -> if (i == 0) "$n ${if (n == 1) "day" else "days"} $what" else "$n $what" }
        .joinToString(", ")
        .let { if (it.isEmpty()) "" else ". Net worth: $it" }
    val goals = listOf(r.newGoals to "added", r.replacedGoals to "replaced")
        .filter { (n, _) -> n > 0 }
        .joinToString(", ") { (n, what) -> "$n $what" }
        .let { if (it.isEmpty()) "" else ". Goals: $it" }
    return "Imported ${r.added} (${r.skipped} already present$extra). New: ${count(r.newAccounts, "account")}, ${count(r.newCategories, "category", "categories")}$config$kept$points$goals"
}

/**
 * What a fund data update at [now] did, in a few short sentences. [funds] are the held symbols' fund rows after it,
 * which say what was kept from earlier updates and which funds Needs attention lists; [day] writes a time as a date.
 * When a source didn't answer, the funds left without an ISIN may only be waiting for it, so they aren't counted.
 */
internal fun fundRefreshMessage(r: FundRefresh, funds: List<Fund>, now: Long, day: (Long) -> String): String {
    if (r.held == 0) return "No investments to update."
    return buildList {
        add(
            when {
                r.updated == r.held -> "Fund data updated."
                r.updated > 0 -> "Updated ${r.updated} of ${r.held} investments."
                else -> "No new fund data."
            },
        )
        if (r.unavailable.isNotEmpty()) {
            val down = FundSource.entries.filter { it in r.unavailable }
            add(andList(down.map { it.label }) + " didn't answer.")
            for (source in down) {
                val kept = funds.mapNotNull { f ->
                    when (source) {
                        FundSource.YAHOO -> f.yahoo.fetchedAt
                        FundSource.EXTRA_ETF -> f.extraEtf.fetchedAt
                        FundSource.ONVISTA -> null
                    }?.takeIf { it in 1 until now }
                }.maxOrNull() ?: continue
                add("Kept ${source.label}'s data from ${day(kept)}.")
            }
            add("Try again later.")
        } else if (r.needIsin.isNotEmpty()) {
            val n = r.needIsin.size
            val listed = r.needIsin.all { symbol -> hasFetched(funds.firstOrNull { it.symbol == symbol }) }
            val where = when {
                !listed -> r.needIsin.joinToString()
                n == 1 -> "tap it under Needs attention"
                else -> "tap them under Needs attention"
            }
            add(if (n == 1) "1 fund needs an ISIN: $where." else "$n funds need an ISIN: $where.")
        }
        if (r.unknownIsin.isNotEmpty()) add("extraETF has no data for the ISIN of ${r.unknownIsin.joinToString()}.")
    }.joinToString(" ")
}

/** A snackbar line, shown longer when [long]; [action] runs when its [actionLabel] is tapped. */
class Message(val text: String, val actionLabel: String? = null, val long: Boolean = false, val action: (() -> Unit)? = null) {
    /**
     * How long the line stays: about 4 seconds, or about 10 when [long]. One with an action, such as Undo, stays the 4
     * seconds too; a phone set to give more time to act, as with a screen reader, stretches it by itself.
     */
    val duration: SnackbarDuration get() = if (long) SnackbarDuration.Long else SnackbarDuration.Short
}

/** More changed expenses than this at once (the first load, an import) build the guesser afresh off the main thread. */
private const val REBUILD_AFTER = 200

/** How long Home may show a new transaction as just saved: the screen change, then a second of glow. */
private const val SAVED_TXN_MILLIS = 2500L
