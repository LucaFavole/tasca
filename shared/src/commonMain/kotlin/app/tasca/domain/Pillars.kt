package app.tasca.domain

import app.tasca.data.AccountBalance
import app.tasca.data.AccountHabit
import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import app.tasca.data.Fund
import app.tasca.data.Holding
import app.tasca.data.Quote
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.yearMonth

/** Paolo Coletti's four pillars, filled in this order; the last gets what is left. */
enum class Pillar { LIQUIDITY, EMERGENCY, PLANNED, LONG_TERM }

/** How sure an automatic choice is: [SURE] needs no word of doubt, [LIKELY] rests on close or partial evidence, [GUESS] on none. */
enum class Confidence { SURE, LIKELY, GUESS }

/** Monthly spending: the middle of [months] complete months' expenses. */
data class Spending(val cents: Long, val months: Int)

/**
 * What an account is, from its habits over the last complete months: it paid [sharePct] of the expenses, and received
 * a transfer in [transferMonths] of those months.
 */
data class AccountRole(val kind: Kind, val confidence: Confidence, val sharePct: Int, val transferMonths: Int) {
    enum class Kind {
        /** It pays the most spending: it fills Liquidity first. */
        EVERYDAY,

        /** It pays little: it fills the emergency fund and planned expenses first. Sure when money is moved into it regularly. */
        SAVINGS,

        /** A second account that pays a fair part of the spending, such as a card. */
        OTHER,

        /** Its cash is below zero, such as a credit card's: the other accounts' cash pays it first. */
        DEBT,
    }
}

/**
 * What a holding is for the pillars, and what the call rests on ([clue]). A [suggestion] is never applied by itself:
 * until the user answers it, the holding counts as [kind] says. A suggestion from the name while [clue] is fund data
 * goes against that data, and says so.
 */
data class HoldingKind(val kind: Kind, val confidence: Confidence, val clue: Clue, val suggestion: Suggestion? = null) {
    enum class Kind {
        /** A money market fund: counted as cash, and the emergency fund takes it first. */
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
     * The cash of an account: its balance less what the holdings bought from it cost. A [deleted] account that still
     * holds money counts, as it does in the net worth, and pays nothing, so it reads as savings.
     */
    data class Cash(val accountId: Long, val name: String, override val cents: Long, val role: AccountRole, val deleted: Boolean = false) : PillarSource

