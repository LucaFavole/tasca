package app.tasca

import app.tasca.data.NetWorth
import app.tasca.data.NetWorthPoint
import app.tasca.domain.Money
import app.tasca.domain.NetWorthLine
import app.tasca.domain.NetWorthRange
import app.tasca.domain.NetWorthRange.ALL
import app.tasca.domain.NetWorthRange.FIVE_YEARS
import app.tasca.domain.NetWorthRange.TEN_YEARS
import app.tasca.domain.NetWorthRange.YEAR
import app.tasca.domain.netWorthSeries
import app.tasca.ui.screens.netWorthDescription
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NetWorthSeriesTest {
    private val today = LocalDate(2026, 12, 10)

    private fun point(date: LocalDate, cash: Long, invested: Long = 0, gain: Long = 0) = NetWorthPoint(date, NetWorth(cash, invested, gain))

    @Test fun aDayWithNoPointCarriesTheLastOneForwardToToday() {
        val days = netWorthSeries(listOf(point(LocalDate(2026, 12, 6), 100), point(LocalDate(2026, 12, 8), 300)), ALL, today)
        assertEquals((6..10).map { LocalDate(2026, 12, it) }, days.map { it.date })
        assertEquals(listOf(100L, 100, 300, 300, 300), days.map { it.figures.cashCents })
    }

    @Test fun aYearStartsAYearBackWithThePointInForceThenAndAllAtTheFirstPoint() {
        val points = listOf(point(LocalDate(2023, 10, 4), 1), point(LocalDate(2025, 11, 30), 2), point(LocalDate(2025, 12, 20), 3))
        val year = netWorthSeries(points, YEAR, today)
        assertEquals(LocalDate(2025, 12, 10), year.first().date)
        assertEquals(366, year.size)
        assertEquals(listOf(2L, 3L), listOf(year.first(), year.last()).map { it.figures.cashCents })
        assertEquals(LocalDate(2023, 10, 4), netWorthSeries(points, ALL, today).first().date)
        assertEquals(LocalDate(2023, 10, 4), netWorthSeries(points, TEN_YEARS, today).first().date, "a range longer than the points starts at the first")
    }

    @Test fun pointsAfterTodayAreLeftOutAndNoPointGivesNoDays() {
        val tomorrow = today.plus(1, DateTimeUnit.DAY)
        assertEquals(emptyList(), netWorthSeries(emptyList(), ALL, today))
        assertEquals(emptyList(), netWorthSeries(listOf(point(tomorrow, 9)), ALL, today))
        val days = netWorthSeries(listOf(point(today, 5), point(tomorrow, 9)), ALL, today)
        assertEquals(listOf(today to 5L), days.map { it.date to it.figures.cashCents })
    }

    @Test fun aRangeIsOfferedOnlyWhenThePointsReachFurtherBackThanIt() {
        val first = LocalDate(2023, 10, 4)
        assertEquals(listOf(YEAR, ALL), NetWorthRange.offered(first, today))
        assertEquals(listOf(YEAR, ALL), NetWorthRange.offered(first, LocalDate(2028, 10, 4)), "exactly five years: All shows the same days")
        assertEquals(listOf(YEAR, FIVE_YEARS, ALL), NetWorthRange.offered(first, LocalDate(2028, 10, 5)))
        assertEquals(listOf(YEAR, FIVE_YEARS, TEN_YEARS, ALL), NetWorthRange.offered(LocalDate(2016, 12, 9), today))
        assertEquals(listOf(ALL), NetWorthRange.offered(LocalDate(2025, 12, 10), today), "exactly one year")
        assertEquals(listOf(YEAR, ALL), NetWorthRange.offered(LocalDate(2025, 12, 9), today))
        assertEquals(listOf(ALL), NetWorthRange.offered(null, today))
    }

    @Test fun eachLineDrawsItsPartOfTheDay() {
        assertEquals(listOf(580L, 100, 500, -20), NetWorthLine.entries.map { it.cents(NetWorth(100, 500, -20)) })
        assertEquals(setOf(NetWorthLine.NET_WORTH), NetWorthLine.DEFAULT)
    }

    @Test fun theChartsDescriptionHasNoAmountWhileTheyAreHidden() {
        val days = netWorthSeries(listOf(point(LocalDate(2026, 12, 1), 100_000), point(today, 112_000)), ALL, today)
        val shown = netWorthDescription(days, hidden = false)
        val hidden = netWorthDescription(days, hidden = true)
        assertTrue(Money.format(100_000) in shown && Money.format(112_000) in shown, shown)
        assertTrue(shown.endsWith(", up 12,0%"), shown)
        assertFalse(Money.symbol() in hidden, hidden)
        assertTrue(hidden.endsWith(", up 12,0%"), hidden)
        assertEquals(shown.substringBefore(", from"), hidden.substringBefore(", up"), "the same days")
    }
}
