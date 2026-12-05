package app.tasca

import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import app.tasca.domain.TypedLine
import app.tasca.domain.TypedParser
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.test.Test
import kotlin.test.assertEquals

class TypedTest {
    private val today = LocalDate(2026, 12, 2)
    /** The categories a new install starts with, numbered from 1, plus one of the user's own. */
    private val categories = Defaults.categories().mapIndexed { i, c -> c.copy(id = i + 1L) } +
        Category(100, "Ristoranti", CategoryKind.EXPENSE, 0, "restaurant")

    private fun category(name: String) = categories.single { it.kind == CategoryKind.EXPENSE && it.name == name }
    private fun parse(text: String, among: List<Category> = categories) = TypedParser.parse(text, among, today)
    private fun expect(text: String, cents: Long, category: String, note: String, among: List<Category> = categories) {
        val expected = among.single { it.kind == CategoryKind.EXPENSE && it.name == category }
        assertEquals(TypedLine.Expense(cents, expected, note, today), (parse(text, among) as? TypedLine.Expense)?.copy(named = false), text)
    }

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
        expect("3€50 caffè", 350, "Caffè", "")
        expect(",50 caffè", 50, "Caffè", "")
        expect("12 EUR salute", 1_200, "Salute", "")
        expect("  6,40   caffè,  colazione  ", 640, "Caffè", "colazione")
    }

    @Test fun categoriesNeedNotBeExact() {
        expect("10 caffe", 1_000, "Caffè", "")
        expect("10 CAFFÈ", 1_000, "Caffè", "")
        expect("30 tras treno", 3_000, "Trasporti", "treno")
        expect("30 trasporto treno", 3_000, "Trasporti", "treno")
        expect("60 alimentri", 6_000, "Alimentari", "")
        expect("80 bolletta luce", 8_000, "Bollette", "luce")
    }

    @Test fun aNameOfSeveralWordsNeedsThemAll() {
        expect("40 roba da vestire maglione", 4_000, "Roba da vestire", "maglione")
        expect("12 roba da mangiare", 1_200, "Altro", "roba da mangiare")
        expect("25 roba farmacia", 2_500, "Salute", "roba farmacia")
        expect("25 fisica piscina", 2_500, "Attività fisica", "piscina")
        val shared = listOf(
            Category(1, "Spese casa", CategoryKind.EXPENSE, 0, "home"),
            Category(2, "Spese auto", CategoryKind.EXPENSE, 0, "bus"),
            Category(3, "Altro", CategoryKind.EXPENSE, 0, "other"),
        )
        expect("50 spese auto", 5_000, "Spese auto", "", shared)
    }

    @Test fun aWordCanHintAtTheCategory() {
        expect("1,50 cornetto", 150, "Caffè", "cornetto")
        expect("50 benzina", 5_000, "Trasporti", "benzina")
        expect("22 pizza con Giulia", 2_200, "Ristoranti", "pizza con Giulia")
        expect("9,90 McDonald's", 990, "Ristoranti", "McDonald's")
        expect("9 netflix", 900, "Abbonamenti", "netflix")
        expect("15 frutta e verdura", 1_500, "Alimentari", "frutta e verdura")
    }

    @Test fun theFirstWordThatNamesACategoryDecides() {
        expect("30 trasporti treno per casa", 3_000, "Trasporti", "treno per casa")
        expect("30 casa trasporti", 3_000, "Casa", "trasporti")
        expect("12 cornetto caffè", 1_200, "Caffè", "cornetto")
    }

    @Test fun aWordAfterAPrepositionIsPartOfTheReason() {
        expect("cena a casa di Marco 30", 3_000, "Ristoranti", "cena a casa di Marco")
        expect("40 spesa per casa", 4_000, "Alimentari", "spesa per casa")
        expect("40 spesa per la casa", 4_000, "Alimentari", "spesa per la casa")
        expect("15 regalo per la famiglia", 1_500, "Regali", "per la famiglia")
    }

    @Test fun anythingElseGoesToAltroAndNoCategoryIsMade() {
        expect("5 mancia", 500, "Altro", "mancia")
        expect("5 altro mancia", 500, "Altro", "mancia")
        expect("7 per tre", 700, "Altro", "per tre")
        val none = categories.filter { it.name != "Altro" }
        assertEquals(TypedLine.Expense(500, null, "mancia", today), parse("5 mancia", none))
    }

    @Test fun onlyAWordNamingTheCategoryCountsAsNamed() {
        fun named(text: String) = (parse(text) as TypedLine.Expense).named
        assertEquals(true, named("3,20 caffè cornetto"))
        assertEquals(true, named("5 altro mancia"))
        assertEquals(false, named("2 cornetto"))
        assertEquals(false, named("5 mancia"))
    }

    @Test fun shortWordsDoNotPassForCategories() {
        expect("20 cena tra amici", 2_000, "Ristoranti", "cena tra amici")
        expect("5 cosa", 500, "Altro", "cosa")
        expect("12 cartoleria", 1_200, "Altro", "cartoleria")
    }

    @Test fun theAmountIsTheNumberWithCurrencyOrCents() {
        expect("2 caffè 3,20", 320, "Caffè", "2")
        expect("biglietti 2 persone 45 € viaggi", 4_500, "Viaggi", "biglietti 2 persone")
        expect("2 birre 10€", 1_000, "Altro", "2 birre")
    }

    @Test fun twoPlainNumbersOrNoneSaveNothing() {
        assertEquals(TypedLine.UnclearAmount, parse("2 birre 10"))
        assertEquals(TypedLine.UnclearAmount, parse("trasporti 2 biglietti 5"))
        assertEquals(TypedLine.UnclearAmount, parse("12:30 pranzo 15"))
        assertEquals(TypedLine.NoAmount, parse("caffè cornetto"))
        assertEquals(TypedLine.NoAmount, parse(""))
    }

    @Test fun yesterdayAndTheDayBefore() {
        fun daysAgo(n: Int) = TypedLine.Expense(2_800, category("Ristoranti"), "", today.minus(n, DateTimeUnit.DAY), named = true)
        assertEquals(daysAgo(1), parse("ieri 28 ristoranti"))
        assertEquals(daysAgo(2), parse("28 ristoranti l'altro ieri"))
        assertEquals(daysAgo(2), parse("altroieri 28 ristoranti"))
    }

    @Test fun theReasonKeepsTheUsersWordsAndPunctuation() {
        expect("14,90 Svago: cinema con Anna e Luca!", 1_490, "Svago", "cinema con Anna e Luca!")
        expect("pranzo, ristoranti, 18", 1_800, "Ristoranti", "pranzo")
        expect("18 - ristoranti - pranzo dell'ufficio", 1_800, "Ristoranti", "pranzo dell'ufficio")
    }
}
