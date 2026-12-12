package app.tasca.domain

import app.tasca.data.AccountBalance
import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import app.tasca.data.Fund
import app.tasca.data.Goal
import app.tasca.data.Holding
import app.tasca.data.Quote
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth

/** Paolo Coletti's four pillars, filled in this order; the last gets what is left. */
enum class Pillar { LIQUIDITY, EMERGENCY, PLANNED, LONG_TERM }

/** How sure an automatic choice is: [SURE] needs no word of doubt, [LIKELY] rests on close or partial evidence, [GUESS] on none. */
enum class Confidence { SURE, LIKELY, GUESS }

/**
 * Monthly spending: the middle of [months] complete months' expenses without rent, plus the rent of the months logged
 * on average ([rentCents], included in [cents]); or, [typed], the amount typed for the pillars.
 */
data class Spending(val cents: Long, val months: Int, val rentCents: Long = 0, val typed: Boolean = false)

/**
 * What an account is for the pillars. Which account pays the expenses has nothing to do with them, so nothing is
 * guessed from it: the everyday account is the default account for expenses picked in Settings ([fromSettings]), or
 * else the first in the list with money.
 */
data class AccountRole(val kind: Kind, val fromSettings: Boolean = false) {
    enum class Kind {
        /** The default account for expenses, or the first in the list with money: it fills Liquidity first. */
        EVERYDAY,

        /** Any other account: its cash fills the pillars in the order of the list, after the everyday account's. */
        OTHER,

        /**
         * It holds investments, such as a broker's account: its cash comes after every other account's. Below zero, its
         * balance is short of what its investments cost, and they cover it.
         */
        INVESTMENT,

        /** Its cash is below zero, such as a credit card's: the other accounts' cash pays it first. */
        DEBT,
    }
}

/**
 * What a holding is for the pillars, and what the call rests on ([clue]). A [suggestion] is never applied by itself:
 * until the user answers it, the holding counts as [kind] says. A suggestion from the name while [clue] is fund data
 * goes against that data, and says so. When the user answered whether the fund is cash ([chosen]), [kind] is the
 * answer and [dataKind] what the fund data alone says.
 */
data class HoldingKind(
    val kind: Kind,
    val confidence: Confidence,
    val clue: Clue,
    val suggestion: Suggestion? = null,
    val chosen: Boolean = false,
    val dataKind: Kind = kind,
) {
    enum class Kind {
        /** A money market fund: counted as cash, in the emergency fund first, then planned expenses, never Liquidity. */
        CASH_LIKE,

        /** A bond fund: long-term, since nothing says when it matures. */
        BOND,

        /** Anything else, such as stocks or an equity fund: long-term. */
        LONG_TERM,
    }

    enum class Clue { EXTRA_ETF, YAHOO, NAME, NO_FUND_DATA }

    sealed interface Suggestion {
        /** It looks like a money market fund, from [clue], which isn't enough to count it as cash unasked. */
        data class CashLike(val clue: Clue) : Suggestion

        /** It looks like a bond fund that matures, in [year] when its name says one: it would fit Planned expenses. */
        data class Planned(val year: Int?) : Suggestion
    }
}

/** Something the pillars count: an account's cash, or a holding at its value. */
sealed interface PillarSource {
    val cents: Long

    /**
     * Where the user put the source, as stored: null to sort itself, [Pillars.LEAVE_OUT], or a pillar's number. An
     * account keeps a pillar while it has no money above zero, for when it has some again; a holding whose account is
     * left out is left out with it, whatever this says.
     */
    val choice: Int?

    /** The pillar the whole source is in by the user's [choice], which the cascade then leaves alone; null while it sorts itself. */
    val pinned: Pillar?

    /**
     * The cash of an account: its balance less what the holdings bought from it cost. A [deleted] account that still
     * holds money counts, as it does in the net worth, after the open ones.
     */
    data class Cash(
        val accountId: Long, val name: String, override val cents: Long, val role: AccountRole, val deleted: Boolean = false,
        override val choice: Int? = null,
    ) : PillarSource {
        /** Only cash above zero goes in a pillar, and only in the first three: account cash is never long-term. */
        override val pinned: Pillar? get() = Pillars.pillar(choice, Pillar.PLANNED).takeIf { cents > 0 }
    }

