package app.tasca

import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.MonthTotal
import app.tasca.data.NetWorth
import app.tasca.data.NetWorthPoint
import app.tasca.data.TxnKind
import app.tasca.domain.Biggest
import app.tasca.domain.CategoryMonth
import app.tasca.domain.CategoryShare
import app.tasca.domain.MonthRecap
import app.tasca.domain.Move
import app.tasca.domain.RecapPage
import app.tasca.domain.monthReview
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The pages of the full-screen recap, each only when it has data. All amounts are made up. */
class MonthReviewTest {
    private val nov = YearMonth(2026, 11)
    private val casa = Category(id = 1, name = "Casa", kind = CategoryKind.EXPENSE, color = 1, icon = "home")
    private val losses = Category(id = 9, name = "Minusvalenze", kind = CategoryKind.EXPENSE, color = 9, icon = "trending_down")
    private val ids = mapOf("Casa" to 1L, "Alimentari" to 2L, "Svago" to 3L, "Regali" to 4L, "Trasporti" to 5L, "Salute" to 6L, "Viaggi" to 7L, "Minusvalenze" to 9L)

    private fun row(month: String, name: String, cents: Long, count: Int = 4) =
        CategoryMonth(month, ids.getValue(name), name, ids.getValue(name).toInt(), name.lowercase(), cents, count)

    /** Six usual months, May to October: Alimentari 200 €, Svago 100 € and Casa 700 €, with pay of 2.500 €. */
    private val baseline = (5..10).flatMap { m ->
        val month = YearMonth(2026, m).toString()
        listOf(row(month, "Alimentari", 20_000, 8), row(month, "Svago", 10_000, 6), row(month, "Casa", 70_000, 1))
    }
    private val baseTotals = (5..10).flatMap { m ->
        val month = YearMonth(2026, m).toString()
        listOf(MonthTotal(month, TxnKind.INCOME, 250_000), MonthTotal(month, TxnKind.EXPENSE, 100_000))
    }

    private fun point(date: LocalDate, cents: Long) = NetWorthPoint(date, NetWorth(cents, 0, 0))

    private fun review(
        rows: List<CategoryMonth> = baseline,
        totals: List<MonthTotal> = baseTotals,
        points: List<NetWorthPoint> = emptyList(),
        biggest: Biggest? = null,
        days: List<LocalDate> = emptyList(),
    ) = monthReview(nov, rows, totals, points, biggest, days, casa, losses)

    private val november = listOf(row("2026-11", "Alimentari", 20_000, 8), row("2026-11", "Svago", 4_000, 5), row("2026-11", "Casa", 70_000, 1))
    private val novTotals = listOf(MonthTotal("2026-11", TxnKind.INCOME, 250_000), MonthTotal("2026-11", TxnKind.EXPENSE, 94_000))
    private val big = Biggest("Spesa", "Alimentari", 2, "cart", LocalDate(2026, 11, 21), 8_450)

    @Test fun everyPartWithDataIsAPageInOrder() {
        val r = review(
            baseline + november, baseTotals + novTotals,
            points = listOf(point(LocalDate(2026, 10, 31), 100_000), point(LocalDate(2026, 11, 30), 110_000)),
            biggest = big, days = listOf(LocalDate(2026, 11, 3)),
        )!!
        assertEquals(nov, r.month)
        assertEquals(
            listOf(RecapPage.Verdict::class, RecapPage.WhereItWent::class, RecapPage.Totals::class, RecapPage.NetWorthMonth::class, RecapPage.Extras::class),
            r.pages.map { it::class },
        )
        assertEquals(MonthRecap.judge(nov, baseline + november, casa, losses)?.recap, (r.pages[0] as RecapPage.Verdict).recap, "the month recap's own verdict")
    }

    @Test fun theFirstMonthOfUseOrAMonthWithNothingHasNoRecap() {
        assertNull(review(november, novTotals, biggest = big), "no income or expense in the 12 months before")
        assertNull(review(), "nothing in November and no point")
    }

