package app.tasca.domain

import app.tasca.data.Recurring
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

enum class Frequency(val label: String, val unit: String, private val step: DateTimeUnit.DateBased) {
    DAILY("Daily", "day", DateTimeUnit.DAY),
    WEEKLY("Weekly", "week", DateTimeUnit.WEEK),
    MONTHLY("Monthly", "month", DateTimeUnit.MONTH),
    YEARLY("Yearly", "year", DateTimeUnit.YEAR);

    /** Occurrence n counted from start, so a payment on the 31st lands on the 30th/28th without drifting afterwards. */
    fun occurrence(start: LocalDate, every: Int, n: Int): LocalDate = start.plus(every.toLong() * n, step)

    fun describe(every: Int): String = if (every == 1) label else "Every $every ${unit}s"

    /** The last day of the day, week, month or year that [date] is in, as Home's periods count them. */
    fun periodEnd(date: LocalDate): LocalDate = when (this) {
        DAILY -> date
        WEEKLY -> Period.of(PeriodKind.WEEK, date).end
        MONTHLY -> Period.of(PeriodKind.MONTH, date).end
        YEARLY -> Period.of(PeriodKind.YEAR, date).end
    }
}

/**
 * After a schedule edit, a new occurrence counts as already posted when it comes before the old next due date and
 * within what the last payment posted paid for: its whole cycle of the old schedule, such as the three months of a
 * quarterly one, or the day, week, month or year of the new schedule it fell in. So moving rent from the 1st to the
 * 5th never records the current month twice, moving it from the 5th to the 1st never skips the next one, and a yearly
 * payment made monthly starts after the year it paid for.
 * Resuming a paused payment also skips the occurrences missed while it was paused.
 */
fun alreadyPosted(original: Recurring?, updated: Recurring, today: LocalDate = today()): Int {
    if (original == null) return 0
    fun date(n: Int) = updated.frequency.occurrence(updated.startDate, updated.every, n)
    var n = 0
    if (original.posted > 0) {
        val lastPosted = original.frequency.occurrence(original.startDate, original.every, original.posted - 1)
        val cycleEnd = original.frequency.periodEnd(original.frequency.occurrence(lastPosted, 1, original.every - 1))
        val paidUpTo = maxOf(cycleEnd, updated.frequency.periodEnd(lastPosted))
        while (date(n) < original.nextDate && date(n) <= paidUpTo) n++
    }
    if (!original.active && updated.active) while (date(n) < today) n++
    return n
}