    /** A holding at its last quote, or, [atCost], at what it cost while it has no price yet. */
    data class Held(
        val holdingId: Long, val symbol: String, val name: String, override val cents: Long, val kind: HoldingKind, val atCost: Boolean = false,
        override val choice: Int? = null,
        val accountId: Long = 0,
    ) : PillarSource {
        override val pinned: Pillar? get() = Pillars.pillar(choice, Pillar.LONG_TERM)
    }
}

/**
 * How much of [source] is in each pillar ([inPillar]), how much is idle ([idleCents]), and how much pays the other
 * accounts' debts ([debtCents]). Together they are the source's amount; a debt's own source has none of them.
 */
data class SourceShare(val source: PillarSource, val inPillar: Map<Pillar, Long>, val idleCents: Long = 0, val debtCents: Long = 0)

/**
 * What the pillars are worked out from: every account's balance in the order of the list (deleted ones too, as the
 * net worth counts them), the holdings with their quotes and fund data, the [spending], and the [defaultAccount] for
 * expenses picked in Settings, if any.
 */
data class PillarsInput(
    val accounts: List<AccountBalance>,
    val holdings: List<Holding>,
    val quotes: Map<String, Quote>,
    val funds: Map<String, Fund>,
    val spending: Spending?,
    val today: LocalDate,
    /**
     * Every goal, done ones too. Those [Pillars.planned] keeps are Planned expenses' target while it is [Target.Goals],
     * and are covered in their order.
     */
    val goals: List<Goal> = emptyList(),
    val defaultAccount: Long? = null,
    /** The first three pillars' targets and margins, as Settings has them. */
    val targets: PillarTargets = PillarTargets(),
)

/** A goal Planned expenses cover, and how much of it they hold. */
data class CoveredGoal(val goal: Goal, val coveredCents: Long)

/**
 * Where the money is, pillar by pillar, and what each source puts in each. Without [spending] a target in months has
 * nothing to count, so only targets typed as an amount, and the goals, are filled; the rest of the account cash is
 * idle, cash-like holdings are in the emergency fund, and every other holding is long-term. [months] says how many months of
 * spending a target is, for those set in months, and [margins] how far from its target, in percent either way, each
 * pillar is still in range.
 */
