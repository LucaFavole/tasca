package app.tasca

import app.tasca.domain.CategoryGuesser
import app.tasca.domain.PastExpense
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Learning one expense at a time, with edits and deletes, ends where building from the final expenses at once does. */
class CategoryGuessIncrementalTest {
    private val start = LocalDate(2024, 1, 1)
    private val notes = listOf("Esselunga", "benzina IP", "aperitivo con Marco", "caffè", "bus", "cena con Giulia", "", "spesa")

    /** A made-up expense whose note usually tells its category, as a person's habits do, with one in ten off. */
    private fun expense(r: Random, id: Long, days: Int = 1_200): PastExpense {
        val n = r.nextInt(notes.size)
        val category = if (r.nextInt(10) == 0) 1L + r.nextInt(5) else 1L + n % 5
        return PastExpense(notes[n], 100L + r.nextInt(8_000), start.plus(r.nextInt(days), DateTimeUnit.DAY), category, id)
    }

    /** Naive Bayes equals a rebuild exactly; the softmax, which steps back to forget, chooses the same almost always. */
    private fun assertSame(a: CategoryGuesser, b: CategoryGuesser, r: Random) {
        var agree = 0
        repeat(40) {
            val q = expense(r, 0)
            val query = q.note + if (it % 3 == 0) " via Roma" else ""
            if (b.guess(query, q.amountCents, q.date).ranked.firstOrNull() == a.guess(query, q.amountCents, q.date).ranked.firstOrNull()) agree++
            val sa = a.scores(query, q.amountCents, q.date)
            val sb = b.scores(query, q.amountCents, q.date)
            assertEquals(sb.keys, sa.keys)
            for (c in sa.keys) {
                val x = sa.getValue(c); val y = sb.getValue(c)
                assertTrue(abs(x - y) <= 1e-6 * maxOf(1.0, abs(y)), "$query, category $c: $x vs $y")
            }
        }
        assertTrue(agree >= 36, "first choices agreeing with a rebuild: $agree of 40")
    }

    @Test fun addsEditsAndDeletesMatchARebuild() = replay(days = 1_200)

    /** Twenty years: weights are rescaled while expenses come and go, and old ones share features with new ones. */
    @Test fun addsEditsAndDeletesOverDecadesMatchARebuild() = replay(days = 365 * 20)

    private fun replay(days: Int) {
        val r = Random(11)
        val live = LinkedHashMap<Long, PastExpense>()
        val guesser = CategoryGuesser()
        var nextId = 1L
        repeat(600) { step ->
            when {
                live.isEmpty() || step % 5 < 3 -> expense(r, nextId++, days).also { live[it.id] = it; guesser.add(it) }
                step % 5 == 3 -> {
                    val old = live.values.elementAt(r.nextInt(live.size))
                    val new = expense(r, old.id, days)
                    guesser.remove(old); guesser.add(new); live[old.id] = new
                }
                else -> live.remove(live.keys.elementAt(r.nextInt(live.size)))!!.also { guesser.remove(it) }
            }
        }
        val rebuilt = CategoryGuesser(live.values.sortedWith(compareBy({ it.date }, { it.id })))
        assertSame(guesser, rebuilt, Random(3))
    }

    /** One step back is not an exact inverse, but it leaves the choice where it was. */
    @Test fun forgettingAnExpenseUndoesWhatLearningItDid() {
        val r = Random(2)
        val all = (1L..60L).map { expense(r, it) }
        val g = CategoryGuesser(all)
        val q = "aperitivo con Marco"
        val before = g.probabilities(q, 2_000, start)
        val extra = PastExpense(q, 2_000, start, 5, 999)
        g.add(extra)
        g.remove(extra)
        val after = g.probabilities(q, 2_000, start)
        assertEquals(before.maxBy { it.value }.key, after.maxBy { it.value }.key)
    }

    @Test fun removingEverythingForgetsEverything() {
        val r = Random(5)
        val all = (1L..80L).map { expense(r, it) }
        val guesser = CategoryGuesser(all)
        all.shuffled(r).forEach { guesser.remove(it) }
        assertEquals(emptyList(), guesser.guess("Esselunga", 3_000, start).ranked)
    }

    @Test fun yearsOfHistoryAddedOutOfOrderStayExact() {
        val r = Random(9)
        val all = (1L..300L).map { i ->
            PastExpense(notes[r.nextInt(notes.size)], 1_000, start.plus(r.nextInt(365 * 30), DateTimeUnit.DAY), 1L + r.nextInt(3), i)
        }
        val incremental = CategoryGuesser().also { g -> all.forEach { g.add(it) } }
        assertSame(incremental, CategoryGuesser(all.sortedWith(compareBy({ it.date }, { it.id }))), Random(4))
    }
}
