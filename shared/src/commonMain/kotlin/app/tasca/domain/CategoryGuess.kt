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
 * Up to three categories, most likely first, and [pick], the one safe to choose without asking: before
 * [CategoryGuesser.MIN_HISTORY] expenses, when the same note went to it at least [CategoryGuesser.PICK_SHARE] of the
 * time; after, when the guesser is at least [CategoryGuesser.PICK_CONFIDENCE] sure.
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

    /** Every expense learned, counted, so the softmax can be trained again from them after an edit or a delete. */
    private val learnedExpenses = HashMap<PastExpense, Int>()
    private var softmax = Softmax()

    /** Changes since the softmax last matched the expenses exactly; [refitted] clears it. */
    private var changesSinceFit = 0

    /** Whether an edit or delete left the softmax knowing an expense that is gone: [trainSoftmax] then [refitted]. */
    var needsRefit = false
        private set
    private var cachedByUse: List<Long>? = null

    /** Whether there is enough history for naive Bayes, which before [MIN_HISTORY] expenses guesses worse than nothing. */
    val learned: Boolean get() = size >= MIN_HISTORY

    init {
        if (history.isNotEmpty()) timed("build ${history.size}") { for (e in history) addUntimed(e) }
    }

    /** Learns [e]. */
    fun add(e: PastExpense) = timed("add") { addUntimed(e) }

    private fun addUntimed(e: PastExpense) {
        learn(e, +1)
        learnedExpenses.bump(e, 1)
        softmax.learn(features(e.note, e.amountCents, e.date), e.categoryId)
        changesSinceFit++
    }

    /**
     * Forgets [e], which must equal an expense added before. Naive Bayes forgets it at once; the softmax cannot
     * unlearn a step, so it keeps its weights until [refitted] hands it ones trained without [e].
     */
    fun remove(e: PastExpense) = timed("remove") {
        learn(e, -1)
        learnedExpenses.bump(e, -1)
        if (learnedExpenses[e] == 0) learnedExpenses.remove(e)
        changesSinceFit++
        needsRefit = true
    }

    /** What [trainSoftmax] needs, taken on the thread that changes this guesser. */
    fun refitInput(): RefitInput = RefitInput(
        learnedExpenses.flatMap { (e, n) -> List(n) { e } }.sortedWith(compareBy({ it.date }, { it.id })), changesSinceFit,
    )

    /** Hands over weights trained from [input]; any change since then keeps [needsRefit] set for another round. */
    fun refitted(input: RefitInput, trained: TrainedSoftmax) {
        if (input.changes != changesSinceFit) return
        softmax = trained.model
        changesSinceFit = 0
        needsRefit = false
    }

    /** The expenses to train on, oldest first, and how many changes the guesser had seen. */
    class RefitInput internal constructor(internal val expenses: List<PastExpense>, internal val changes: Int)

    /** Softmax weights trained off the guesser's thread. */
    class TrainedSoftmax internal constructor(internal val model: Softmax)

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
    ): CategoryGuess = timed("guess") { guessUntimed(note, amountCents, date, allowed, limit) }

    private fun guessUntimed(note: String, amountCents: Long, date: LocalDate, allowed: Set<Long>?, limit: Int): CategoryGuess {
        fun ok(c: Long) = allowed == null || c in allowed
        val remembered = memory[noteKey(note)]?.let { byCat ->
            val total = byCat.values.sumOf { it.size }
            val latest = compareBy<Pair<Long, Long>>({ it.first }, { it.second })
            byCat.entries.filter { ok(it.key) }
                .maxWithOrNull(compareBy<Map.Entry<Long, MutableList<Pair<Long, Long>>>> { it.value.size }
                    .thenComparator { a, b -> latest.compare(a.value.maxWith(latest), b.value.maxWith(latest)) })
                ?.let { it.key to it.value.size.toDouble() / total }
        }
        if (!learned) {
            val ranked = (listOfNotNull(remembered?.first) + byUse).distinct().filter(::ok).take(limit)
            return CategoryGuess(ranked, remembered?.takeIf { it.second >= PICK_SHARE }?.first)
        }
        val p = probabilities(note, amountCents, date).filterKeys(::ok)
        val byModel = p.entries.sortedWith(compareBy({ -it.value }, { it.key })).map { it.key }
        val ranked = (listOfNotNull(remembered?.first) + byModel + byUse).distinct().filter(::ok).take(limit)
        // A note with no words leaves only the amount and the weekday, never enough to choose without asking.
        val pick = if (noteKey(note).isEmpty()) null else best(note, p, ::ok)?.takeIf { it.second >= PICK_CONFIDENCE }?.first
        return CategoryGuess(ranked, pick)
    }

    /** The likeliest category and how sure the guesser is of it, for tests measuring when to pick. */
    internal fun best(note: String, amountCents: Long, date: LocalDate): Pair<Long, Double>? =
        if (learned) best(note, probabilities(note, amountCents, date)) { true } else null

    /** The model's probability, leaning on how often this very note went to each category. */
    private fun best(note: String, p: Map<Long, Double>, ok: (Long) -> Boolean): Pair<Long, Double>? {
        val shares = memory[noteKey(note)]?.let { byCat ->
            val total = byCat.values.sumOf { it.size }.toDouble()
            byCat.mapValues { it.value.size / total }
        }
        val confidence = if (shares == null) p else (p.keys + shares.keys).filter(ok)
            .associateWith { c -> MODEL_SHARE * (p[c] ?: 0.0) + (1 - MODEL_SHARE) * (shares[c] ?: 0.0) }
        return confidence.entries.maxWithOrNull(compareBy({ it.value }, { -it.key }))?.let { it.key to it.value }
    }

    /** Naive Bayes' and the softmax's probabilities, averaged, for the categories the history used. */
    internal fun probabilities(note: String, amountCents: Long, date: LocalDate): Map<Long, Double> {
        val feats = features(note, amountCents, date)
        val nb = normalised(scores(feats, date))
        val sm = softmax.probabilities(feats, nb.keys)
        return nb.mapValues { (c, v) -> (v + (sm[c] ?: 0.0)) / 2 }
    }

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
        /**
         * Receives how long a guess, an add, a remove or a refit took, in nanoseconds; null, the default, costs
         * nothing. The Android app sets it only when `log.tag.TascaGuess` is set to DEBUG.
         */
        var timing: ((what: String, nanos: Long) -> Unit)? = null

        internal inline fun <T> timed(what: String, block: () -> T): T {
            val t = timing ?: return block()
            val start = kotlin.time.TimeSource.Monotonic.markNow()
            return block().also { t(what, start.elapsedNow().inWholeNanoseconds) }
        }

        /** Trains softmax weights from [input] alone, as a guesser built from those expenses would have them. */
        fun trainSoftmax(input: RefitInput): TrainedSoftmax = timed("refit") {
            TrainedSoftmax(Softmax().apply {
                for (e in input.expenses) learn(features(e.note, e.amountCents, e.date), e.categoryId)
            })
        }

        const val MIN_HISTORY = 30
        const val PICK_SHARE = 0.7
        /** How sure a guess must be to be picked without asking. */
        const val PICK_CONFIDENCE = 0.8
        /** In that confidence, the model's weight against the note's own history. */
        private const val MODEL_SHARE = 0.3
        private const val ALPHA = 0.1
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