data class PillarsResult(
    val spending: Spending?,
    val targets: Map<Pillar, Long>,
    val sources: List<SourceShare>,
    val months: Map<Pillar, Int> = emptyMap(),
    val margins: Map<Pillar, Int> = PillarTargets.TARGETED.associateWith { PillarTargets.DEFAULT_MARGIN },
    /** The targets as chosen in Settings, which say what kind each one is: months, an amount, or the goals. */
    val chosen: PillarTargets = PillarTargets(),
    /**
     * The accounts the user left out, whatever their cash, and the holdings left out by themselves or with their
     * account: they count nowhere, not in the pillars, nor in [totalCents].
     */
    val leftOut: List<PillarSource> = emptyList(),
    /** The accounts with no cash now that the user put in a pillar: the choice waits for money above zero. */
    val waiting: List<PillarSource.Cash> = emptyList(),
    /** The goals Planned expenses cover, in order, each with what it holds for it: the first in full before the next. */
    val goals: List<CoveredGoal> = emptyList(),
    /** The goals Planned expenses don't cover: done, or due more than [Pillars.PLANNED_YEARS] years ahead. */
    val otherGoals: List<Goal> = emptyList(),
) {
    /** Everything counted, debts included: the net worth, less what the user [left out][leftOut]. */
    val totalCents: Long get() = sources.sumOf { it.source.cents }

    fun amount(pillar: Pillar): Long = sources.sumOf { it.inPillar[pillar] ?: 0 }

    /** The pillars that fill, in Coletti's order: each one up to the first without a target. */
    val filling: List<Pillar> get() = PillarTargets.TARGETED.takeWhile { it in targets }

    val idleCents: Long get() = sources.sumOf { it.idleCents }

    /** How much [pillar] is short of its target: 0 when full, and for long-term, which has none. */
    fun short(pillar: Pillar): Long = ((targets[pillar] ?: 0) - amount(pillar)).coerceAtLeast(0)

    /**
     * Where [pillar] stands against its target and margin; null for long-term, and without targets. Under or over is
     * measured from the target itself: a value just under the range reads Under(target − value).
     */
    fun status(pillar: Pillar): PillarStatus? {
        // A target of nothing, as planned expenses have while there are no goals, has nothing to be in range of.
        val target = targets[pillar]?.takeIf { it > 0 } ?: return null
        val amount = amount(pillar)
        val slack = slack(pillar)
        return when {
            amount < target - slack -> PillarStatus.Under(target - amount)
            amount > target + slack -> PillarStatus.Over(amount - target)
            else -> PillarStatus.InRange
        }
    }

    /** How far from its target [pillar] may be and still be in range. */
    private fun slack(pillar: Pillar): Long =
        (targets[pillar] ?: 0) * (margins[pillar] ?: PillarTargets.DEFAULT_MARGIN).coerceIn(0, PillarTargets.MAX_MARGIN) / 100

    /** What [pillar] needs to come back into range from under it; 0 when it isn't under. */
    private fun underRange(pillar: Pillar): Long = ((targets[pillar] ?: 0) - slack(pillar) - amount(pillar)).coerceAtLeast(0)

    /**
     * The holdings that may be money market funds, which nothing confirms yet: until then they count as long-term,
     * and as cash they would fill the emergency fund. One the user put in a pillar isn't: whether it is cash changes
     * nothing there.
     */
    val pending: List<PillarSource.Held>
        get() = sources.map { it.source }.filterIsInstance<PillarSource.Held>()
            .filter { it.pinned == null && it.kind.suggestion is HoldingKind.Suggestion.CashLike }

    /** The [pending] holdings, one per fund: whether it is cash is asked once, for every account holding it. */
    val pendingFunds: List<PillarSource.Held> get() = pending.distinctBy { it.symbol }

    private val shortWhileInvested: Boolean
        get() = amount(Pillar.LONG_TERM) > 0 && (status(Pillar.LIQUIDITY) is PillarStatus.Under || status(Pillar.EMERGENCY) is PillarStatus.Under)

    /**
     * Liquidity or the emergency fund is under its range while money is invested long-term, though the pillars fill
     * in order: a pillar short by less than its margin isn't worth a warning. Not said while it
     * [waits][investedWhileShortWaits].
     */
    val investedWhileShort: Boolean get() = shortWhileInvested && !investedWhileShortWaits

    /**
     * [investedWhileShort] would be said, but only the emergency fund is short, and the [pending] holdings that fund
     * data could still settle are enough to bring it back into range, were they cash. A money market fund never fills
     * Liquidity and fills the emergency fund first, so only its gap counts. One extraETF already calls something else
     * doesn't count: extraETF is sure, and only a choice by hand could make it cash.
     */
    val investedWhileShortWaits: Boolean
        get() = shortWhileInvested && status(Pillar.LIQUIDITY) !is PillarStatus.Under &&
            pending.filter { it.kind.clue != HoldingKind.Clue.EXTRA_ETF }.sumOf { it.cents } >= underRange(Pillar.EMERGENCY)

    /** How much more than everything counted the first three pillars need; 0 when there is enough. */
    val beyondCents: Long get() = (targets.values.sum() - totalCents).coerceAtLeast(0)

    /** Idle cash worth pointing out: at least a month of spending. */
    val idleNotable: Boolean get() = spending != null && idleCents > 0 && idleCents >= spending.cents

    /** Where the next savings go: the first of the first three pillars still short, else long-term; null without targets. */
    val next: Pillar? get() = if (spending == null) null else Pillar.entries.firstOrNull { short(it) > 0 } ?: Pillar.LONG_TERM

    /** The four pillars' shares of what is sorted, then idle cash's, in whole percents that add up to 100. */
    fun percents(): List<Int> = Pillars.percents(Pillar.entries.map { amount(it) } + idleCents)
}

