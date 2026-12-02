package app.tasca

import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import app.tasca.domain.Money
import app.tasca.domain.TypedExpense
import app.tasca.domain.TypedParser
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TypedTest {
    private val today = LocalDate(2026, 12, 2)
    /** The categories a new install starts with, numbered from 1, plus one of the user's own. */
    private val categories = Defaults.categories().mapIndexed { i, c -> c.copy(id = i + 1L) } +
        Category(100, "Ristoranti", CategoryKind.EXPENSE, 0, "restaurant")

    private fun id(name: String) = categories.single { it.kind == CategoryKind.EXPENSE && it.name == name }.id
    private fun parse(text: String, among: List<Category> = categories) = TypedParser.parse(text, among, today)
    private fun expect(text: String, cents: Long?, category: String, note: String) =
        assertEquals(TypedExpense(cents, id(category), note, today), parse(text), text)

    @Test fun amountCategoryAndReasonInAnyOrder() {
        expect("3,20 caffè cornetto", 320, "Caffè", "cornetto")
        expect("caffè 3.20 cornetto", 320, "Caffè", "cornetto")
        expect("cornetto caffè 3,2", 320, "Caffè", "cornetto")
        expect("45 alimentari spesa della settimana", 4_500, "Alimentari", "spesa della settimana")
    }

    @Test fun theReasonIsOptional() {
        expect("12 trasporti", 1_200, "Trasporti", "")
        expect("12", 1_200, "Altro", "")
    }

    @Test fun wordsAndNumbersWrittenTogether() {
        expect("alim12.5", 1_250, "Alimentari", "")
        expect("12,50caffè", 1_250, "Caffè", "")
        expect("viaggi 120€ hotel", 12_000, "Viaggi", "hotel")
        expect("€8 svago cinema", 800, "Svago", "cinema")
        expect("12 EUR salute", 1_200, "Salute", "")
        expect("  6,40   caffè,  colazione  ", 640, "Caffè", "colazione")
    }

    @Test fun commaAndPointBothMarkCents() {
        assertEquals(1_250L, Money.parse("12,50"))
        assertEquals(1_250L, Money.parse("12.50"))
        assertEquals(1_250L, Money.parse("12,5"))
        assertEquals(50L, Money.parse("0,5"))
        assertEquals(120_000L, Money.parse("1.200"))
        assertEquals(123_456L, Money.parse("1.234,56"))
        assertEquals(123_456L, Money.parse("1,234.56"))
        assertEquals(1_200L, Money.parse("12,"))
        assertNull(Money.parse("0"))
        assertNull(Money.parse("1.2.3"))
        assertNull(Money.parse("1234567890"))
    }

    @Test fun categoriesNeedNotBeExact() {
        expect("10 caffe", 1_000, "Caffè", "")
        expect("10 CAFFÈ", 1_000, "Caffè", "")
        expect("30 tras treno", 3_000, "Trasporti", "treno")
        expect("30 trasporto treno", 3_000, "Trasporti", "treno")
        expect("60 alimentri", 6_000, "Alimentari", "")
        expect("80 bolletta luce", 8_000, "Bollette", "luce")
        expect("25 fisica piscina", 2_500, "Attività fisica", "piscina")
        expect("40 roba da vestire maglione", 4_000, "Roba da vestire", "maglione")
    }

    @Test fun aWordCanHintAtTheCategory() {
        expect("1,50 cornetto", 150, "Caffè", "cornetto")
        expect("50 benzina", 5_000, "Trasporti", "benzina")
        expect("22 pizza con Giulia", 2_200, "Ristoranti", "pizza con Giulia")
        expect("9 netflix", 900, "Abbonamenti", "netflix")
        expect("15 frutta e verdura", 1_500, "Alimentari", "frutta e verdura")
    }

    @Test fun theFirstWordThatNamesACategoryDecides() {
        expect("30 trasporti treno per casa", 3_000, "Trasporti", "treno per casa")
        expect("30 casa trasporti", 3_000, "Casa", "trasporti")
        expect("12 cornetto caffè", 1_200, "Caffè", "cornetto")
    }

    @Test fun anythingElseGoesToAltroAndNoCategoryIsMade() {
        expect("5 mancia", 500, "Altro", "mancia")
        expect("5 altro mancia", 500, "Altro", "mancia")
        expect("7 per tre", 700, "Altro", "per tre")
        val none = categories.filter { it.name != "Altro" }
        assertNull(parse("5 mancia", none).categoryId)
    }

    @Test fun shortWordsDoNotPassForCategories() {
        expect("20 cena tra amici", 2_000, "Ristoranti", "cena tra amici")
        expect("5 cosa", 500, "Altro", "cosa")
        expect("12 cartoleria", 1_200, "Altro", "cartoleria")
    }

    @Test fun theAmountIsTheNumberWithCurrencyOrCents() {
        expect("2 caffè 3,20", 320, "Caffè", "2")
        expect("biglietti 2 persone 45 € viaggi", 4_500, "Viaggi", "biglietti 2 persone")
        expect("trasporti 2 biglietti 5", 200, "Trasporti", "biglietti 5")
    }

    @Test fun noAmountIsLeftForTheCallerToRefuse() {
        val t = parse("caffè cornetto")
        assertNull(t.amountCents)
        assertEquals(id("Caffè"), t.categoryId)
    }

    @Test fun yesterdayAndTheDayBefore() {
        assertEquals(TypedExpense(2_800, 100, "", today.minus(1, DateTimeUnit.DAY)), parse("ieri 28 ristoranti"))
        assertEquals(TypedExpense(2_800, 100, "", today.minus(2, DateTimeUnit.DAY)), parse("28 ristoranti l'altro ieri"))
        assertEquals(TypedExpense(2_800, 100, "", today.minus(2, DateTimeUnit.DAY)), parse("altroieri 28 ristoranti"))
    }

    @Test fun theReasonKeepsTheUsersWordsAndPunctuation() {
        expect("14,90 Svago: cinema con Anna e Luca!", 1_490, "Svago", "cinema con Anna e Luca!")
        expect("pranzo, ristoranti, 18", 1_800, "Ristoranti", "pranzo")
        expect("18 - ristoranti - pranzo dell'ufficio", 1_800, "Ristoranti", "pranzo dell'ufficio")
    }
}
