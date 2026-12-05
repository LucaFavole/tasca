package app.tasca

import app.tasca.domain.CategoryGuesser
import app.tasca.domain.PastExpense
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CategoryGuessTest {
    private val start = LocalDate(2025, 1, 1)
    private fun day(n: Int) = start.plus(n, DateTimeUnit.DAY)

    private val groceries = 1L
    private val fun_ = 2L
    private val transport = 3L
    private val coffee = 4L

    @Test fun noHistoryGuessesNothing() {
        assertEquals(emptyList(), CategoryGuesser(emptyList()).guess("spesa", 3000, start).ranked)
    }

    @Test fun aNoteSeenBeforeIsPickedWithItsCategory() {
        val g = CategoryGuesser(listOf(PastExpense("Bar Sport", 150, start, coffee))).guess("bar sport", 120, day(1))
        assertEquals(coffee, g.pick)
        assertEquals(coffee, g.ranked.first())
    }

    @Test fun aNoteSplitBetweenCategoriesRanksButIsNotPicked() {
        val history = listOf(
            PastExpense("Amazon", 2000, day(0), groceries),
            PastExpense("Amazon", 2000, day(1), fun_),
        )
        val g = CategoryGuesser(history).guess("amazon", 2000, day(2))
        assertNull(g.pick)
        assertEquals(fun_, g.ranked.first(), "on a tie the latest category comes first")
    }

    @Test fun aTieAmongCategoriesGoesToTheLatestOfThem() {
        val notes = listOf(groceries, fun_, groceries, fun_, transport)
        val history = notes.mapIndexed { i, c -> PastExpense("Amazon", 2000, day(i), c) }
        assertEquals(listOf(fun_, groceries, transport), CategoryGuesser(history).guess("amazon", 2000, day(9)).ranked)
    }

    @Test fun onlyAllowedCategoriesAreSuggested() {
        val history = listOf(PastExpense("spesa", 3000, day(0), groceries), PastExpense("bus", 200, day(1), transport))
        val g = CategoryGuesser(history).guess("spesa", 3000, day(2), allowed = setOf(transport))
        assertEquals(listOf(transport), g.ranked)
        assertNull(g.pick)
    }

    @Test fun aMistypedYearDoesNotBreakTheModel() {
        val history = (0 until 40).map { PastExpense(if (it % 2 == 0) "spesa" else "benzina", 3000, day(it), if (it % 2 == 0) groceries else transport) } +
            PastExpense("x", 100, LocalDate(1, 1, 1), fun_)
        assertEquals(transport, CategoryGuesser(history).guess("benzna", 3000, LocalDate(9999, 1, 1)).ranked.first())
    }

    @Test fun anEmptyNoteIsNeverPicked() {
        val history = (0 until 40).map { PastExpense("", 150, day(it), coffee) }
        val guesser = CategoryGuesser(history)
        for (note in listOf("", "12", "di")) {
            val g = guesser.guess(note, 150, day(41))
            assertNull(g.pick, note)
            assertEquals(coffee, g.ranked.first(), note)
        }
    }

    @Test fun naiveBayesStartsAtThirtyExpenses() {
        fun history(n: Int) = (0 until n).map { i ->
            if (i < n - 2) PastExpense("benzina", 5000, day(i), transport) else PastExpense("Esselunga", 4000, day(i), groceries)
        }
        assertEquals(transport, CategoryGuesser(history(CategoryGuesser.MIN_HISTORY - 1)).guess("eselunga", 4000, day(50)).ranked.first())
        assertEquals(groceries, CategoryGuesser(history(CategoryGuesser.MIN_HISTORY)).guess("eselunga", 4000, day(50)).ranked.first())
    }

    @Test fun aMisspeltNoteFindsItsCategoryOnceThereIsEnoughHistory() {
        val history = (0 until 40).map { i ->
            when (i % 3) {
                0 -> PastExpense("Esselunga", 4000, day(i), groceries)
                1 -> PastExpense("benzina IP", 5000, day(i), transport)
                else -> PastExpense("aperitivo", 1500, day(i), fun_)
            }
        }
        val g = CategoryGuesser(history).guess("eselunga", 3800, day(41))
        assertNull(g.pick, "a note never seen is never picked")
        assertEquals(groceries, g.ranked.first())
    }

    @Test fun belowTheMinimumHistoryOnlyMemoryAndUseRank() {
        val history = (0 until 5).map { PastExpense("benzina", 5000, day(it), transport) } +
            PastExpense("Esselunga", 4000, day(6), groceries)
        assertEquals(listOf(transport, groceries), CategoryGuesser(history).guess("eselunga", 4000, day(7)).ranked)
    }

    @Test fun aRecentHabitOutranksAnOldOne() {
        val history = (0 until 20).map { PastExpense("pranzo ufficio", 1000, day(it), fun_) } +
            (0 until 20).map { PastExpense("pranzo ufficio", 1000, day(600 + it), groceries) }
        assertEquals(groceries, CategoryGuesser(history).guess("ufficio, pranzo", 1000, day(640)).ranked.first())
    }

    @Test fun replayingAFakeHistoryBeatsNoteMemoryAndPicksPrecisely() {
        val history = fakeHistory(Random(7), 600)
        var memoryRight = 0
        var guessRight = 0
        var top3 = 0
        var picked = 0
        var pickedRight = 0
        for (i in history.indices) {
            val seen = history.subList(0, i)
            val e = history[i]
            val g = CategoryGuesser(seen).guess(e.note, e.amountCents, e.date)
            val key = CategoryGuesser.noteKey(e.note)
            if (seen.lastOrNull { CategoryGuesser.noteKey(it.note) == key && key.isNotEmpty() }?.categoryId == e.categoryId) memoryRight++
            if (g.ranked.firstOrNull() == e.categoryId) guessRight++
            if (e.categoryId in g.ranked) top3++
            if (g.pick != null) { picked++; if (g.pick == e.categoryId) pickedRight++ }
        }
        val n = history.size.toDouble()
        assertTrue(guessRight / n >= memoryRight / n + 0.05, "top-1 ${guessRight / n} vs memory ${memoryRight / n}")
        assertTrue(top3 / n >= 0.85, "top-3 ${top3 / n}")
        assertTrue(picked / n >= 0.5 && pickedRight.toDouble() / picked >= 0.9, "pick $picked, right $pickedRight")
    }

    /** Made-up Italian expenses: habits, friends, typos and empty notes. */
    private fun fakeHistory(r: Random, n: Int): List<PastExpense> {
        val notes = mapOf(
            groceries to listOf("Esselunga", "spesa", "Lidl", "Conad", "frutta e verdura", "forno", ""),
            fun_ to listOf("aperitivo con {f}", "birre con {f}", "pizza con {f}", "cinema", "spritz", "sushi", ""),
            transport to listOf("benzina IP", "benzina", "bus", "biglietto metro", "treno", "parcheggio", ""),
            coffee to listOf("caffè", "colazione", "cappuccino", "bar sotto ufficio", "brioche", ""),
        )
        val medians = mapOf(groceries to 3500, fun_ to 2000, transport to 2500, coffee to 180)
        val friends = listOf("Marco", "Giulia", "Sara", "Fede", "Chiara")
        return (0 until n).map { r.nextInt(730) }.sorted().map { d ->
            val c = listOf(groceries, groceries, fun_, fun_, transport, coffee, coffee)[r.nextInt(7)]
            val options = notes.getValue(c)
            var note = options[minOf(r.nextInt(options.size), r.nextInt(options.size))].replace("{f}", friends[r.nextInt(friends.size)])
            if (note.length > 5 && r.nextInt(12) == 0) note = note.removeRange(2, 3)
            val cents = (medians.getValue(c) * (0.5 + r.nextDouble())).toLong()
            PastExpense(note, cents, day(d), c)
        }
    }
}
