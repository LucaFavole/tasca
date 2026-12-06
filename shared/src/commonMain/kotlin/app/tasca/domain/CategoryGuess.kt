package app.tasca.domain

import kotlinx.datetime.LocalDate
import kotlin.math.ln
import kotlin.math.pow

/**
 * An expense already saved, as the guesser learns from it. [id] breaks ties between expenses of the same day, so the
 * later one counts as the latest; it must be the same when the expense is later removed.
 */
data class PastExpense(
    val note: String, val amountCents: Long, val date: LocalDate, val categoryId: Long, val id: Long = 0,
)

/**
 * Up to three categories, most likely first, and [pick], the one safe to choose without asking:
 * set only when the same note went to that category at least [PICK_SHARE] of the time.
 */
data class CategoryGuess(val ranked: List<Long>, val pick: Long?)
// ranked holds only categories the history used, so a new user gets fewer than three: fill the rest from defaults.

/**
 * Guesses an expense's category from the user's own history, kept in memory and stored nowhere.
 *
 * - Note memory: a note seen before ranks first with the category it went to most often (ties: the latest).
 * - Naive Bayes over the note's words, their character 3-grams, the amount's size and the weekday, each example
 *   weighted by recency, once there are [MIN_HISTORY] expenses: before that it guesses worse than nothing.
 * - Then the categories by use.
 *
 * It learns one expense at a time: [add], [remove], and an edit as both, each costing only that expense's features,
 * and it ends where a guesser built from the same expenses at once would. Recency is kept by making each newer
 * expense weigh more rather than older ones less, and every weight is rescaled when the newest date moves far.
 *
 * Measured on a real history, the memory's pick is right about 90 % of the time; naive Bayes' first choice is
 * not reliable enough to pick on its own, so it only orders the suggestions.
 *
 * Not thread-safe: change and read it from one thread, or hand it over once built.
 */
class CategoryGuesser(history: List<PastExpense> = emptyList()) {
    /** The day weights are measured from: an expense on [anchor] weighs 1, one a half-life later 2. */
    private var anchor: Long? = null

    /** How many expenses fall on each day, so the newest survives removals. */
    private val days = HashMap<Long, Int>()
    private var newest = 0L

    /** For each note and category, the (day, id) of every use: their count, and the latest one for ties. */
    private val memory = HashMap<String, HashMap<Long, MutableList<Pair<Long, Long>>>>()
    private val uses = HashMap<Long, Int>()
    private val prior = HashMap<Long, Double>()
    private val counts = HashMap<Long, HashMap<String, Double>>()
    private val totals = HashMap<Long, Double>()

    /** For each category, how many of its expenses use each feature, so a feature leaves exactly when its last one does. */
    private val featureUsers = HashMap<Long, HashMap<String, Int>>()

    /** How many categories use each feature; the vocabulary is the features still used by one. */
    private val vocabulary = HashMap<String, Int>()
    private var size = 0
    private var cachedByUse: List<Long>? = null

    /** Whether there is enough history for naive Bayes, which before [MIN_HISTORY] expenses guesses worse than nothing. */
    val learned: Boolean get() = size >= MIN_HISTORY

    init {
        for (e in history) add(e)
    }

    /** Learns [e]. */
    fun add(e: PastExpense) = learn(e, +1)

    /** Forgets [e], which must equal an expense added before. */
    fun remove(e: PastExpense) = learn(e, -1)

    private fun learn(e: PastExpense, sign: Int) {
        val day = e.date.toEpochDays()
        if (sign > 0) {
            days.bump(day, 1)
            if (size == 0 || day > newest) newest = day
        } else {
            days.bump(day, -1)
            if (days[day] == 0) days.remove(day)
            if (day == newest) newest = days.keys.maxOrNull() ?: 0L
        }
        size += sign
        cachedByUse = null
        if (anchor == null) anchor = newest
        // Keep weights near 1 around the newest day, so sums neither overflow nor lose precision.
        if (kotlin.math.abs(newest - anchor!!) / HALF_LIFE_DAYS > RESCALE_AFTER) rescale(newest)

        val key = noteKey(e.note)
        if (key.isNotEmpty()) {
            val byCat = memory.getOrPut(key) { HashMap() }
            val seen = byCat.getOrPut(e.categoryId) { mutableListOf() }
            if (sign > 0) seen += day to e.id else seen.remove(day to e.id)
            if (seen.isEmpty()) byCat.remove(e.categoryId)
            if (byCat.isEmpty()) memory.remove(key)
        }
        uses.bump(e.categoryId, sign)
        if (uses[e.categoryId] == 0) uses.remove(e.categoryId)

        val w = sign * weight(day)
        prior.add(e.categoryId, w)
        val byFeature = counts.getOrPut(e.categoryId) { HashMap() }
        val users = featureUsers.getOrPut(e.categoryId) { HashMap() }
        for ((f, v) in features(e.note, e.amountCents, e.date)) {
            users.bump(f, sign)
            val left = users.getValue(f)
            if (left == 0) {
                // The last expense using it is gone: drop the sum rather than keep what rounding left of it.
                users.remove(f)
                byFeature.remove(f)
                vocabulary.bump(f, -1)
                if (vocabulary[f] == 0) vocabulary.remove(f)
            } else {
                if (left == 1 && sign > 0) vocabulary.bump(f, 1)
                byFeature.add(f, w * v)
            }
            totals.add(e.categoryId, w * v)
        }
        if (uses[e.categoryId] == null) {
            prior.remove(e.categoryId)
            totals.remove(e.categoryId)
            counts.remove(e.categoryId)
            featureUsers.remove(e.categoryId)
        }
    }