/**
 * Sorts money into Coletti's four pillars by itself: from the spending, the accounts' order and the holdings' fund
 * data, each holding's call with how sure it is and what it rests on.
 */
object Pillars {
    const val LIQUIDITY_MONTHS = 3
    const val EMERGENCY_MONTHS = 6

    /** A fund at least this much cash is a money market fund; at least this much bonds, a bond fund. */
    const val CASH_SHARE = 0.9
    const val BOND_SHARE = 0.7

    /** How far below a share a fund mix may sum and still reach it: 0.6 + 0.3 is 0.8999… */
    private const val MIX_SLACK = 1e-9

    /** How many years ahead Planned expenses look: for a goal's month, and a maturity in a fund's name. */
    const val PLANNED_YEARS = 10

    /**
     * The goals Planned expenses cover on [today], in their order: those not done and due within [PLANNED_YEARS], ones
     * already past their month too. A goal due later is long-term, as Coletti counts it.
     */
    fun planned(goals: List<Goal>, today: LocalDate): List<Goal> {
        val last = today.yearMonth.plus(PLANNED_YEARS, DateTimeUnit.YEAR)
        return goals.filter { !it.done && it.due <= last }.sortedWith(compareBy({ it.position }, { it.id }))
    }

    /** The days `dao.categoryMonths` reads for [spending]: the 12 complete months before [today]'s, as the month recap reads. */
    fun spendingWindow(today: LocalDate): Pair<LocalDate, LocalDate> {
        val month = today.yearMonth
        return month.minus(MonthRecap.LOOKBACK_MONTHS, DateTimeUnit.MONTH).firstDay to month.minus(1, DateTimeUnit.MONTH).lastDay
    }

    /** The expense categories a trade books into, which are investment costs rather than living ones: fees, tax and losses. */
    fun tradeCategories(categories: List<Category>): Set<Long> {
        val names = setOf(Defaults.FEES, Defaults.TAX, Defaults.LOSSES).map { it.lowercase() }
        return categories.filter { it.kind == CategoryKind.EXPENSE && it.name.trim().lowercase() in names }.mapTo(HashSet()) { it.id }
    }

    /**
     * The monthly spending, from [rows] as `dao.categoryMonths` gives them for every account over [spendingWindow],
     * the [excluded] categories left out. Its months are those before [today]'s that the month recap would take a
     * usual month from: the last 6 well-logged ones of the 12 before it, so a month logged only in part doesn't count.
     * It is the middle of those months without the [rent] category (none when null), plus the rent of the 12 months on
     * average, from the first month with an expense: rent paid every few months would otherwise land the middle
     * between a month with it and one without, and rent paid once a year would fall outside the 6. Null with fewer
     * than 3 months.
     */
    fun spending(rows: List<CategoryMonth>, excluded: Set<Long>, today: LocalDate, rent: Long?): Spending? {
        val byMonth = rows.filter { it.categoryId !in excluded }.groupBy { it.month }
        fun of(month: kotlinx.datetime.YearMonth) = byMonth[month.toString()].orEmpty()
        val months = MonthRecap.usualMonths(today.yearMonth) { m -> of(m).sumOf { it.count } }?.months.orEmpty()
        if (months.size < MonthRecap.MIN_USUAL_MONTHS) return null
        val window = (1..MonthRecap.LOOKBACK_MONTHS).map { today.yearMonth.minus(it, DateTimeUnit.MONTH) }
        val logged = window.filter { m -> window.any { it <= m && of(it).isNotEmpty() } }
        val rentCents = logged.sumOf { m -> of(m).filter { it.categoryId == rent }.sumOf { it.totalCents } } / logged.size.coerceAtLeast(1)
        val middle = MonthRecap.medianCents(months.map { m -> of(m).filter { it.categoryId != rent }.sumOf { it.totalCents } })
        return Spending(middle + rentCents, months.size, rentCents)
    }

