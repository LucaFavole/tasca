package app.tasca.domain

import kotlinx.datetime.LocalDate
import kotlin.math.ln
import kotlin.math.pow

/** An expense already saved, as the guesser learns from it. */
data class PastExpense(val note: String, val amountCents: Long, val date: LocalDate, val categoryId: Long)

/**
 * Up to three categories, most likely first, and [pick], the one safe to choose without asking:
 * set only when the same note went to that category at least [PICK_SHARE] of the time.
 */
data class CategoryGuess(val ranked: List<Long>, val pick: Long?)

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
    private val origin = history.minOfOrNull { it.date.toEpochDays() } ?: 0L
    private val memory = HashMap<String, MutableMap<Long, Int>>()
    private val lastFor = HashMap<String, Long>()
    private val uses = HashMap<Long, Int>()
    private val prior = HashMap<Long, Double>()
    private val counts = HashMap<Long, HashMap<String, Double>>()
    private val totals = HashMap<Long, Double>()
    private val vocabulary = HashSet<String>()
    private val size = history.size

    init {
        for (e in history.sortedBy { it.date }) {
            val key = noteKey(e.note)
            if (key.isNotEmpty()) {
                memory.getOrPut(key) { HashMap() }.bump(e.categoryId, 1)
                lastFor[key] = e.categoryId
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

    fun guess(note: String, amountCents: Long, date: LocalDate): CategoryGuess {
        val key = noteKey(note)
        val remembered = memory[key]?.let { byCat ->
            val total = byCat.values.sum()
            val best = byCat.entries.maxWith(compareBy<Map.Entry<Long, Int>>({ it.value }, { it.key == lastFor[key] }))
            best.key to best.value.toDouble() / total
        }
        val bayes = if (size >= MIN_HISTORY) bayes(features(note, amountCents, date), date) else emptyList()
        val byUse = uses.entries.sortedWith(compareBy({ -it.value }, { it.key })).map { it.key }
        val ranked = (listOfNotNull(remembered?.first) + bayes + byUse).distinct().take(3)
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

    /** Weights grow by 2 every half-life instead of old ones decaying, so adding is one pass; [bayes] rescales. */
    private fun growth(date: LocalDate) = 2.0.pow((date.toEpochDays() - origin) / HALF_LIFE_DAYS)

    companion object {
        const val MIN_HISTORY = 30
        const val PICK_SHARE = 0.7
        private const val ALPHA = 0.1
        private const val HALF_LIFE_DAYS = 180.0

        private val STOP = (
            "a ad al allo alla ai agli alle da dal dallo dalla dai dagli dalle di del dello della dei degli delle " +
                "in nel nello nella nei negli nelle con su sul sulla per tra fra il lo la i gli le l un uno una e ed " +
                "o ho euro eur"
            ).split(' ').toSet()

        private fun words(note: String) =
            Regex("[a-z]+").findAll(note.searchKey()).map { it.value }.filter { it.length > 1 && it !in STOP }.toList()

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
