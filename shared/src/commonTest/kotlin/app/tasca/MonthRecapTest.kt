package app.tasca

import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import app.tasca.domain.CategoryMonth
import app.tasca.domain.Fall
import app.tasca.domain.MonthRecap
import app.tasca.domain.Recap
import app.tasca.domain.RentChoice
import app.tasca.domain.lossCategory
import app.tasca.domain.rentCategory
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * The month recap's verdict on November 2026 against the months before it. All amounts are made up. A baseline month
 * has Alimentari 200 € in 8 entries, Svago 100 € in 6 and the rent, Casa 700 € in 1: 300 € and 14 entries counted.
 */
class MonthRecapTest {
    /** The verdict alone, as the recap's first page shows it. */
    private fun verdict(month: YearMonth, rows: List<CategoryMonth>, rent: Category?, losses: Category?) =
        MonthRecap.judge(month, rows, rent, losses)?.recap

    private val nov = YearMonth(2026, 11)
    private val casa = Category(1, "Casa", CategoryKind.EXPENSE, 0, "home")
    private val losses = Category(9, "Minusvalenze", CategoryKind.EXPENSE, 0, "invest")

    private fun row(month: YearMonth, id: Long, name: String, cents: Long, count: Int) =
        CategoryMonth(month.toString(), id, name, 0, "category", cents, count)

    private fun alimentari(month: YearMonth, cents: Long, count: Int = 8) = row(month, 2, "Alimentari", cents, count)
    private fun svago(month: YearMonth, cents: Long, count: Int = 6) = row(month, 3, "Svago", cents, count)
    private fun rent(month: YearMonth, cents: Long = 70_000, count: Int = 1) = row(month, 1, "Casa", cents, count)

    /** [spent] counted in 14 entries, Svago's 100 € and the rest Alimentari, and the rent. */
    private fun month(month: YearMonth, spent: Long = 30_000) =
        listOf(alimentari(month, spent - 10_000), svago(month, 10_000), rent(month))

    private fun before(n: Int) = month(nov.minus(n, DateTimeUnit.MONTH))

    /** The six months before November, May to October. */
    private val baseline = (1..6).flatMap(::before)

    /** November with [spent] counted in 14 entries, judged against [prior]. */
    private fun judged(spent: Long, prior: List<CategoryMonth> = baseline) = verdict(nov, prior + month(nov, spent), casa, null)

    @Test fun aGoodMonthSaysByHowMuchAndWhichCategoryFell() {
        val recap = verdict(nov, baseline + alimentari(nov, 20_000) + svago(nov, 4_000, count = 5), casa, null)
        assertEquals(Recap.Good(nov, listOf("Alimentari"), "Casa", null, pct = 20, fell = Fall("Svago", 6_000), usualOf = 6), recap)
    }

    @Test fun fifteenPercentEitherWayIsTheEdge() {
        assertEquals(15, assertIs<Recap.Good>(judged(25_500)).pct)
        assertIs<Recap.Usual>(judged(25_501))
        assertIs<Recap.More>(judged(34_500))
        assertIs<Recap.Usual>(judged(34_499))
    }

    @Test fun thePercentRoundsHalfUp() {
        assertEquals(19, assertIs<Recap.Good>(judged(24_450)).pct)
        assertEquals(18, assertIs<Recap.Good>(judged(24_500)).pct)
    }

    @Test fun rentIsLeftOut() {
        val twoRents = baseline + alimentari(nov, 20_000) + svago(nov, 10_000) + rent(nov, 140_000, 2)
        assertEquals(Recap.Usual(nov, listOf("Alimentari"), "Casa", null, usualOf = 6), verdict(nov, twoRents, casa, null))
        assertIs<Recap.More>(verdict(nov, twoRents, null, null))
    }

    @Test fun lossesOnSalesAreLeftOut() {
        val sold = baseline + month(nov) + row(nov, 9, "Minusvalenze", 50_000, 1)
        assertEquals(Recap.Usual(nov, listOf("Alimentari"), "Casa", "Minusvalenze", usualOf = 6), verdict(nov, sold, casa, losses))
        assertIs<Recap.More>(verdict(nov, sold, casa, null))
    }