    /**
     * Each account's role, by id, [ordered] as the pillars take them. An account whose [cash] is below zero is a debt,
     * unless it holds investments ([investing]), which cover it. The everyday account is the [defaultAccount] for
     * expenses while it is open and has cash, else the first open account with cash.
     */
    private fun roles(ordered: List<AccountBalance>, cash: Map<Long, Long>, investing: Set<Long>, defaultAccount: Long?): Map<Long, AccountRole> {
        fun usable(a: AccountBalance) = !a.deleted && cash.getValue(a.id) > 0
        val chosen = ordered.firstOrNull { it.id == defaultAccount && usable(it) }
        val everyday = chosen ?: ordered.firstOrNull(::usable)
        return ordered.associate { a ->
            a.id to when {
                cash.getValue(a.id) < 0 -> AccountRole(if (a.id in investing) AccountRole.Kind.INVESTMENT else AccountRole.Kind.DEBT)
                a.id == everyday?.id -> AccountRole(AccountRole.Kind.EVERYDAY, fromSettings = chosen != null)
                a.id in investing -> AccountRole(AccountRole.Kind.INVESTMENT)
                else -> AccountRole(AccountRole.Kind.OTHER)
            }
        }
    }

    /**
     * What a holding is, from its [fund] data, else its [name]:
     * - extraETF's mix: at least [CASH_SHARE] cash is a money market fund, at least [BOND_SHARE] bonds a bond fund,
     *   anything else long-term, all sure, since extraETF classes the fund itself;
     * - without it, Yahoo's: [BOND_SHARE] bonds is likely a bond fund, and [CASH_SHARE] cash only suggests a money
     *   market fund, since Yahoo's mix for a swap ETF can describe its collateral;
     * - with no fund data at all, a bond word in the name makes it likely a bond fund.
     * A money market word in the name suggests counting it as cash unless it already is, even against the fund data,
     * which is then shown as disagreeing; a bond fund whose name says it matures within [PLANNED_YEARS] is suggested
     * for Planned expenses.
     * The user's answer, kept on the fund ([TypedDetails.cashLike][app.tasca.data.TypedDetails.cashLike]), wins over all
     * of this, and settles the money market suggestion.
     */
    fun holdingKind(name: String, fund: Fund?, today: LocalDate): HoldingKind {
        val data = detected(name, fund, today)
        return when (fund?.typed?.cashLike) {
            null -> data
            true -> HoldingKind(HoldingKind.Kind.CASH_LIKE, Confidence.SURE, data.clue, chosen = true, dataKind = data.kind)
            false -> HoldingKind(
                if (data.kind == HoldingKind.Kind.CASH_LIKE) HoldingKind.Kind.LONG_TERM else data.kind, Confidence.SURE, data.clue,
                data.suggestion as? HoldingKind.Suggestion.Planned, chosen = true, dataKind = data.kind,
            )
        }
    }

    private fun detected(name: String, fund: Fund?, today: LocalDate): HoldingKind {
        val extra = fund?.extraEtf?.takeIf { it.fetchedAt > 0 }?.assets.orEmpty()
        val yahoo = fund?.yahoo?.takeIf { it.fetchedAt > 0 }?.assets.orEmpty()
        val text = name.lowercase()
        val byName = HoldingKind.Suggestion.CashLike(HoldingKind.Clue.NAME).takeIf { CASH_WORDS.any { it in text } }
        fun bond(sure: Confidence, clue: HoldingKind.Clue) = HoldingKind(HoldingKind.Kind.BOND, sure, clue, byName ?: planned(text, today))
        return when {
            extra.reaches(AssetClass.CASH, CASH_SHARE) -> HoldingKind(HoldingKind.Kind.CASH_LIKE, Confidence.SURE, HoldingKind.Clue.EXTRA_ETF)
            extra.reaches(AssetClass.BONDS, BOND_SHARE) -> bond(Confidence.SURE, HoldingKind.Clue.EXTRA_ETF)
            extra.isNotEmpty() -> HoldingKind(HoldingKind.Kind.LONG_TERM, Confidence.SURE, HoldingKind.Clue.EXTRA_ETF, byName)
            yahoo.reaches(AssetClass.BONDS, BOND_SHARE) -> bond(Confidence.LIKELY, HoldingKind.Clue.YAHOO)
            yahoo.reaches(AssetClass.CASH, CASH_SHARE) -> HoldingKind(
                HoldingKind.Kind.LONG_TERM, Confidence.LIKELY, HoldingKind.Clue.YAHOO, HoldingKind.Suggestion.CashLike(HoldingKind.Clue.YAHOO),
            )
            yahoo.isNotEmpty() -> HoldingKind(HoldingKind.Kind.LONG_TERM, Confidence.SURE, HoldingKind.Clue.YAHOO, byName)
            byName != null -> HoldingKind(HoldingKind.Kind.LONG_TERM, Confidence.LIKELY, HoldingKind.Clue.NAME, byName)
            BOND_WORDS.any { it in text } -> bond(Confidence.LIKELY, HoldingKind.Clue.NAME)
            else -> HoldingKind(HoldingKind.Kind.LONG_TERM, Confidence.GUESS, HoldingKind.Clue.NO_FUND_DATA)
        }
    }