    @Test fun onlyIncomeMakesTheTotalsPageAlone() {
        val r = review(totals = baseTotals + MonthTotal("2026-11", TxnKind.INCOME, 250_000))!!
        assertEquals(listOf(RecapPage.Totals(250_000, 0)), r.pages)
    }

    @Test fun whereItWentListsTheTopFiveWithRentAndWithoutLosses() {
        val rows = baseline + listOf(
            row("2026-11", "Casa", 70_000, 1), row("2026-11", "Alimentari", 20_000), row("2026-11", "Svago", 9_000),
            row("2026-11", "Regali", 9_000), row("2026-11", "Trasporti", 5_000), row("2026-11", "Salute", 1_000),
            row("2026-11", "Minusvalenze", 50_000, 1),
        )
        val page = review(rows, baseTotals + novTotals)!!.pages.filterIsInstance<RecapPage.WhereItWent>().single()
        assertEquals(listOf("Casa", "Alimentari", "Regali", "Svago", "Trasporti"), page.top.map { it.name }, "by size, ties by name, losses out")
        assertEquals(CategoryShare("Casa", 1, "casa", 70_000, rent = true), page.top.first())
        assertEquals(114_000, page.totalCents, "every expense but losses on sales")
    }

    @Test fun movesCompareEachCountedCategoryWithItsOwnUsualMonth() {
        val rows = baseline + listOf(
            row("2026-11", "Alimentari", 20_900, 8), // +9 €: too small
            row("2026-11", "Svago", 4_000, 5), // −60 €, 60%
            row("2026-11", "Regali", 3_000, 2), // new
            row("2026-11", "Casa", 140_000, 2), // rent: never a move
        )
        val page = review(rows, baseTotals + novTotals)!!.pages.filterIsInstance<RecapPage.WhereItWent>().single()
        assertEquals(listOf(Move("Regali", 4, "regali", 3_000, 0, new = true)), page.up)
        assertEquals(listOf(Move("Svago", 3, "svago", 4_000, 10_000, new = false)), page.down)

        // 10% up is not a move, even at 20 €: both the amount and the share must be reached.
        val small = baseline.map { if (it.name == "Alimentari") it.copy(totalCents = 30_000) else it } +
            listOf(row("2026-11", "Alimentari", 33_000, 8), row("2026-11", "Svago", 10_000, 6))
        val none = review(small, baseTotals + novTotals)!!.pages.filterIsInstance<RecapPage.WhereItWent>().single()
        assertEquals(emptyList(), none.up + none.down)
    }

    @Test fun aCategorySeenInFewUsualMonthsIsNotNewThoughItsUsualMonthIsNothing() {
        // Regali in 2 of the 6 usual months: the middle of its months is 0, but it isn't new.
        val rows = baseline + listOf(row("2026-05", "Regali", 5_000, 1), row("2026-06", "Regali", 5_000, 1)) +
            november + row("2026-11", "Regali", 8_000, 1) + row("2026-11", "Viaggi", 4_000, 1)
        val page = review(rows, baseTotals + novTotals)!!.pages.filterIsInstance<RecapPage.WhereItWent>().single()
        assertEquals(
            listOf(Move("Regali", 4, "regali", 8_000, 0, new = false), Move("Viaggi", 7, "viaggi", 4_000, 0, new = true)),
            page.up,
        )
    }

    @Test fun upAndDownKeepTheThreeLargestMoves() {
        val names = listOf("Regali", "Trasporti", "Salute", "Viaggi")
        val rows = baseline + listOf(row("2026-11", "Alimentari", 20_000, 8), row("2026-11", "Svago", 10_000, 6)) +
            names.mapIndexed { i, n -> row("2026-11", n, 2_000L + i * 1_000, 2) }
        val page = review(rows, baseTotals + novTotals)!!.pages.filterIsInstance<RecapPage.WhereItWent>().single()
        assertEquals(listOf("Viaggi", "Salute", "Trasporti"), page.up.map { it.name })
    }