/** Log probabilities, up to a constant, turned into probabilities. */
private fun normalised(scores: List<Pair<Long, Double>>): Map<Long, Double> {
    if (scores.isEmpty()) return emptyMap()
    val top = scores.maxOf { it.second }
    val e = scores.associate { (c, s) -> c to kotlin.math.exp(s - top) }
    val sum = e.values.sum()
    return e.mapValues { it.value / sum }
}

/**
 * Softmax regression over the guesser's features, learning one stochastic gradient step per expense. It cannot
 * forget an expense, so after an edit or a delete the guesser trains a new one in the background.
 */
internal class Softmax {
    private val weights = HashMap<String, HashMap<Long, Double>>()
    private val bias = HashMap<Long, Double>()

    fun probabilities(feats: List<Pair<String, Double>>, categories: Collection<Long>): Map<Long, Double> {
        if (categories.isEmpty()) return emptyMap()
        val z = categories.associateWith { c ->
            var s = bias[c] ?: 0.0
            for ((f, v) in feats) s += v * (weights[f]?.get(c) ?: 0.0)
            s
        }
        val top = z.values.max()
        val e = z.mapValues { kotlin.math.exp(it.value - top) }
        val sum = e.values.sum()
        return e.mapValues { it.value / sum }
    }

    fun learn(feats: List<Pair<String, Double>>, y: Long) {
        bias.getOrPut(y) { 0.0 }
        val p = probabilities(feats, bias.keys)
        for ((c, pc) in p) {
            val g = pc - if (c == y) 1.0 else 0.0
            for ((f, v) in feats) {
                val row = weights.getOrPut(f) { HashMap() }
                val w = row[c] ?: 0.0
                row[c] = w - LEARNING_RATE * (v * g + L2 * w)
            }
            bias[c] = bias.getValue(c) - LEARNING_RATE * g
        }
    }

    private companion object {
        const val LEARNING_RATE = 0.5
        const val L2 = 1e-4
    }
}