    private fun Map<AssetClass, Double>.reaches(asset: AssetClass, share: Double) = (this[asset] ?: 0.0) + MIX_SLACK >= share

    /**
     * Planned expenses, when a fund's lowercase [text] says it matures: in a year from [today]'s to [PLANNED_YEARS]
     * ahead, or, with no year at all, by a maturity word. A year past or further ahead suggests nothing.
     */
    private fun planned(text: String, today: LocalDate): HoldingKind.Suggestion.Planned? {
        val years = YEAR.findAll(text).map { it.groupValues[1].toInt() }.toList()
        val year = years.firstOrNull { it in today.year..today.year + PLANNED_YEARS }
        return when {
            year != null -> HoldingKind.Suggestion.Planned(year)
            years.isEmpty() && MATURITY_WORDS.any { it in text } -> HoldingKind.Suggestion.Planned(null)
            else -> null
        }
    }

    private val YEAR = Regex("""(?:^|\D)(20\d\d)(?=\D|$)""")
    private val CASH_WORDS = listOf("money market", "monetari", "overnight", "€str", "geldmarkt")
    private val BOND_WORDS = listOf("bond", "obblig", "btp", "bund", "treasur", "govt", "gilt")
    private val MATURITY_WORDS = listOf("maturity", "ibonds", "scadenza")

