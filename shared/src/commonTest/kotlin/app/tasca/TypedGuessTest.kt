package app.tasca

import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import app.tasca.domain.CategoryGuesser
import app.tasca.domain.PastExpense
import app.tasca.domain.TypedLine
import app.tasca.domain.TypedParser
import app.tasca.domain.guessTyped
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** A word in a comment that names a category only takes the expense when the history agrees. */
class TypedGuessTest {
    private val today = LocalDate(2026, 12, 6)
    private val categories = Defaults.categories().mapIndexed { i, c -> c.copy(id = i + 1L) }
    private fun id(name: String) = categories.single { it.kind == CategoryKind.EXPENSE && it.name == name }.id

    /** Made-up habits: dinners and aperitifs with friends are Svago, presents are Regali, the supermarket Alimentari. */
    private val habits = (0 until 40).map { i ->
        val (note, cat) = listOf(
            "cena con Marco" to "Svago", "aperitivo con Giulia" to "Svago", "regalo Sara" to "Regali", "Esselunga" to "Alimentari",
        )[i % 4]
        PastExpense(note, 2_000L + i, today.minus(40 - i, DateTimeUnit.DAY), id(cat))
    }

    private fun read(text: String, history: List<PastExpense> = habits): Pair<Category?, String> {
        val line = TypedParser.parse(text, categories, today) as TypedLine.Expense
        val g = guessTyped(text, line, categories, today, CategoryGuesser(history))
        return g.category to g.line.note
    }

    @Test fun aCategoryWordInsideAFreeCommentStaysInTheNote() {
        assertEquals(id("Svago") to "cena famiglia", read("14 cena famiglia").let { it.first?.id to it.second })
        val (category, note) = read("10 aperitivo vicino casa")
        assertEquals("aperitivo vicino casa", note)
        assertNotEquals(id("Casa"), category?.id)
    }

    @Test fun aWordTheHistoryAgreesWithStillNamesTheCategory() {
        assertEquals(id("Regali") to "mamma", read("50 regalo mamma").let { it.first?.id to it.second })
        assertEquals(id("Altro") to "mancia", read("5 altro mancia").let { it.first?.id to it.second })
    }

    @Test fun aCommentNamingNothingGoesToTheLikeliestCategoryNotAltro() {
        assertEquals(id("Svago") to "cena con Luca", read("25 cena con Luca").let { it.first?.id to it.second })
    }

    @Test fun withLittleHistoryTheWordStillDecides() {
        assertEquals(id("Famiglia") to "cena", read("14 cena famiglia", habits.take(5)).let { it.first?.id to it.second })
    }
}
