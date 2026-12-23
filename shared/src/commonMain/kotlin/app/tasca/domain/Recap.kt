package app.tasca.domain

import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.TradeRole
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlin.math.roundToInt

/** The month recap's verdict on a month that has ended: its spending against a usual month. */
sealed interface Recap {
    /** The month the recap is about. */
    val month: YearMonth
    /** The counted categories that took the most in [month], largest first: one or two names. */
    val top: List<String>
    /** The name of the category left out as rent, as it is called now; null when no category is. */
    val rent: String?
    /** The name of the category of losses on sales that is left out, as it is called now; null when there is none. */
    val losses: String?

    /** Spending [pct]% under a usual month, at least [MonthRecap.THRESHOLD_PCT]. [usualOf] is how many months the usual month is the middle of (3 to 6). */
    data class Good(
        override val month: YearMonth, override val top: List<String>, override val rent: String?, override val losses: String?,
        val pct: Int, val fell: Fall?, val usualOf: Int,
    ) : Recap

    data class Usual(
        override val month: YearMonth, override val top: List<String>, override val rent: String?, override val losses: String?,
        val usualOf: Int,
    ) : Recap

    /** At least [MonthRecap.THRESHOLD_PCT]% over a usual month. It carries no figure on purpose: the recap shows none. */
    data class More(
        override val month: YearMonth, override val top: List<String>, override val rent: String?, override val losses: String?,
        val usualOf: Int,
    ) : Recap

    data class NoVerdict(
        override val month: YearMonth, override val top: List<String>, override val rent: String?, override val losses: String?,
        val why: Why,
    ) : Recap

    enum class Why { THIN_MONTH, SHORT_HISTORY }
}

/** The category that went down the most: [name] took [cents] less than in its own usual month. */
data class Fall(val name: String, val cents: Long)

/** A month's [recap], and the [usualMonths] its usual month is the middle of: none when there is no verdict. */
data class Judged(val recap: Recap, val usualMonths: List<YearMonth>)

/**
 * Judges a month that has ended against a usual month: the middle of the last 6 well-logged months before it, among
 * the 12 before it. Every expense counts but rent and losses on sales.
 */
object MonthRecap {
    const val THRESHOLD_PCT = 15
    const val LOOKBACK_MONTHS = 12
    const val USUAL_MONTHS = 6
    const val MIN_USUAL_MONTHS = 3

    /** The first and last day of the rows [judge] needs for [month]: the 12 months before it, and the month itself. */
    fun window(month: YearMonth): Pair<LocalDate, LocalDate> = month.minus(LOOKBACK_MONTHS, DateTimeUnit.MONTH).firstDay to month.lastDay

    /**
     * The verdict on [month] from [rows], each category's expenses per month as `dao.categoryMonths` gives them over
     * [window], with the months its usual month is the middle of, which the recap's moves compare each category with.
     * Rows of [rent] and [losses] are left out. Null when there is nothing to judge: [month] has no counted expense, or
     * nothing was counted in the 12 months before it (the first month of use).
     */
    fun judge(month: YearMonth, rows: List<CategoryMonth>, rent: Category?, losses: Category?): Judged? {
        val leftOut = setOfNotNull(rent?.id, losses?.id)
        val byMonth = rows.filter { it.categoryId !in leftOut }.groupBy { it.month }
        fun counted(m: YearMonth) = byMonth[m.toString()].orEmpty()
        fun count(m: YearMonth) = counted(m).sumOf { it.count }
        fun spent(m: YearMonth) = counted(m).sumOf { it.totalCents }

        val count = count(month)
        if (count == 0) return null
        val logged = usualMonths(month, ::count) ?: return null

        val rentName = rent?.name
        val lossesName = losses?.name
        val byTotal = counted(month).sortedWith(compareByDescending<CategoryMonth> { it.totalCents }.thenBy { it.name }).map { it.name }
        fun noVerdict(why: Recap.Why) = Judged(Recap.NoVerdict(month, byTotal.take(2), rentName, lossesName, why), emptyList())
        if (count < logged.middleCount / 2) return noVerdict(Recap.Why.THIN_MONTH)

        val usualMonths = logged.months
        if (usualMonths.size < MIN_USUAL_MONTHS) return noVerdict(Recap.Why.SHORT_HISTORY)
        val usual = medianCents(usualMonths.map(::spent))
        if (usual <= 0) return noVerdict(Recap.Why.SHORT_HISTORY)

        val spent = spent(month)
        val n = usualMonths.size
        val recap = when {
            spent * 100 <= usual * (100 - THRESHOLD_PCT) -> Recap.Good(
                month, byTotal.take(1), rentName, lossesName,
                pct = ((usual - spent) * 100.0 / usual).roundToInt(), fell = fell(month, usualMonths, ::counted), usualOf = n,
            )
            spent * 100 >= usual * (100 + THRESHOLD_PCT) -> Recap.More(month, byTotal.take(2), rentName, lossesName, n)
            else -> Recap.Usual(month, byTotal.take(1), rentName, lossesName, n)
        }
        return Judged(recap, usualMonths)
    }