    private fun weight(day: Long) = 2.0.pow(((day - anchor!!) / HALF_LIFE_DAYS).coerceIn(-1000.0, 1000.0))

    /** Moves [anchor] to [day], scaling every weight so the model is unchanged. */
    private fun rescale(day: Long) {
        val k = 2.0.pow(((anchor!! - day) / HALF_LIFE_DAYS).coerceIn(-1000.0, 1000.0))
        for (c in prior.keys) prior[c] = prior.getValue(c) * k
        for (c in totals.keys) totals[c] = totals.getValue(c) * k
        for (m in counts.values) for (f in m.keys) m[f] = m.getValue(f) * k
        anchor = day
    }

    private val byUse: List<Long>
        get() = cachedByUse ?: uses.entries.sortedWith(compareBy({ -it.value }, { it.key })).map { it.key }.also { cachedByUse = it }

    /** The best [limit] categories for this expense among [allowed] (all of them when null). */
    fun guess(
        note: String, amountCents: Long, date: LocalDate, allowed: Set<Long>? = null, limit: Int = 3,
    ): CategoryGuess {
        fun ok(c: Long) = allowed == null || c in allowed
        val remembered = memory[noteKey(note)]?.let { byCat ->
            val total = byCat.values.sumOf { it.size }
            val latest = compareBy<Pair<Long, Long>>({ it.first }, { it.second })
            byCat.entries.filter { ok(it.key) }
                .maxWithOrNull(compareBy<Map.Entry<Long, MutableList<Pair<Long, Long>>>> { it.value.size }
                    .thenComparator { a, b -> latest.compare(a.value.maxWith(latest), b.value.maxWith(latest)) })
                ?.let { it.key to it.value.size.toDouble() / total }
        }
        val bayes = if (learned) bayes(features(note, amountCents, date), date) else emptyList()
        val ranked = (listOfNotNull(remembered?.first) + bayes + byUse).distinct().filter(::ok).take(limit)
        val pick = remembered?.takeIf { it.second >= PICK_SHARE }?.first
        return CategoryGuess(ranked, pick)
    }

    /** Categories by naive Bayes posterior, best first. */
    private fun bayes(feats: List<Pair<String, Double>>, date: LocalDate): List<Long> =
        scores(feats, date).sortedWith(compareBy({ -it.second }, { it.first })).map { it.first }

    /** Each category's log posterior, up to a constant; for tests comparing two guessers. */
    internal fun scores(note: String, amountCents: Long, date: LocalDate): Map<Long, Double> =
        scores(features(note, amountCents, date), date).toMap()

    private fun scores(feats: List<Pair<String, Double>>, date: LocalDate): List<Pair<Long, Double>> {
        val scale = growth(date)
        val n = prior.values.sum() / scale
        val v = vocabulary.size + 1
        return prior.keys.map { c ->
            val total = (totals[c] ?: 0.0) / scale
            val byFeature = counts[c].orEmpty()
            var s = ln(prior.getValue(c) / scale / n)
            for ((f, w) in feats) s += w * ln(((byFeature[f] ?: 0.0) / scale + ALPHA) / (total + ALPHA * v))
            c to s
        }
    }

    /**
     * What turns the stored weights into weights halving every half-life back from the query's date. Clamped, so a
     * mistyped year can neither overflow nor wipe out the rest.
     */
    private fun growth(date: LocalDate) =
        weight(newest) * 2.0.pow(((date.toEpochDays() - newest) / HALF_LIFE_DAYS).coerceIn(-1000.0, 20.0))

    companion object {
        const val MIN_HISTORY = 30
        const val PICK_SHARE = 0.7
        private const val ALPHA = 0.3
        private const val HALF_LIFE_DAYS = 180.0
        /** How many half-lives the newest day may drift from the anchor before every weight is rescaled. */
        private const val RESCALE_AFTER = 30.0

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

/** A guesser and how many changes it has learned: a new value after each, so a screen guesses again. */
data class LearnedGuesser(val guesser: CategoryGuesser, val version: Int)