    /** A holding at its last quote, or, [atCost], at what it cost while it has no price yet. */
    data class Held(
        val holdingId: Long, val symbol: String, val name: String, override val cents: Long, val kind: HoldingKind, val atCost: Boolean = false,
    ) : PillarSource
}

/**
 * How much of [source] is in each pillar ([inPillar]), how much is idle ([idleCents]), and how much pays the other
 * accounts' debts ([debtCents]). Together they are the source's amount; a debt's own source has none of them.
 */
data class SourceShare(val source: PillarSource, val inPillar: Map<Pillar, Long>, val idleCents: Long = 0, val debtCents: Long = 0)

/**
 * What the pillars are worked out from: every account's balance (deleted ones too, as the net worth counts them),
 * their [habits] over [Pillars.habitWindow], the holdings with their quotes and fund data, and the [spending].
 */
data class PillarsInput(
    val accounts: List<AccountBalance>,
    val habits: List<AccountHabit>,
    val holdings: List<Holding>,
    val quotes: Map<String, Quote>,
    val funds: Map<String, Fund>,
    val spending: Spending?,
    val today: LocalDate,
    val liquidityMonths: Int = Pillars.LIQUIDITY_MONTHS,
    val emergencyMonths: Int = Pillars.EMERGENCY_MONTHS,
    /** What the goals of the next 10 years add up to: Planned expenses' target. */
    val plannedCents: Long = 0,
)

/**
 * Where the money is, pillar by pillar, and what each source puts in each. Without [spending] there are no targets:
 * account cash and cash-like holdings are idle, every other holding is long-term. [months] says how many months of
 * spending Liquidity's and the emergency fund's targets are.
 */
data class PillarsResult(
    val spending: Spending?,
    val targets: Map<Pillar, Long>,
    val sources: List<SourceShare>,
    val months: Map<Pillar, Int> = emptyMap(),
) {
    /** Everything counted, debts included: the net worth. */
    val totalCents: Long get() = sources.sumOf { it.source.cents }

    fun amount(pillar: Pillar): Long = sources.sumOf { it.inPillar[pillar] ?: 0 }

    val idleCents: Long get() = sources.sumOf { it.idleCents }

    /** How much [pillar] is short of its target: 0 when full, and for long-term, which has none. */
    fun short(pillar: Pillar): Long = ((targets[pillar] ?: 0) - amount(pillar)).coerceAtLeast(0)

    /** Liquidity or the emergency fund is short while money is invested long-term, though the pillars fill in order. */
    val investedWhileShort: Boolean get() = amount(Pillar.LONG_TERM) > 0 && (short(Pillar.LIQUIDITY) > 0 || short(Pillar.EMERGENCY) > 0)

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
 * Sorts money into Coletti's four pillars by itself: from the spending, the accounts' habits and the holdings' fund
 * data, each choice with how sure it is and what it rests on.
 */
object Pillars {
    const val LIQUIDITY_MONTHS = 3
    const val EMERGENCY_MONTHS = 6

    /** The everyday account is sure when it pays at least this percent of the spending. */
    const val EVERYDAY_PCT = 60

    /** An account paying less than this percent of the spending is savings: sure with a transfer in for [SAVINGS_TRANSFER_MONTHS] of the months. */
    const val SAVINGS_PCT = 20
    const val SAVINGS_TRANSFER_MONTHS = 4

    /** A fund at least this much cash is a money market fund; at least this much bonds, a bond fund. */
    const val CASH_SHARE = 0.9
    const val BOND_SHARE = 0.7

    /** How far below a share a fund mix may sum and still reach it: 0.6 + 0.3 is 0.8999… */
    private const val MIX_SLACK = 1e-9

    /** How many years ahead a maturity in a fund's name can be for Planned expenses. */
    const val PLANNED_YEARS = 10

    /** The days `dao.categoryMonths` reads for [spending]: the 12 complete months before [today]'s, as the month recap reads. */
    fun spendingWindow(today: LocalDate): Pair<LocalDate, LocalDate> {
        val month = today.yearMonth
        return month.minus(MonthRecap.LOOKBACK_MONTHS, DateTimeUnit.MONTH).firstDay to month.minus(1, DateTimeUnit.MONTH).lastDay
    }

    /** The days `dao.accountHabits` reads: the 6 complete months before [today]'s. */
    fun habitWindow(today: LocalDate): Pair<LocalDate, LocalDate> {
        val month = today.yearMonth
        return month.minus(MonthRecap.USUAL_MONTHS, DateTimeUnit.MONTH).firstDay to month.minus(1, DateTimeUnit.MONTH).lastDay
    }

    /** The expense categories a trade books into, which are investment costs rather than living ones: fees, tax and losses. */
    fun tradeCategories(categories: List<Category>): Set<Long> {
        val names = setOf(Defaults.FEES, Defaults.TAX, Defaults.LOSSES).map { it.lowercase() }
        return categories.filter { it.kind == CategoryKind.EXPENSE && it.name.trim().lowercase() in names }.mapTo(HashSet()) { it.id }
    }

    /**
     * The monthly spending: the middle of the months before [today]'s that the month recap would take a usual month
     * from (the last 6 well-logged ones of the 12 before it, so a month logged only in part doesn't count), from [rows]
     * as `dao.categoryMonths` gives them for every account over [spendingWindow], rent included and the [excluded]
     * categories left out. Null with fewer than 3 such months.
     */
    fun spending(rows: List<CategoryMonth>, excluded: Set<Long>, today: LocalDate): Spending? {
        val byMonth = rows.filter { it.categoryId !in excluded }.groupBy { it.month }
        fun of(month: kotlinx.datetime.YearMonth) = byMonth[month.toString()].orEmpty()
        val months = MonthRecap.usualMonths(today.yearMonth) { m -> of(m).sumOf { it.count } }?.months.orEmpty()
        if (months.size < MonthRecap.MIN_USUAL_MONTHS) return null
        return Spending(MonthRecap.medianCents(months.map { m -> of(m).sumOf { it.totalCents } }), months.size)
    }

    /**
     * Each account's role, by id, from what it paid ([spent]) and how often money came in ([habits]); its [cash]
     * below zero makes it a debt. The everyday account has cash: a card paid off every month, at zero, isn't. With no
     * [spending], or no account with cash paying any, a guess.
     */
    private fun roles(
        accounts: List<AccountBalance>, habits: Map<Long, AccountHabit>, spent: Map<Long, Long>, cash: Map<Long, Long>, spending: Spending?,
    ): Map<Long, AccountRole> {
        val total = spent.values.sum()
        val everyday = accounts.sortedWith(bySpending(spent)).firstOrNull { cash.getValue(it.id) > 0 && spent.getValue(it.id) > 0 }
        return accounts.associate { a ->
            // Rounded down, so the share shown and the one the thresholds read are the same number.
            val share = if (total > 0) (spent.getValue(a.id) * 100 / total).toInt() else 0
            val months = habits[a.id]?.transferMonths ?: 0
            fun role(kind: AccountRole.Kind, sure: Confidence) = AccountRole(kind, sure, share, months)
            a.id to when {
                cash.getValue(a.id) < 0 -> role(AccountRole.Kind.DEBT, Confidence.SURE)
                spending == null || everyday == null -> role(AccountRole.Kind.OTHER, Confidence.GUESS)
                a.id == everyday.id -> role(AccountRole.Kind.EVERYDAY, if (share >= EVERYDAY_PCT) Confidence.SURE else Confidence.LIKELY)
                share >= SAVINGS_PCT -> role(AccountRole.Kind.OTHER, Confidence.SURE)
                months >= SAVINGS_TRANSFER_MONTHS -> role(AccountRole.Kind.SAVINGS, Confidence.SURE)
                else -> role(AccountRole.Kind.SAVINGS, Confidence.LIKELY)
            }
        }
    }

    /** The accounts that paid the most first; on a tie, the one added first. */
    private fun bySpending(spent: Map<Long, Long>) = compareByDescending<AccountBalance> { spent.getValue(it.id) }.thenBy { it.id }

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
     */
    fun holdingKind(name: String, fund: Fund?, today: LocalDate): HoldingKind {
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
     * 1. the debts, from account cash, the accounts that pay the most spending first, then from cash-like holdings,
     *    then from the other holdings, so that what the pillars hold adds up to the net worth while it is above zero;
     * 2. Liquidity, from account cash, the accounts that pay the most first, then from cash-like holdings;
     * 3. the emergency fund, from cash-like holdings first, then account cash, the accounts that pay the least first;
     * 4. Planned expenses, from the account cash left, then the cash-like holdings left.
     * What is left of both is idle; what is left of every other holding is long-term. One source can end up in
     * several pillars.
     */
    fun of(input: PillarsInput): PillarsResult {
        val invested = input.holdings.groupBy { it.accountId }.mapValues { (_, hs) -> hs.sumOf { it.investedCents } }
        val cash = input.accounts.associate { it.id to it.balanceCents - (invested[it.id] ?: 0) }
        val habits = input.habits.associateBy { it.accountId }
        val spent = input.accounts.associate { a -> a.id to if (a.deleted) 0L else (habits[a.id]?.spentCents ?: 0).coerceAtLeast(0) }
        val roles = roles(input.accounts, habits, spent, cash, input.spending)

        val accounts = input.accounts.filter { cash.getValue(it.id) != 0L }
        val sources: List<PillarSource> = accounts.map { PillarSource.Cash(it.id, it.name, cash.getValue(it.id), roles.getValue(it.id), it.deleted) } +
            input.holdings.mapNotNull { h ->
                val quote = input.quotes[h.symbol]
                val cents = h.valueCents(quote).takeIf { it != 0L } ?: return@mapNotNull null
                PillarSource.Held(h.id, h.symbol, h.name, cents, holdingKind(h.name, input.funds[h.symbol], input.today), atCost = quote == null)
            }
        val spending = input.spending
        val targets = if (spending == null) emptyMap() else mapOf(
            Pillar.LIQUIDITY to spending.cents * input.liquidityMonths,
            Pillar.EMERGENCY to spending.cents * input.emergencyMonths,
            Pillar.PLANNED to input.plannedCents,
        )

        // What is left of each source, by its place in [sources], as the cascade takes from it.
        val left = sources.map { it.cents.coerceAtLeast(0) }.toLongArray()
        val inPillar = sources.map { mutableMapOf<Pillar, Long>() }
        val debt = LongArray(sources.size)
        val positive = accounts.indices.filter { left[it] > 0 }
        val spendersFirst = positive.sortedWith(compareBy(bySpending(spent)) { accounts[it] })
        val saversFirst = positive.sortedWith(compareBy<Int> { spent.getValue(accounts[it].id) }.thenBy { accounts[it].id })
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
        take(-accounts.sumOf { cash.getValue(it.id).coerceAtMost(0) }, spendersFirst + cashLike + longTerm) { i, part -> debt[i] += part }
        fun fill(pillar: Pillar, from: List<Int>) = take(targets.getValue(pillar), from) { i, part -> inPillar[i][pillar] = (inPillar[i][pillar] ?: 0) + part }
        if (spending != null) {
            fill(Pillar.LIQUIDITY, spendersFirst + cashLike)
            fill(Pillar.EMERGENCY, cashLike + saversFirst)
            fill(Pillar.PLANNED, saversFirst + cashLike)
        }
        for (i in longTerm) {
            if (left[i] > 0) inPillar[i][Pillar.LONG_TERM] = left[i]
            left[i] = 0
        }
        return PillarsResult(
            spending, targets,
            sources.mapIndexed { i, s ->
                if (s.cents < 0) SourceShare(s, emptyMap()) else SourceShare(s, inPillar[i], idleCents = left[i], debtCents = debt[i])
            },
            mapOf(Pillar.LIQUIDITY to input.liquidityMonths, Pillar.EMERGENCY to input.emergencyMonths),
        )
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
