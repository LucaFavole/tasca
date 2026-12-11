package app.tasca.domain

import app.tasca.data.Category
import app.tasca.data.MonthTotal
import app.tasca.data.NetWorth
import app.tasca.data.NetWorthPoint
import app.tasca.data.TxnKind
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.yearMonth
import kotlin.math.abs

/** What the full-screen recap shows about a [month] that has ended: its [pages], each only when it has something to say. */
data class MonthReview(val month: YearMonth, val pages: List<RecapPage>)

/** One page of the full-screen recap. */
sealed interface RecapPage {
    /** "<Month> is done": the spending verdict of [MonthRecap.of]. */
    data class Verdict(val recap: Recap) : RecapPage

    /**
     * Where the money went: the [top] expense categories of the month, largest first, out of [totalCents], losses on
     * sales left out; and the counted categories that went [up] and [down] the most against their own usual month,
     * largest move first.
     */
    data class WhereItWent(val top: List<CategoryShare>, val totalCents: Long, val up: List<Move>, val down: List<Move>) : RecapPage

    /** The month's income and expenses, as Stats counts them: every income and expense, transfers left out. */
    data class Totals(val earnedCents: Long, val spentCents: Long) : RecapPage {
        val savedCents: Long get() = earnedCents - spentCents

        /** What share of the income was saved, as a percent, or null with no income. */
        val ratePct: Double? get() = if (earnedCents > 0) savedCents * 100.0 / earnedCents else null
    }

    /**
     * Net worth from [start], taken on [startDate]: the last point before the month or, with none, its first; to [end],
     * its last; with [days]: each day of the month from the first one with a point, the last point carried forward.
     */
    data class NetWorthMonth(val start: NetWorth, val startDate: LocalDate, val end: NetWorth, val days: List<NetWorthDay>) : RecapPage

    /**
     * The [biggest] single expense, the [rent] category and losses on sales left out, with the month's [spentCents] it
     * is a share of; and the [spendingDays] of the month's [daysInMonth], as days of the month from 1, losses left out.
     */
    data class Extras(
        val biggest: Biggest?,
        val spentCents: Long,
        val rent: String?,
        val spendingDays: Set<Int>?,
        val daysInMonth: Int,
    ) : RecapPage {
        val daysWithout: Int? get() = spendingDays?.let { daysInMonth - it.size }
    }
}

/** A category's [cents] in the month; [rent] marks the category the verdict leaves out as rent. */
data class CategoryShare(val name: String, val color: Int, val icon: String, val cents: Long, val rent: Boolean)

/**
 * A category that took [cents] this month against [usualCents] in its own usual month. [new] when it had nothing in
 * any of the usual months; a category seen in only a few of them can have a usual month of 0 and not be new.
 */
data class Move(val name: String, val color: Int, val icon: String, val cents: Long, val usualCents: Long, val new: Boolean)

/** One expense: [name] as Home writes it, its [category], its [date] and its [cents]. */
data class Biggest(val name: String, val category: String, val color: Int, val icon: String, val date: LocalDate, val cents: Long)

/** How many categories "Where it went" lists, and how many moves up and down it shows at most. */
const val RECAP_TOP = 5
const val RECAP_MOVES = 3

/** A category moves when it changes by at least this much against its usual month, and by at least [MOVE_MIN_PCT] of it. */
const val MOVE_MIN_CENTS = 1_000L
const val MOVE_MIN_PCT = 20

/**
 * The recap of [month], each page only when it has data:
 * - [rows] and [totals]: each category's expenses, and the income and expenses, per month over [MonthRecap.window];
 * - [points]: the daily net worth points;
 * - [biggest]: the month's largest expense, [rent] and [losses] left out;
 * - [spendingDays]: the days of the month with an expense, [losses] left out.
 *
 * Null for the first month of use, with no income or expense in the 12 months before it, or with no page.
 */
fun monthReview(
    month: YearMonth,
    rows: List<CategoryMonth>,
    totals: List<MonthTotal>,
    points: List<NetWorthPoint>,
    biggest: Biggest?,
    spendingDays: List<LocalDate>,
    rent: Category?,
    losses: Category?,
): MonthReview? {
    val prior = (1..MonthRecap.LOOKBACK_MONTHS).map { month.minus(it, DateTimeUnit.MONTH).toString() }.toSet()
    if (totals.none { it.month in prior && it.totalCents != 0L }) return null
    val judged = MonthRecap.judge(month, rows, rent, losses)
    val went = whereItWent(month, rows, rent, losses, judged?.usualMonths.orEmpty())
    val pages = listOfNotNull(
        judged?.let { RecapPage.Verdict(it.recap) },
        went,
        totalsOf(month, totals),
        netWorthOf(month, points),
        extrasOf(month, biggest, went?.totalCents ?: 0, rent, spendingDays),
    )
    return if (pages.isEmpty()) null else MonthReview(month, pages)
}