    @Test fun withoutUsualMonthsThereAreNoMoves() {
        val short = baseline.filter { it.month >= "2026-09" } + november
        val page = review(short, baseTotals + novTotals)!!.pages.filterIsInstance<RecapPage.WhereItWent>().single()
        assertEquals(emptyList(), page.up + page.down)
        assertEquals(listOf("Casa", "Alimentari", "Svago"), page.top.map { it.name })
    }

    @Test fun totalsSaySavedAndTheRate() {
        val saved = RecapPage.Totals(250_000, 152_380)
        assertEquals(97_620, saved.savedCents)
        assertEquals(39.048, saved.ratePct!!, 0.001)
        assertEquals(-50.0, RecapPage.Totals(100_000, 150_000).ratePct!!, 0.001)
        assertNull(RecapPage.Totals(0, 10_000).ratePct, "no income, no rate")
        assertEquals(RecapPage.Totals(250_000, 94_000), review(baseline + november, baseTotals + novTotals)!!.pages.filterIsInstance<RecapPage.Totals>().single())
    }

    @Test fun netWorthRunsFromTheEndOfTheMonthBeforeToTheLastPointOfTheMonth() {
        val points = listOf(
            point(LocalDate(2026, 10, 28), 100_000), point(LocalDate(2026, 11, 3), 104_000),
            point(LocalDate(2026, 11, 20), 109_000), point(LocalDate(2026, 12, 2), 120_000),
        )
        val page = review(points = points, totals = baseTotals + novTotals)!!.pages.filterIsInstance<RecapPage.NetWorthMonth>().single()
        assertEquals(100_000, page.start.netWorthCents)
        assertEquals(LocalDate(2026, 10, 28), page.startDate)
        assertEquals(109_000, page.end.netWorthCents, "December's point is after the month")
        assertEquals((1..30).map { LocalDate(2026, 11, it) }, page.days.map { it.date }, "every day, carried forward")
        assertEquals(listOf(100_000L, 104_000L, 109_000L), listOf(page.days[0], page.days[2], page.days[29]).map { it.figures.netWorthCents })
    }

    @Test fun netWorthWithNoPointBeforeTheMonthStartsAtItsFirstAndNoneInTheMonthIsNoPage() {
        val first = review(points = listOf(point(LocalDate(2026, 11, 10), 50_000)), totals = baseTotals + novTotals)!!
            .pages.filterIsInstance<RecapPage.NetWorthMonth>().single()
        assertEquals(first.start, first.end)
        assertEquals(LocalDate(2026, 11, 10), first.startDate, "it starts on the month's first point")
        assertEquals(LocalDate(2026, 11, 10), first.days.first().date)
        assertEquals(21, first.days.size)

        val around = review(points = listOf(point(LocalDate(2026, 10, 31), 1), point(LocalDate(2026, 12, 1), 2)), totals = baseTotals + novTotals)!!
        assertEquals(emptyList(), around.pages.filterIsInstance<RecapPage.NetWorthMonth>())
    }

    @Test fun extrasCarryTheBiggestExpenseTheRentLeftOutAndTheMonthsSpendingDays() {
        val days = listOf(LocalDate(2026, 10, 30), LocalDate(2026, 11, 3), LocalDate(2026, 11, 4), LocalDate(2026, 11, 30))
        val page = review(baseline + november, baseTotals + novTotals, biggest = big, days = days)!!.pages.filterIsInstance<RecapPage.Extras>().single()
        assertEquals(RecapPage.Extras(big, 94_000, "Casa", setOf(3, 4, 30), 30), page)
        assertEquals(27, page.daysWithout)

        val onlyDays = review(baseline + november, baseTotals + novTotals, days = days)!!.pages.filterIsInstance<RecapPage.Extras>().single()
        assertNull(onlyDays.biggest)
        val nothing = review(baseline + november, baseTotals + novTotals)!!
        assertEquals(emptyList(), nothing.pages.filterIsInstance<RecapPage.Extras>(), "no biggest expense and no spending day")
    }
}
