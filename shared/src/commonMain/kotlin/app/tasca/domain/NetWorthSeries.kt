package app.tasca.domain

import app.tasca.data.NetWorth
import app.tasca.data.NetWorthPoint
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.abs

/**
 * How far back the net worth chart looks: [years] before today, or every day recorded for [ALL]. Every range can be
 * picked whatever the points cover; one longer than them keeps its whole span, with no line before the first point.
 */
enum class NetWorthRange(val label: String, val years: Int?) {
    YEAR("1Y", 1), FIVE_YEARS("5Y", 5), TEN_YEARS("10Y", 10), ALL("All", null);

    /** The first day this range spans up to [today], when the first point is on [first]: it may come before it. */
    fun windowStart(today: LocalDate, first: LocalDate): LocalDate = years?.let { today.minus(it, DateTimeUnit.YEAR) } ?: first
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
 * Every day of [range] up to [today] that has a point or comes after one, each with its point or, on a day with none,
 * the last point before it. It starts on the range's first day, or on the first point when that is later: there is no
 * line before it. Points after [today] are left out, and with none on or before it the list is empty.
 */
fun netWorthSeries(points: List<NetWorthPoint>, range: NetWorthRange, today: LocalDate): List<NetWorthDay> {
    val known = points.filter { it.date <= today }.sortedBy { it.date }
    if (known.isEmpty()) return emptyList()
    val start = maxOf(range.windowStart(today, known.first().date), known.first().date)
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

/**
 * The days from [from] to [to] that a line [buckets] pixels wide draws: all of them while they fit, else the last day
 * of each pixel's share, so that a step a day with no point carried forward stays where it was. Always the first
 * and the last day.
 */
fun drawnIndices(from: Int, to: Int, buckets: Int): List<Int> {
    val count = to - from + 1
    if (count <= 0) return emptyList()
    if (count <= buckets.coerceAtLeast(1)) return (from..to).toList()
    val out = ArrayList<Int>(buckets + 1)
    out += from
    for (b in 0 until buckets) {
        val last = from + ((b + 1L) * count / buckets).toInt() - 1
        if (last > out.last()) out += last
    }
    return out
}

/**
 * The net worth line a home-screen widget draws: its [values] at their [positions] across the [range], from 0 on the
 * range's first day to 1 today, so that the line starts partway when the range is longer than the points, and the
 * [scale] it fits on, whose bottom and top are its only two ticks.
 */
data class WidgetSeries(val range: NetWorthRange, val positions: List<Float>, val values: List<Long>, val scale: ChartScale)

/**
 * The [days] of [netWorthSeries] over [range] up to [today] as a widget draws them: at most [max], the last of each
 * share kept, as the Stats card draws them, so a widget file stays small. Null with no days.
 */
fun widgetSeries(days: List<NetWorthDay>, range: NetWorthRange, today: LocalDate, max: Int = WIDGET_POINTS): WidgetSeries? {
    if (days.isEmpty()) return null
    val from = range.windowStart(today, days.first().date)
    val span = from.daysUntil(today)
    // One share fewer than the days kept, since the first day is kept on top of the last of each share.
    val shown = drawnIndices(0, days.lastIndex, max - 1)
    val values = shown.map { days[it].figures.netWorthCents }
    // A range that is only today puts its one day at the right, where today is on any other.
    val positions = shown.map { if (span == 0) 1f else from.daysUntil(days[it].date).toFloat() / span }
    return WidgetSeries(range, positions, values, widgetScale(values.min(), values.max()))
}

/** How many days a widget's line keeps at most: about one per point of its width. */
const val WIDGET_POINTS = 90

/**
 * The scale of a widget's line for amounts from [low] to [high]. A widget writes only its bottom and top, so both are
 * round: multiples of 1, 2, 2.5 or 5 times a power of ten euros, the smallest such step that spans the amounts in at
 * most six steps, with the twentieth of room [chartScale] adds on each side. That room stops at zero, so that amounts
 * all above it or all below it don't get a scale past it. A line that never moves sits in the middle.
 */
fun widgetScale(low: Long, high: Long): ChartScale {
    val pad = if (high == low) maxOf(maxOf(abs(low), abs(high)) / 20, 100L) else maxOf((high - low) / 20, 1L)
    val bottom = if (low >= 0 && high > low) maxOf(low - pad, 0) else low - pad
    val top = if (high <= 0 && high > low) minOf(high + pad, 0) else high + pad
    var magnitude = 100L
    while (true) {
        for (mantissa in listOf(10L, 20L, 25L, 50L)) {
            val step = magnitude * mantissa / 10
            val from = bottom.floorDiv(step) * step
            val to = -(-top).floorDiv(step) * step
            if ((to - from) / step <= 6) return ChartScale(from, to, listOf(from, to))
        }
        magnitude *= 10
    }
}
