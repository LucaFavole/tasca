package app.tasca

import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.TxnKind
import app.tasca.domain.SpokenParser
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.Test
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

class SpokenTest {
    private val today = LocalDate(2026, 10, 11)
    private val categories = listOf(
        Category(1, "Alimentari", CategoryKind.EXPENSE, 0, "cart"),
        Category(2, "Caffè", CategoryKind.EXPENSE, 0, "coffee"),
        Category(3, "Svago", CategoryKind.EXPENSE, 0, "celebration"),
        Category(4, "Altro", CategoryKind.EXPENSE, 0, "other"),
        Category(5, "Stipendio", CategoryKind.INCOME, 0, "work"),
    )

    private fun parse(s: String) = SpokenParser.parse(s, categories, today)

    @Test fun amountCategoryAndNoteFromAShortSentence() {
        val s = parse("12,50 euro spesa esselunga")
        assertEquals(1250L, s.amountCents)
        assertEquals(TxnKind.EXPENSE, s.kind)
        assertEquals(1L, s.categoryId)
        assertEquals("spesa esselunga", s.note)
        assertEquals(today, s.date)
    }

    @Test fun euroAndCentsSpokenSeparately() {
        assertEquals(350L, parse("3 euro e 50 caffè").amountCents)
        assertEquals(2L, parse("3 euro e 50 caffè").categoryId)
        assertEquals(1200L, parse("12 € cinema").amountCents)
        assertEquals(305L, parse("3 euro e 5").amountCents)
        assertEquals(120_050L, parse("1.200 euro e 50").amountCents)
        val pizza = parse("8 e 50 euro pizza")
        assertEquals(850L, pizza.amountCents)
        assertEquals("pizza", pizza.note)
        assertEquals(5000L, parse("50 € e 3 euro").amountCents)
    }

    @Test fun centsSaidRightAfterEuro() {
        assertEquals(350L, parse("3 euro 50").amountCents)
        val pizza = parse("18 euro 50 pizza")
        assertEquals(1850L, pizza.amountCents)
        assertEquals("pizza", pizza.note)
        val coffee = parse("3€50 caffè")
        assertEquals(350L, coffee.amountCents)
        assertEquals(2L, coffee.categoryId)
        assertEquals("caffè", coffee.note)
        assertEquals(350L, parse("3 euro e 50 centesimi").amountCents)
        // One digit alone is not cents.
        val pizzas = parse("12 euro 2 pizze")
        assertEquals(1200L, pizzas.amountCents)
        assertEquals("2 pizze", pizzas.note)
    }

    @Test fun centesimiAreCents() {
        val s = parse("caffè 80 centesimi")
        assertEquals(80L, s.amountCents)
        assertEquals(2L, s.categoryId)
        assertEquals("caffè", s.note)
    }

    @Test fun aNonBreakingSpaceNextToTheEuroSign() {
        val s = parse("2 pizze 18\u00A0€")
        assertEquals(1800L, s.amountCents)
        assertEquals("2 pizze", s.note)
        assertEquals(1800L, parse("2 pizze €\u00A018").amountCents)
        assertEquals(1800L, parse("2 pizze 18\u202F€").amountCents)
    }

    @Test fun theNumberSaidWithEuroIsTheAmountAndTheOtherStaysInTheNote() {
        val s = parse("2 pizze 18 euro")
        assertEquals(1800L, s.amountCents)
        assertEquals("2 pizze", s.note)
        assertEquals(1800L, parse("2 pizze € 18").amountCents)
    }

    @Test fun entrataIsATicketNotIncome() {
        val s = parse("entrata museo 12 euro")
        assertEquals(1200L, s.amountCents)
        assertEquals(TxnKind.EXPENSE, s.kind)
        assertEquals("entrata museo", s.note)
    }

    @Test fun incomeAndYesterday() {
        val s = parse("ieri ho ricevuto 1.200 euro di stipendio")
        assertEquals(120_000L, s.amountCents)
        assertEquals(TxnKind.INCOME, s.kind)
        assertEquals(5L, s.categoryId)
        assertEquals(today.minus(1, DateTimeUnit.DAY), s.date)
    }

    @Test fun unknownCategoryAndMissingAmountAreLeftForTheUser() {
        val s = parse("regalo per marco")
        assertNull(s.amountCents)
        assertNull(s.categoryId)
        assertEquals("regalo marco", s.note)
    }
}