    @Test fun aThinMonthIsNotJudged() {
        // Every month before has 14 entries, so a month needs 7.
        val six = verdict(nov, baseline + alimentari(nov, 20_000, 3) + svago(nov, 10_000, 3), casa, null)
        assertEquals(Recap.NoVerdict(nov, listOf("Alimentari", "Svago"), "Casa", null, Recap.Why.THIN_MONTH), six)
        assertIs<Recap.Usual>(verdict(nov, baseline + alimentari(nov, 20_000, 4) + svago(nov, 10_000, 3), casa, null))
    }

    @Test fun aThinMonthBeforeIsNotAUsualOne() {
        // Five well-logged months, May to October, around a thin August of 1 €. Their middle is 300 €, so 255 € is 15%
        // under. Counted among them, August would make the usual month the middle of 6, 250 €, and 255 € a usual month.
        val august = YearMonth(2026, 8)
        val wellLogged = listOf(10 to 20_000L, 9 to 20_000L, 7 to 30_000L, 6 to 40_000L, 5 to 40_000L)
            .flatMap { (m, spent) -> month(YearMonth(2026, m), spent) }
        val thin = listOf(alimentari(august, 100, 2), rent(august))
        assertEquals(
            Recap.Good(nov, listOf("Alimentari"), "Casa", null, pct = 15, fell = Fall("Alimentari", 4_500), usualOf = 5),
            verdict(nov, wellLogged + thin + month(nov, 25_500), casa, null),
        )
    }

    @Test fun aShortHistoryIsNotJudged() {
        val two = (1..2).flatMap(::before)
        assertEquals(Recap.NoVerdict(nov, listOf("Alimentari", "Svago"), "Casa", null, Recap.Why.SHORT_HISTORY), judged(30_000, two))
        assertEquals(3, assertIs<Recap.Usual>(judged(30_000, (1..3).flatMap(::before))).usualOf)
    }

    @Test fun onlyTheLatestSixWellLoggedMonthsMakeTheUsualOne() {
        // The latest six, 200 € three times and 400 € three times, have 300 € in the middle; with the two huge months
        // before them it would be 400 €, and 300 € would be good news.
        val latest = listOf(20_000L, 40_000, 20_000, 40_000, 20_000, 40_000).flatMapIndexed { i, spent -> month(nov.minus(i + 1, DateTimeUnit.MONTH), spent) }
        val huge = (7..8).flatMap { month(nov.minus(it, DateTimeUnit.MONTH), 900_000) }
        assertEquals(Recap.Usual(nov, listOf("Alimentari"), "Casa", null, usualOf = 6), judged(30_000, latest + huge))
    }

    @Test fun theUsualMonthIsTheMiddleNotTheAverage() {
        // 300 € five times and 900 € once: the middle is 300 €, so 255 € is 15% under. The average, 400 €, would make it 36%.
        val oneHigh = (1..5).flatMap(::before) + month(nov.minus(6, DateTimeUnit.MONTH), 90_000)
        assertEquals(15, assertIs<Recap.Good>(judged(25_500, oneHigh)).pct)
        // With an even number of months it is halfway between the two in the middle: 350 €, of which 297,50 € is 15% under.
        val four = listOf(20_000L, 30_000, 40_000, 50_000).flatMapIndexed { i, spent -> month(nov.minus(i + 1, DateTimeUnit.MONTH), spent) }
        assertEquals(Recap.Good(nov, listOf("Alimentari"), "Casa", null, pct = 15, fell = Fall("Alimentari", 5_250), usualOf = 4), judged(29_750, four))
        assertIs<Recap.Usual>(judged(29_751, four))
    }

    @Test fun nothingToRecapGivesNoCard() {
        assertNull(verdict(nov, baseline, casa, null), "no expense in November")
        assertNull(verdict(nov, baseline + rent(nov), casa, null), "only the rent in November")
        assertNull(verdict(nov, month(nov), casa, null), "the first month of use")
        assertNull(verdict(nov, before(13) + month(nov), casa, null), "only a month further back than a year")
    }

