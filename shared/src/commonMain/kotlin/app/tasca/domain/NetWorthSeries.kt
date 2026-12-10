package app.tasca.domain

import app.tasca.data.NetWorth
import app.tasca.data.NetWorthPoint
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.abs

/** How far back the net worth chart looks: [years] before today, or every day recorded for [ALL]. */
enum class NetWorthRange(val label: String, val years: Int?) {
    YEAR("1Y", 1), FIVE_YEARS("5Y", 5), TEN_YEARS("10Y", 10), ALL("All", null);

    /** The first day this range shows up to [today], when the first point is on [first]. */
    fun start(today: LocalDate, first: LocalDate): LocalDate = years?.let { maxOf(first, today.minus(it, DateTimeUnit.YEAR)) } ?: first

    companion object {
        /**
         * The ranges to offer for points recorded since [first]: a range only when the points reach further back than
         * it, so that it never shows the same days as All, and All always.
         */
        fun offered(first: LocalDate?, today: LocalDate): List<NetWorthRange> =
            entries.filter { r -> r.years == null || (first != null && first < today.minus(r.years, DateTimeUnit.YEAR)) }
    }
}

/** A line of the net worth chart and the part of a day's [NetWorth] it draws. */
enum class NetWorthLine(val cents: (NetWorth) -> Long) {
    NET_WORTH({ it.netWorthCents }), CASH({ it.cashCents }), INVESTED({ it.investedCents }), GAIN({ it.gainCents });

    companion object {
        /** The lines shown until the user picks others. */
        val DEFAULT: Set<NetWorthLine> = setOf(NET_WORTH)
    }
}

/**
 * The chart's vertical scale: from [low] to [high], the lowest and highest amount drawn with a little room around them,
 * and the [ticks], round amounts inside that the grid lines and their labels mark.
 */
data class ChartScale(val low: Long, val high: Long, val ticks: List<Long>)

/**
 * The scale for amounts from [low] to [high]: a twentieth of their span added on each side, so that the lines use the
 * whole height, and grid lines at multiples of 1, 2, 2.5 or 5 times a power of ten euros, the smallest step that
 * gives at most four of them. Zero is one of them whenever the amounts cross it. A line that never moves gets room
 * around it, so that it sits in the middle.
 */
fun chartScale(low: Long, high: Long): ChartScale {
    val pad = if (high == low) maxOf(maxOf(abs(low), abs(high)) / 20, 100L) else maxOf((high - low) / 20, 1L)
    val from = low - pad
    val to = high + pad
    var magnitude = 100L
    while (true) {
        for (mantissa in listOf(10L, 20L, 25L, 50L)) {
            val step = magnitude * mantissa / 10
            val first = -(-from).floorDiv(step)
            val last = to.floorDiv(step)
            if (last - first + 1 <= 4) return ChartScale(from, to, (first..last).map { it * step })
        }
        magnitude *= 10
    }
}

/** One day of the chart: the point stored for [date], or the last one before it. */
data class NetWorthDay(val date: LocalDate, val figures: NetWorth)

/**
 * Every day of [range] up to [today], each with its point or, on a day with none, the last point before it. It starts
 * on the range's first day, or on the first point when that is later. Points after [today] are left out, and with
 * none on or before it the list is empty.
 */
fun netWorthSeries(points: List<NetWorthPoint>, range: NetWorthRange, today: LocalDate): List<NetWorthDay> {
    val known = points.filter { it.date <= today }.sortedBy { it.date }
    if (known.isEmpty()) return emptyList()
    val start = range.start(today, known.first().date)
    var at = known.indexOfLast { it.date <= start }
    val days = ArrayList<NetWorthDay>()
    var day = start
    while (day <= today) {
        while (at + 1 < known.size && known[at + 1].date <= day) at++
        days += NetWorthDay(day, known[at].figures)
        day = day.plus(1, DateTimeUnit.DAY)
    }
    return days
}
