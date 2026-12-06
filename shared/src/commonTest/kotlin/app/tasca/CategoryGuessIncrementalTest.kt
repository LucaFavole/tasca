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

    private fun expense(r: Random, id: Long, days: Int = 1_200) = PastExpense(
        notes[r.nextInt(notes.size)], 100L + r.nextInt(8_000), start.plus(r.nextInt(days), DateTimeUnit.DAY),
        1L + r.nextInt(5), id,
    )

    private fun assertSame(a: CategoryGuesser, b: CategoryGuesser, r: Random) {
        repeat(40) {
            val q = expense(r, 0)
            val query = q.note + if (it % 3 == 0) " via Roma" else ""
            assertEquals(b.guess(query, q.amountCents, q.date), a.guess(query, q.amountCents, q.date), query)
            val sa = a.scores(query, q.amountCents, q.date)
            val sb = b.scores(query, q.amountCents, q.date)
            assertEquals(sb.keys, sa.keys)
            val pa = a.probabilities(query, q.amountCents, q.date)
            val pb = b.probabilities(query, q.amountCents, q.date)
            for (c in pb.keys) assertTrue(abs(pa.getValue(c) - pb.getValue(c)) <= 1e-9, "$query, category $c")
            for (c in sa.keys) {
                val x = sa.getValue(c); val y = sb.getValue(c)
                assertTrue(abs(x - y) <= 1e-6 * maxOf(1.0, abs(y)), "$query, category $c: $x vs $y")
            }
        }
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
        assertTrue(guesser.needsRefit)
        // Guesses keep working on the old softmax weights while a refit is pending.
        assertTrue(guesser.guess("Esselunga", 3_000, start).ranked.isNotEmpty())
        refit(guesser)
        assertSame(guesser, rebuilt, Random(3))
    }

    @Test fun aRefitIsDroppedWhenTheGuesserChangedMeanwhile() {
        val r = Random(2)
        val all = (1L..60L).map { expense(r, it) }
        val g = CategoryGuesser(all)
        g.remove(all[0])
        val input = g.refitInput()
        val trained = CategoryGuesser.trainSoftmax(input)
        g.remove(all[1])
        g.refitted(input, trained)
        assertTrue(g.needsRefit)
        refit(g)
        assertSame(g, CategoryGuesser(all.drop(2).sortedWith(compareBy({ it.date }, { it.id }))), Random(6))
    }

    private fun refit(g: CategoryGuesser) {
        val input = g.refitInput()
        g.refitted(input, CategoryGuesser.trainSoftmax(input))
        assertEquals(false, g.needsRefit)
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
        // The softmax learns in the order it is given; a refit trains it in date order, as a fresh build does.
        refit(incremental)
        assertSame(incremental, CategoryGuesser(all.sortedWith(compareBy({ it.date }, { it.id }))), Random(4))
    }
}