    @Test fun theTopCategoriesGoByTheirTotalThenByName() {
        val more = verdict(nov, baseline + alimentari(nov, 20_000) + svago(nov, 30_000) + row(nov, 4, "Viaggi", 5_000, 1), casa, null)
        assertEquals(listOf("Svago", "Alimentari"), assertIs<Recap.More>(more).top)
        val tied = baseline + row(nov, 3, "Svago", 20_000, 5) + row(nov, 2, "Alimentari", 20_000, 5) + row(nov, 5, "Bollette", 20_000, 4)
        assertEquals(listOf("Alimentari", "Bollette"), assertIs<Recap.More>(verdict(nov, tied, casa, null)).top)
        val one = verdict(nov, baseline + alimentari(nov, 40_000, 14), casa, null)
        assertEquals(listOf("Alimentari"), assertIs<Recap.More>(one).top)
    }

    @Test fun theCategoryThatFellIsTheOneThatFellTheMost() {
        val recap = verdict(nov, baseline + alimentari(nov, 15_000) + svago(nov, 4_000), casa, null)
        assertEquals(Fall("Svago", 6_000), assertIs<Recap.Good>(recap).fell)
    }

    @Test fun noCategoryFellWhenEachIsAtOrAboveItsOwnUsualMonth() {
        // A, B and C each take the whole 300 € in two of the six months, so each one's usual month is 0 €, while the
        // usual month is 300 €. November spends 240 € spread over the three: 20% less, yet none of them fell.
        val prior = (1..6).flatMap { n ->
            val m = nov.minus(n, DateTimeUnit.MONTH)
            listOf(row(m, 10L + (n - 1) / 2, "ABC"[(n - 1) / 2].toString(), 30_000, 14), rent(m))
        }
        val recap = verdict(nov, prior + row(nov, 10, "A", 8_000, 5) + row(nov, 11, "B", 8_000, 5) + row(nov, 12, "C", 8_000, 4), casa, null)
        val good = assertIs<Recap.Good>(recap)
        assertEquals(20, good.pct)
        assertNull(good.fell)
    }

    @Test fun theWindowIsTheYearBeforeAndTheMonth() {
        assertEquals(LocalDate(2025, 11, 1) to LocalDate(2026, 11, 30), MonthRecap.window(nov))
    }

    private fun expense(id: Long, name: String, icon: String = "category") = Category(id, name, CategoryKind.EXPENSE, 0, icon)

    @Test fun theRentCategoryIsGuessedPickedOrNone() {
        val defaults = Defaults.categories().mapIndexed { i, c -> c.copy(id = i + 1L) }
        assertEquals("Casa", rentCategory(RentChoice.Guessed, defaults)?.name)
        val affitto = expense(30, "Affitto", "home")
        assertEquals(affitto, rentCategory(RentChoice.Guessed, defaults + affitto))
        val flat = expense(3, "Appartamento", "home")
        assertEquals(flat, rentCategory(RentChoice.Guessed, listOf(expense(2, "Alimentari"), flat)))
        val notRent = listOf(expense(4, "Regali parenti", "gift"), Category(5, "Affitti", CategoryKind.INCOME, 0, "home"))
        assertNull(rentCategory(RentChoice.Guessed, notRent))

        val svago = defaults.first { it.name == "Svago" }
        assertEquals(svago, rentCategory(RentChoice.Picked(svago.id), defaults))
        assertEquals("Casa", rentCategory(RentChoice.Picked(99), defaults)?.name, "a deleted pick falls back to the guess")
        val salary = defaults.first { it.kind == CategoryKind.INCOME }
        assertEquals("Casa", rentCategory(RentChoice.Picked(salary.id), defaults)?.name, "an income category is never rent")
        assertNull(rentCategory(RentChoice.NoRent, defaults))
    }

    @Test fun theLossCategoryIsTheExpenseOneTheSalesRecordInto() {
        assertEquals(losses, lossCategory(listOf(expense(2, "Alimentari"), losses)))
        assertEquals("minusvalenze", lossCategory(listOf(losses.copy(name = "minusvalenze")))?.name)
        assertEquals("Minusvalenze ", lossCategory(listOf(losses.copy(name = "Minusvalenze ")))?.name, "a space typed after the name")
        assertNull(lossCategory(listOf(Category(9, "Minusvalenze", CategoryKind.INCOME, 0, "invest"), expense(2, "Alimentari"))))
    }
}