    /**
     * The category that fell the most below its own usual month, the middle of its totals over [usualMonths] with 0
     * where it had none; null when none fell.
     */
    private fun fell(month: YearMonth, usualMonths: List<YearMonth>, counted: (YearMonth) -> List<CategoryMonth>): Fall? {
        val now = counted(month).associateBy { it.categoryId }
        val before = usualMonths.map { m -> counted(m).associateBy { it.categoryId } }
        val names = (before.flatMap { it.values } + now.values).associate { it.categoryId to it.name }
        return names.map { (id, name) ->
            Fall(name, medianCents(before.map { it[id]?.totalCents ?: 0 }) - (now[id]?.totalCents ?: 0))
        }.filter { it.cents > 0 }.sortedWith(compareByDescending<Fall> { it.cents }.thenBy { it.name }).firstOrNull()
    }

    /** The months a usual month is the middle of, oldest first, and the [middleCount] of expenses they are measured against. */
    internal data class UsualMonths(val middleCount: Double, val months: List<YearMonth>)

    /**
     * The months before [month] that a usual month is the middle of: of the [LOOKBACK_MONTHS] before it, those with at
     * least half the middle [count] of expenses of the ones with any, so that a month logged only in part, such as the
     * first, doesn't count; the last [USUAL_MONTHS] of them. Null when none of the months before has an expense.
     */
    internal fun usualMonths(month: YearMonth, count: (YearMonth) -> Int): UsualMonths? {
        val prior = (LOOKBACK_MONTHS downTo 1).map { month.minus(it, DateTimeUnit.MONTH) }
        val logged = prior.map(count).filter { it > 0 }
        if (logged.isEmpty()) return null
        val middle = median(logged.map { it.toDouble() })
        return UsualMonths(middle, prior.filter { count(it).let { n -> n > 0 && n >= middle / 2 } }.takeLast(USUAL_MONTHS))
    }

    private fun median(values: List<Double>): Double {
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    /** The middle of [values], or the mean of the two middle ones. */
    internal fun medianCents(values: List<Long>): Long {
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }
}

private const val RENT_GUESSED = "guessed"
private const val RENT_NONE = "none"

/** Which expense category holds the rent that the recap leaves out. */
sealed interface RentChoice {
    /** Never picked: [rentCategory] guesses it. */
    data object Guessed : RentChoice
    /** "None" picked: rent counts like any expense. */
    data object NoRent : RentChoice
    data class Picked(val categoryId: Long) : RentChoice

    /**
     * This choice as a backup's Settings sheet keeps it: "guessed", "none", or the picked category's name, since ids
     * differ on another phone. A picked category that is gone is "guessed", as [rentCategory] reads it. [decode] reads it back.
     */
    fun encode(categories: List<Category>): String = when (this) {
        Guessed -> RENT_GUESSED
        NoRent -> RENT_NONE
        is Picked -> categories.firstOrNull { it.id == categoryId && it.kind == CategoryKind.EXPENSE }?.name ?: RENT_GUESSED
    }

    companion object {
        /** The choice [text] names among [categories], as [encode] writes it; null for a category that isn't one of their expenses. */
        fun decode(text: String, categories: List<Category>): RentChoice? = when (val t = text.trim()) {
            RENT_GUESSED -> Guessed
            RENT_NONE -> NoRent
            else -> categories.firstOrNull { it.kind == CategoryKind.EXPENSE && it.name.equals(t, ignoreCase = true) }?.let { Picked(it.id) }
        }
    }
}

/** The rent category that [choice] names among [categories]: the picked one, or a guess when none was picked or the picked one is gone. */
fun rentCategory(choice: RentChoice, categories: List<Category>): Category? {
    val expenses = categories.filter { it.kind == CategoryKind.EXPENSE }.sortedBy { it.id }
    return when (choice) {
        RentChoice.NoRent -> null
        is RentChoice.Picked -> expenses.firstOrNull { it.id == choice.categoryId } ?: guessRent(expenses)
        RentChoice.Guessed -> guessRent(expenses)
    }
}

/** The category of losses on sales, the one a sale at a loss records into, which the recap leaves out: not spending. */
fun lossCategory(categories: List<Category>): Category? = categories.firstOrNull { it.trade == TradeRole.LOSSES }

/**
 * Among [expenses], by id, the first with a word starting like rent or a mortgage, else like home, else with the home
 * icon. A word must start so: "Parenti" holds "rent" but isn't rent.
 */
private fun guessRent(expenses: List<Category>): Category? {
    fun startsAWord(c: Category, starts: List<String>) =
        c.name.lowercase().map { if (it.isLetter()) it else ' ' }.joinToString("").split(' ')
            .any { word -> starts.any { word.startsWith(it) } }
    return expenses.firstOrNull { startsAWord(it, RENT_WORDS) }
        ?: expenses.firstOrNull { startsAWord(it, HOME_WORDS) }
        ?: expenses.firstOrNull { it.icon == "home" }
}

private val RENT_WORDS = listOf("affitt", "rent", "mutuo", "mortgage")
private val HOME_WORDS = listOf("casa", "home", "housing", "alloggi")