    /**
     * The pillars of [input]. Each account's cash and each holding is a source, and the cascade fills, in order:
     * 1. the debts, from account cash, the everyday account first, then from cash-like holdings,
     *    then from the other holdings, so that what the pillars hold adds up to the net worth while it is above zero.
     *    An account below zero that holds investments is covered by them first, long-term ones before cash-like ones,
     *    so that the emergency fund keeps its money market fund: its balance is short of what they cost;
     * 2. Liquidity, from account cash only, the everyday account first: a money market fund never covers it;
     * 3. the emergency fund, from cash-like holdings first, then account cash, the everyday account last;
     * 4. Planned expenses, from the account cash left, then the cash-like holdings left.
     * A pillar fills only while every pillar before it has a target: months without a monthly spending have none.
     * Accounts come in the order of the list, investment accounts' after every other's. What is left of the account
     * cash is idle, never long-term; what is left of the cash-like holdings stays in the emergency fund, beyond its
     * target if need be; what is left of every other holding is long-term. One source can end up in several pillars.
     */
    fun of(input: PillarsInput): PillarsResult {
        val invested = input.holdings.groupBy { it.accountId }.mapValues { (_, hs) -> hs.sumOf { it.investedCents } }
        val cash = input.accounts.associate { it.id to it.balanceCents - (invested[it.id] ?: 0) }
        val investing = input.holdings.mapTo(HashSet()) { it.accountId }
        // What the user left out counts nowhere: an account with everything it holds, since what a shared account
        // holds isn't the user's either. The rest in the list's order, deleted accounts after the open ones and
        // investment accounts after the others.
        val (outAccounts, counted) = input.accounts.partition { it.pillar == LEAVE_OUT }
        val outIds = outAccounts.mapTo(HashSet()) { it.id }
        val ordered = counted.sortedWith(compareBy<AccountBalance> { it.id in investing }.thenBy { it.deleted })
        val roles = roles(ordered, cash, investing, input.defaultAccount)

        fun cashOf(a: AccountBalance) = PillarSource.Cash(
            a.id, a.name, cash.getValue(a.id),
            roles[a.id] ?: AccountRole(if (a.id in investing) AccountRole.Kind.INVESTMENT else AccountRole.Kind.OTHER), a.deleted, a.pillar,
        )
        fun heldOf(h: Holding): PillarSource.Held? {
            val quote = input.quotes[h.symbol]
            val cents = h.valueCents(quote).takeIf { it != 0L } ?: return null
            return PillarSource.Held(
                h.id, h.symbol, h.name, cents, holdingKind(h.name, input.funds[h.symbol], input.today), atCost = quote == null,
                choice = h.pillar, accountId = h.accountId,
            )
        }
        val accounts = ordered.filter { cash.getValue(it.id) != 0L }
        val (outHoldings, countedHoldings) = input.holdings.partition { it.pillar == LEAVE_OUT || it.accountId in outIds }
        val sources: List<PillarSource> = accounts.map(::cashOf) + countedHoldings.mapNotNull(::heldOf)
        val leftOut: List<PillarSource> = outAccounts.map(::cashOf) + outHoldings.mapNotNull(::heldOf)
        val waiting = ordered.filter { cash.getValue(it.id) == 0L && pillar(it.pillar, Pillar.PLANNED) != null }.map(::cashOf)
        val spending = input.spending
        val planned = planned(input.goals, input.today)
        // Months need the monthly spending; an amount typed, or the goals, don't.
        val targets = PillarTargets.TARGETED.mapNotNull { p ->
            when (val t = input.targets.of(p)) {
                is Target.Months -> spending?.let { it.cents * t.months }
                is Target.Amount -> t.cents
                Target.Goals, null -> planned.sumOf { it.amountCents }
            }?.let { p to it }
        }.toMap()

        // What is left of each source, by its place in [sources], as the cascade takes from it.
        val left = sources.map { it.cents.coerceAtLeast(0) }.toLongArray()
        val inPillar = sources.map { mutableMapOf<Pillar, Long>() }
        val debt = LongArray(sources.size)
        val positive = accounts.indices.filter { left[it] > 0 }
        fun kind(i: Int) = roles.getValue(accounts[i].id).kind
        // In the list's order, which already has investment accounts last; the everyday account first or last.
        val everydayFirst = positive.sortedBy { kind(it) != AccountRole.Kind.EVERYDAY }
        val everydayLast = positive.sortedBy { if (kind(it) == AccountRole.Kind.INVESTMENT) 2 else if (kind(it) == AccountRole.Kind.EVERYDAY) 1 else 0 }
        val (cashLike, longTerm) = sources.indices.filter { sources[it] is PillarSource.Held && left[it] > 0 }
            .partition { (sources[it] as PillarSource.Held).kind.kind == HoldingKind.Kind.CASH_LIKE }

        /** Takes up to [need] from [from], in order, into [into]; returns what it couldn't find. */
        fun take(need: Long, from: List<Int>, into: (Int, Long) -> Unit): Long {
            var still = need
            for (i in from) {
                val part = minOf(still, left[i])
                if (part <= 0) continue
                left[i] -= part
                into(i, part)
                still -= part
            }
            return still
        }
        val holdingAccount = input.holdings.associate { it.id to it.accountId }
        fun heldBy(accountId: Long, from: List<Int>) = from.filter { holdingAccount[(sources[it] as PillarSource.Held).holdingId] == accountId }
        val owed = accounts.filter { cash.getValue(it.id) < 0 }.sumOf { a ->
            take(-cash.getValue(a.id), heldBy(a.id, longTerm) + heldBy(a.id, cashLike)) { i, part -> debt[i] += part }
        }
        take(owed, everydayFirst + cashLike + longTerm) { i, part -> debt[i] += part }
        // What the user put in a pillar goes there whole, counts towards its target and is left alone by the cascade,
        // even while the cascade waits to fill that pillar.
        for (i in sources.indices) {
            val pillar = sources[i].pinned ?: continue
            if (left[i] > 0) inPillar[i][pillar] = (inPillar[i][pillar] ?: 0) + left[i]
            left[i] = 0
        }
        fun fill(pillar: Pillar, from: List<Int>) =
            take((targets.getValue(pillar) - inPillar.sumOf { it[pillar] ?: 0 }).coerceAtLeast(0), from) { i, part -> inPillar[i][pillar] = (inPillar[i][pillar] ?: 0) + part }
        // In Coletti's order, a pillar fills only once every pillar before it has a target ([PillarsResult.filling]):
        // planned expenses never take the cash Liquidity and the emergency fund may need, before their months can be
        // counted or amounts are typed.
        // A money market fund never covers Liquidity: the emergency fund takes it first, planned expenses after the cash.
        val from = mapOf(
            Pillar.LIQUIDITY to everydayFirst,
            Pillar.EMERGENCY to cashLike + everydayLast,
            Pillar.PLANNED to everydayLast + cashLike,
        )
        for (pillar in PillarTargets.TARGETED.takeWhile { it in targets }) fill(pillar, from.getValue(pillar))
        // What money market funds hold beyond those targets, or while the cascade waits, stays in the emergency fund.
        for (i in cashLike) {
            if (left[i] > 0) inPillar[i][Pillar.EMERGENCY] = (inPillar[i][Pillar.EMERGENCY] ?: 0) + left[i]
            left[i] = 0
        }
        for (i in longTerm) {
            if (left[i] > 0) inPillar[i][Pillar.LONG_TERM] = (inPillar[i][Pillar.LONG_TERM] ?: 0) + left[i]
            left[i] = 0
        }
        return PillarsResult(
            spending, targets,
            sources.mapIndexed { i, s ->
                if (s.cents < 0) SourceShare(s, emptyMap()) else SourceShare(s, inPillar[i], idleCents = left[i], debtCents = debt[i])
            },
            PillarTargets.TARGETED.mapNotNull { p -> (input.targets.of(p) as? Target.Months)?.let { p to it.months } }.toMap(),
            PillarTargets.TARGETED.associateWith { input.targets.margin(it) },
            input.targets,
            leftOut = leftOut,
            waiting = waiting,
            goals = covered(planned, inPillar.sumOf { it[Pillar.PLANNED] ?: 0 }),
            otherGoals = input.goals.filter { it !in planned },
        )
    }

