package app.tasca.domain

import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlin.math.roundToInt

/** What the month recap card says about a month that has ended. */
sealed interface Recap {
    /** The month the card is about. */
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

    /** At least [MonthRecap.THRESHOLD_PCT]% over a usual month. It carries no figure on purpose: the card shows none. */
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

    /** The first and last day of the rows [of] needs for [month]: the 12 months before it, and the month itself. */
    fun window(month: YearMonth): Pair<LocalDate, LocalDate> = month.minus(LOOKBACK_MONTHS, DateTimeUnit.MONTH).firstDay to month.lastDay

    /**
     * The recap of [month] from [rows], each category's expenses per month as `dao.categoryMonths` gives them over
     * [window]. Rows of [rent] and [losses] are left out. Null when there is nothing to recap: [month] has no counted
     * expense, or nothing was counted in the 12 months before it (the first month of use).
     */
    fun of(month: YearMonth, rows: List<CategoryMonth>, rent: Category?, losses: Category?): Recap? = judge(month, rows, rent, losses)?.recap

    /** [of], with the months the usual month was the middle of, which the recap's moves compare each category with. */
    fun judge(month: YearMonth, rows: List<CategoryMonth>, rent: Category?, losses: Category?): Judged? {
        val leftOut = setOfNotNull(rent?.id, losses?.id)
        val byMonth = rows.filter { it.categoryId !in leftOut }.groupBy { it.month }
        fun counted(m: YearMonth) = byMonth[m.toString()].orEmpty()
        fun count(m: YearMonth) = counted(m).sumOf { it.count }
        fun spent(m: YearMonth) = counted(m).sumOf { it.totalCents }

        val count = count(month)
        if (count == 0) return null
        // Oldest first.
        val prior = (LOOKBACK_MONTHS downTo 1).map { month.minus(it, DateTimeUnit.MONTH) }
        val logged = prior.map(::count).filter { it > 0 }
        if (logged.isEmpty()) return null

        val rentName = rent?.name
        val lossesName = losses?.name
        val byTotal = counted(month).sortedWith(compareByDescending<CategoryMonth> { it.totalCents }.thenBy { it.name }).map { it.name }
        val bar = median(logged.map { it.toDouble() })
        fun noVerdict(why: Recap.Why) = Judged(Recap.NoVerdict(month, byTotal.take(2), rentName, lossesName, why), emptyList())
        if (count < bar / 2) return noVerdict(Recap.Why.THIN_MONTH)

        val usualMonths = prior.filter { count(it).let { n -> n > 0 && n >= bar / 2 } }.takeLast(USUAL_MONTHS)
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

/** Which expense category holds the rent that the recap leaves out. */
sealed interface RentChoice {
    /** Never picked: [rentCategory] guesses it. */
    data object Guessed : RentChoice
    /** "None" picked: rent counts like any expense. */
    data object NoRent : RentChoice
    data class Picked(val categoryId: Long) : RentChoice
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
fun lossCategory(categories: List<Category>): Category? =
    categories.filter { it.kind == CategoryKind.EXPENSE && it.name.equals(Defaults.LOSSES, ignoreCase = true) }.minByOrNull { it.id }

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
