package app.tasca.domain

import kotlinx.datetime.LocalDate
import kotlin.math.ln
import kotlin.math.pow

/** An expense already saved, as the guesser learns from it. Pass them in a fixed order (date, then id). */
data class PastExpense(val note: String, val amountCents: Long, val date: LocalDate, val categoryId: Long)

/**
 * Up to three categories, most likely first, and [pick], the one safe to choose without asking:
 * set only when the same note went to that category at least [PICK_SHARE] of the time.
 */
data class CategoryGuess(val ranked: List<Long>, val pick: Long?)
// ranked holds only categories the history used, so a new user gets fewer than three: fill the rest from defaults.

/**
 * Guesses an expense's category from the user's own history, rebuilt in memory and stored nowhere.
 *
 * - Note memory: a note seen before ranks first with the category it went to most often (ties: the latest).
 * - Naive Bayes over the note's words, their character 3-grams, the amount's size and the weekday, each example
 *   weighted by recency, once there are [MIN_HISTORY] expenses: before that it guesses worse than nothing.
 * - Then the categories by use.
 *
 * Measured on a real history, the memory's pick is right about 90 % of the time; naive Bayes' first choice is
 * not reliable enough to pick on its own, so it only orders the suggestions.
 */
class CategoryGuesser(history: List<PastExpense>) {
    private val newest = history.maxOfOrNull { it.date.toEpochDays() } ?: 0L

    /** For each note, each category's count and the position of its latest use, so ties never depend on map order. */
    private val memory = HashMap<String, HashMap<Long, IntArray>>()
    private val uses = HashMap<Long, Int>()
    private val prior = HashMap<Long, Double>()
    private val counts = HashMap<Long, HashMap<String, Double>>()
    private val totals = HashMap<Long, Double>()
    private val vocabulary = HashSet<String>()
    private val size = history.size

    /** Whether there is enough history for naive Bayes, which before [MIN_HISTORY] expenses guesses worse than nothing. */
    val learned: Boolean get() = size >= MIN_HISTORY

    init {
        for ((i, e) in history.sortedBy { it.date }.withIndex()) {
            val key = noteKey(e.note)
            if (key.isNotEmpty()) {
                val seen = memory.getOrPut(key) { HashMap() }.getOrPut(e.categoryId) { IntArray(2) }
                seen[0]++
                seen[1] = i
            }
            uses.bump(e.categoryId, 1)
            val w = growth(e.date)
            prior.add(e.categoryId, w)
            val byFeature = counts.getOrPut(e.categoryId) { HashMap() }
            for ((f, v) in features(e.note, e.amountCents, e.date)) {
                byFeature.add(f, w * v)
                totals.add(e.categoryId, w * v)
                vocabulary += f
            }
        }
    }

    private val byUse by lazy { uses.entries.sortedWith(compareBy({ -it.value }, { it.key })).map { it.key } }

    /** The best [limit] categories for this expense among [allowed] (all of them when null). */
    fun guess(
        note: String, amountCents: Long, date: LocalDate, allowed: Set<Long>? = null, limit: Int = 3,
    ): CategoryGuess {
        fun ok(c: Long) = allowed == null || c in allowed
        val remembered = memory[noteKey(note)]?.let { byCat ->
            val total = byCat.values.sumOf { it[0] }
            byCat.entries.filter { ok(it.key) }
                .maxWithOrNull(compareBy({ it.value[0] }, { it.value[1] }))
                ?.let { it.key to it.value[0].toDouble() / total }
        }
        val bayes = if (learned) bayes(features(note, amountCents, date), date) else emptyList()
        val ranked = (listOfNotNull(remembered?.first) + bayes + byUse).distinct().filter(::ok).take(limit)
        val pick = remembered?.takeIf { it.second >= PICK_SHARE }?.first
        return CategoryGuess(ranked, pick)
    }

    /** Categories by naive Bayes posterior, best first. */
    private fun bayes(feats: List<Pair<String, Double>>, date: LocalDate): List<Long> {
        val scale = growth(date)
        val n = prior.values.sum() / scale
        val v = vocabulary.size + 1
        return prior.keys.map { c ->
            val total = (totals[c] ?: 0.0) / scale
            val byFeature = counts[c].orEmpty()
            var s = ln(prior.getValue(c) / scale / n)
            for ((f, w) in feats) s += w * ln(((byFeature[f] ?: 0.0) / scale + ALPHA) / (total + ALPHA * v))
            c to s
        }.sortedWith(compareBy({ -it.second }, { it.first })).map { it.first }
    }

    /**
     * An expense's weight, halving every half-life back from the newest one; [bayes] rescales to the query's date.
     * Clamped, so a mistyped year can neither overflow nor wipe out the rest.
     */
    private fun growth(date: LocalDate) =
        2.0.pow(((date.toEpochDays() - newest) / HALF_LIFE_DAYS).coerceIn(-1000.0, 20.0))

    companion object {
        const val MIN_HISTORY = 30
        const val PICK_SHARE = 0.7
        private const val ALPHA = 0.3
        private const val HALF_LIFE_DAYS = 180.0

        private val STOP = (
            "a ad al allo alla ai agli alle da dal dallo dalla dai dagli dalle di del dello della dei degli delle " +
                "in nel nello nella nei negli nelle con su sul sulla per tra fra il lo la i gli le l un uno una e ed " +
                "o ho euro eur"
            ).split(' ').toSet()

        private val WORD = Regex("[a-z]+")

        private fun words(note: String) =
            WORD.findAll(note.searchKey()).map { it.value }.filter { it.length > 1 && it !in STOP }.toList()

        /** The note as memory compares it: lowercase, no accents, numbers or little words. */
        fun noteKey(note: String) = words(note).joinToString(" ")

        private val AMOUNT_EDGES = longArrayOf(200, 500, 1_000, 2_000, 5_000, 10_000, 50_000)

        private fun features(note: String, amountCents: Long, date: LocalDate): List<Pair<String, Double>> = buildList {
            val ws = words(note)
            if (ws.isNotEmpty()) add("N:" + ws.joinToString(" ") to 1.0)
            for (w in ws) {
                add("W:$w" to 1.0)
                val g = "^$w$"
                val grams = (0..g.length - 3).map { g.substring(it, it + 3) }
                for (t in grams) add("G:$t" to 1.0 / grams.size)
            }
            add("A:${AMOUNT_EDGES.count { amountCents >= it }}" to 0.7)
            add("D:${date.dayOfWeek.ordinal}" to 0.3)
        }
    }
}

private fun <K> MutableMap<K, Int>.bump(k: K, v: Int) { this[k] = (this[k] ?: 0) + v }
private fun <K> MutableMap<K, Double>.add(k: K, v: Double) { this[k] = (this[k] ?: 0.0) + v }