private fun whereItWent(month: YearMonth, rows: List<CategoryMonth>, rent: Category?, losses: Category?, usualMonths: List<YearMonth>): RecapPage.WhereItWent? {
    val now = month.toString()
    val spent = rows.filter { it.month == now && it.categoryId != losses?.id && it.totalCents > 0 }
    if (spent.isEmpty()) return null
    val top = spent.sortedWith(compareByDescending<CategoryMonth> { it.totalCents }.thenBy { it.name }).take(RECAP_TOP)
        .map { CategoryShare(it.name, it.color, it.icon, it.totalCents, rent = it.categoryId == rent?.id) }
    val moves = moves(now, rows.filter { it.categoryId != rent?.id && it.categoryId != losses?.id }, usualMonths.map(YearMonth::toString))
    val up = moves.filter { it.cents > it.usualCents }.sortedWith(compareByDescending<Move> { it.cents - it.usualCents }.thenBy { it.name })
    val down = moves.filter { it.cents < it.usualCents }.sortedWith(compareBy<Move> { it.cents - it.usualCents }.thenBy { it.name })
    return RecapPage.WhereItWent(top, spent.sumOf { it.totalCents }, up.take(RECAP_MOVES), down.take(RECAP_MOVES))
}

/**
 * Each counted category against its own usual month, the middle of its totals over [usualMonths] with 0 where it had
 * none, when it moved by at least [MOVE_MIN_CENTS] and [MOVE_MIN_PCT]%. None without usual months.
 */
private fun moves(now: String, counted: List<CategoryMonth>, usualMonths: List<String>): List<Move> {
    if (usualMonths.isEmpty()) return emptyList()
    return counted.groupBy { it.categoryId }.mapNotNull { (_, months) ->
        val cents = months.firstOrNull { it.month == now }?.totalCents ?: 0
        val usual = MonthRecap.medianCents(usualMonths.map { m -> months.firstOrNull { it.month == m }?.totalCents ?: 0 })
        val change = abs(cents - usual)
        if (change < MOVE_MIN_CENTS || change * 100 < usual * MOVE_MIN_PCT) return@mapNotNull null
        // The rows carry each category's name, colour and icon as they are now.
        val c = months.first()
        Move(c.name, c.color, c.icon, cents, usual, new = months.none { it.month in usualMonths && it.totalCents > 0 })
    }
}

private fun totalsOf(month: YearMonth, totals: List<MonthTotal>): RecapPage.Totals? {
    val now = totals.filter { it.month == month.toString() }
    val earned = now.filter { it.kind == TxnKind.INCOME }.sumOf { it.totalCents }
    val spent = now.filter { it.kind == TxnKind.EXPENSE }.sumOf { it.totalCents }
    return if (earned == 0L && spent == 0L) null else RecapPage.Totals(earned, spent)
}

private fun netWorthOf(month: YearMonth, points: List<NetWorthPoint>): RecapPage.NetWorthMonth? {
    val sorted = points.sortedBy { it.date }
    val inMonth = sorted.filter { it.date.yearMonth == month }
    if (inMonth.isEmpty()) return null
    val start = sorted.lastOrNull { it.date < month.firstDay } ?: inMonth.first()
    val days = netWorthSeries(sorted, NetWorthRange.ALL, month.lastDay).filter { it.date >= month.firstDay }
    return RecapPage.NetWorthMonth(start.figures, start.date, inMonth.last().figures, days)
}

private fun extrasOf(month: YearMonth, biggest: Biggest?, spent: Long, rent: Category?, spendingDays: List<LocalDate>): RecapPage.Extras? {
    val days = spendingDays.filter { it.yearMonth == month }.mapTo(HashSet()) { it.day }
    if (biggest == null && days.isEmpty()) return null
    return RecapPage.Extras(biggest, spent, rent?.name, days.takeIf { it.isNotEmpty() }, month.numberOfDays)
}
