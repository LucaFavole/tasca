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
import app.tasca.domain.chartScale
import app.tasca.domain.netWorthSeries
import app.tasca.ui.screens.netWorthDescription
import app.tasca.ui.screens.MIN_HUE_APART
import app.tasca.ui.screens.drawnIndices
import app.tasca.ui.screens.fitLabels
import app.tasca.ui.screens.yearLabels
import app.tasca.ui.screens.hueDistance
import app.tasca.ui.screens.hueOf
import app.tasca.ui.screens.netWorthLineColors
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.look
import androidx.compose.ui.graphics.luminance
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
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
        val points = listOf(point(LocalDate(2023, 6, 15), 1), point(LocalDate(2025, 11, 30), 2), point(LocalDate(2025, 12, 20), 3))
        val year = netWorthSeries(points, YEAR, today)
        assertEquals(LocalDate(2025, 12, 10), year.first().date)
        assertEquals(366, year.size)
        assertEquals(listOf(2L, 3L), listOf(year.first(), year.last()).map { it.figures.cashCents })
        assertEquals(LocalDate(2023, 6, 15), netWorthSeries(points, ALL, today).first().date)
        assertEquals(LocalDate(2023, 6, 15), netWorthSeries(points, TEN_YEARS, today).first().date, "a range longer than the points starts at the first")
    }

    @Test fun pointsAfterTodayAreLeftOutAndNoPointGivesNoDays() {
        val tomorrow = today.plus(1, DateTimeUnit.DAY)
        assertEquals(emptyList(), netWorthSeries(emptyList(), ALL, today))
        assertEquals(emptyList(), netWorthSeries(listOf(point(tomorrow, 9)), ALL, today))
        val days = netWorthSeries(listOf(point(today, 5), point(tomorrow, 9)), ALL, today)
        assertEquals(listOf(today to 5L), days.map { it.date to it.figures.cashCents })
    }

    @Test fun theFourRangesAreAlwaysThereAndALongerOneKeepsItsWholeSpan() {
        assertEquals(listOf("1Y", "5Y", "10Y", "All"), NetWorthRange.entries.map { it.label })
        val first = LocalDate(2025, 6, 15)
        assertEquals(LocalDate(2021, 12, 10), FIVE_YEARS.windowStart(today, first), "five years back, before the first point")
        assertEquals(LocalDate(2016, 12, 10), TEN_YEARS.windowStart(today, first))
        assertEquals(LocalDate(2025, 12, 10), YEAR.windowStart(today, first))
        assertEquals(first, ALL.windowStart(today, first), "All starts at the first point")
        // The days with a line still start at the first point: nothing is drawn before it.
        val points = listOf(point(first, 1), point(LocalDate(2026, 3, 1), 2))
        for (range in listOf(FIVE_YEARS, TEN_YEARS, ALL)) assertEquals(first, netWorthSeries(points, range, today).first().date, "$range")
        assertEquals(LocalDate(2025, 12, 10), netWorthSeries(points, YEAR, today).first().date)
    }

    @Test fun aYearLabelIsLeftOutOnlyWhenItWouldOverlapAnother() {
        // The first date ends at 92 and the last starts at 500; each year is 52 wide and keeps 8 from its neighbours.
        assertEquals(listOf(null, 104, 221, null), fitLabels(92, 500, listOf(10f, 130f, 247f, 490f), List(4) { 52 }, 8))
        assertEquals(listOf(100), fitLabels(92, 500, listOf(126f), listOf(52), 8), "just the gap after the first date: it stays")
        assertEquals(listOf(null), fitLabels(92, 500, listOf(125f), listOf(52), 8), "a pixel closer: it would touch")
        assertEquals(listOf(0, null, 120), fitLabels(-100, 500, listOf(26f, 60f, 146f), List(3) { 52 }, 8), "only the one that overlaps goes")
    }

    /** The years [yearLabels] shows under a window from [first] to [last] on a chart [plot] wide, with their left edges. */
    private fun axis(first: LocalDate, last: LocalDate, plot: Int, width: Int, gap: Int): Map<Int, Int> {
        val years = (first.year..last.year).map { LocalDate(it, 1, 1) }.filter { it > first && it <= last }
        val lefts = yearLabels(years.map { it.year }, years.map { plot.toFloat() * first.daysUntil(it) / first.daysUntil(last) }, width, plot, gap)
        return years.indices.filter { lefts[it] != null }.associate { years[it].year to lefts[it]!! }
    }

    /** Every two labels at least [gap] apart, and the ones not moved in at an edge evenly spaced. */
    private fun assertEven(shown: Map<Int, Int>, width: Int, gap: Int) {
        val lefts = shown.values.toList()
        assertTrue(lefts.zipWithNext().all { (a, b) -> b - (a + width) >= gap }, "at least the gap apart: $shown")
        val inner = lefts.drop(1).dropLast(1).zipWithNext { a, b -> b - a }
        assertTrue(inner.isEmpty() || inner.max() - inner.min() <= 2, "evenly spaced: $shown")
    }

    @Test fun aLongWindowShowsYearsAloneEvenlySpacedAndAtLeastTheGapApart() {
        // 411 dp: 300 dp of chart at two pixels a dp, years 26 dp wide, 12 dp apart.
        val five = axis(LocalDate(2021, 12, 10), today, plot = 600, width = 52, gap = 24)
        assertEquals(listOf(2022, 2023, 2024, 2025, 2026), five.keys.toList())
        assertEven(five, 52, 24)
        val ten = axis(LocalDate(2016, 12, 10), today, plot = 600, width = 52, gap = 24)
        assertEquals(listOf(2018, 2020, 2022, 2024, 2026), ten.keys.toList(), "every two years: one would leave less than the gap")
        assertEven(ten, 52, 24)
        // 360 dp at 200 % text: less chart, and labels twice as wide.
        val tenLarge = axis(LocalDate(2016, 12, 10), today, plot = 380, width = 104, gap = 24)
        assertEquals(listOf(2020, 2025), tenLarge.keys.toList(), "every five years")
        assertEven(tenLarge, 104, 24)
        val fiveLarge = axis(LocalDate(2021, 12, 10), today, plot = 380, width = 104, gap = 24)
        assertEquals(listOf(2024, 2026), fiveLarge.keys.toList(), "every two years; 2022, moved in at the edge, would crowd 2024")
        assertEven(fiveLarge, 104, 24)
        assertEquals(listOf(2023), axis(LocalDate(2021, 3, 1), LocalDate(2023, 6, 1), plot = 40, width = 52, gap = 24).keys.toList(), "never blank")
    }

    @Test fun eachLineDrawsItsPartOfTheDay() {
        assertEquals(listOf(580L, 100, 500, -20), NetWorthLine.entries.map { it.cents(NetWorth(100, 500, -20)) })
        assertEquals(setOf(NetWorthLine.NET_WORTH), NetWorthLine.DEFAULT)
    }

    @Test fun theScaleHugsTheLinesWithRoundGridLinesInside() {
        val cases = listOf(3_200_000L to 4_590_070L, -93_908L to 4_590_070L, 1_000L to 98_000L, -7L to 3L, 12_345L to 12_399L, -9_999_999L to -1_000L, 0L to 1L)
        for ((low, high) in cases) {
            val scale = chartScale(low, high)
            val span = high - low
            assertTrue(scale.low <= low && scale.high >= high, "$low..$high: $scale")
            assertTrue(scale.high - scale.low <= span + span / 10 + 2, "$low..$high: the plotted span stays within about 10 % of the data's: $scale")
            assertTrue(scale.ticks.size in 1..4 && scale.ticks.all { it in scale.low..scale.high }, "$low..$high: $scale")
            if (low < 0 && high > 0) assertTrue(0L in scale.ticks, "zero when the amounts cross it: $scale")
        }
        assertEquals(listOf(3_500_000L, 4_000_000L, 4_500_000L), chartScale(3_200_000, 4_590_070).ticks, "35.000, 40.000 and 45.000 €")
        assertEquals(listOf(0L, 2_000_000L, 4_000_000L), chartScale(-93_908, 4_590_070).ticks, "a small loss doesn't stretch the axis down")
        val flat = chartScale(500_000, 500_000)
        assertEquals(500_000L, (flat.low + flat.high) / 2, "a line that never moves sits in the middle")
        assertTrue(flat.ticks.size in 2..4, "$flat")
    }

    @Test fun everyLineStandsOutFromTheCardInEveryTheme() {
        for (theme in ColorTheme.entries) for (dark in listOf(false, true)) {
            val scheme = theme.look(dark, wallpaper = null).scheme(dark || theme.darkOnly)
            for ((line, color) in netWorthLineColors(scheme)) {
                val a = color.luminance() + 0.05f
                val b = scheme.surfaceContainer.luminance() + 0.05f
                val contrast = maxOf(a, b) / minOf(a, b)
                assertTrue(contrast >= 3f, "$line in $theme ${if (dark) "dark" else "light"}: $contrast")
            }
        }
    }

    @Test fun theChartsDescriptionHasNoAmountWhileTheyAreHidden() {
        val days = netWorthSeries(listOf(point(LocalDate(2026, 12, 1), 100_000), point(today, 112_000)), ALL, today)
        val lines = setOf(NetWorthLine.NET_WORTH, NetWorthLine.CASH)
        val shown = netWorthDescription(days, lines, hidden = false)
        val hidden = netWorthDescription(days, lines, hidden = true)
        assertTrue("Net worth from ${Money.format(100_000)} to ${Money.format(112_000)}, up 12,0%" in shown, shown)
        assertTrue("Cash from ${Money.format(100_000)} to ${Money.format(112_000)}, up 12,0%" in shown, shown)
        assertFalse(Money.symbol() in hidden, hidden)
        assertTrue(hidden.endsWith(". Net worth up 12,0%. Cash up 12,0%"), hidden)
        assertEquals(shown.substringBefore(". "), hidden.substringBefore(". "), "the same days")
        assertFalse("Invested" in shown, "only the lines that are on")
    }

    @Test fun aLongLineDrawsTheLastDayOfEachPixelsShare() {
        assertEquals((3..7).toList(), drawnIndices(3, 7, 100), "all of them while they fit")
        assertEquals(listOf(0, 3, 7, 11), drawnIndices(0, 11, 3))
        val wide = drawnIndices(0, 3_651, 300)
        assertEquals(0, wide.first())
        assertEquals(3_651, wide.last())
        assertTrue(wide.size <= 301 && wide.zipWithNext().all { (a, b) -> a < b })
    }

    @Test fun theFourLinesKeepApartInEveryTheme() {
        for (theme in ColorTheme.entries) for (dark in listOf(false, true)) {
            val colors = netWorthLineColors(theme.look(dark, wallpaper = null).scheme(dark || theme.darkOnly)).values.toList()
            val hues = colors.mapNotNull { hueOf(it) }
            for ((i, a) in hues.withIndex()) for (b in hues.drop(i + 1)) {
                assertTrue(hueDistance(a, b) >= MIN_HUE_APART, "$theme ${if (dark) "dark" else "light"}: $hues")
            }
        }
    }
}