    /** What an account's or a holding's stored pillar means: 0 to leave it out, else the pillar of that number. */
    const val LEAVE_OUT = 0

    /** The pillar numbered [n] (1 to 4), up to [highest]; null for anything else, which sorts itself or is left out. */
    fun pillar(n: Int?, highest: Pillar): Pillar? = n?.takeIf { it in 1..highest.ordinal + 1 }?.let { Pillar.entries[it - 1] }

    /** A pillar as Settings and the backup number it: 1 to 4. */
    fun number(pillar: Pillar): Int = pillar.ordinal + 1

    /** [goals] in order, sharing out the [held] amount: each goal is covered in full before the next gets any. */
    private fun covered(goals: List<Goal>, held: Long): List<CoveredGoal> {
        var left = held
        return goals.map { g -> CoveredGoal(g, minOf(g.amountCents, left).also { left -= it }) }
    }

    /**
     * [parts] as whole percents of their sum that add up to 100: each rounded down, then a point each to the largest
     * remainders, the earlier part first on a tie. A part below zero counts as none; with nothing above zero, all 0.
     */
    fun percents(parts: List<Long>): List<Int> {
        val positive = parts.map { it.coerceAtLeast(0) }
        val total = positive.sum()
        if (total <= 0) return parts.map { 0 }
        val floors = positive.map { (it * 100 / total).toInt() }
        val remainders = positive.map { it * 100 % total }
        val gets = positive.indices.sortedWith(compareByDescending<Int> { remainders[it] }.thenBy { it }).take(100 - floors.sum()).toSet()
        return floors.mapIndexed { i, f -> if (i in gets) f + 1 else f }
    }
}
