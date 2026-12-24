package app.tasca.ui

import app.tasca.Features
import app.tasca.data.LedgerDao
import app.tasca.data.pillars
import app.tasca.domain.PillarPrefs
import app.tasca.domain.PillarsResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus

// The daily reminder's texts, the same on both phones, with the line the pillars add while one is out of range.

const val REMINDER_TITLE = "Have you recorded all of today's expenses?"

const val REMINDER_LINE = "Tap to check your day"

/** The reminder's text: the pillars' [alert] first while there is one, then the usual line. */
fun reminderBody(alert: String?): String = if (alert == null) REMINDER_LINE else "$alert\n$REMINDER_LINE"

/** Whether the daily reminder says how the pillars stand: the pillars, the daily reminder and its pillars line are all on. */
val Prefs.pillarAlertsOn: Boolean get() = Features.pillars && pillars && pillarAlerts && reminder

/** The pillars' line for a reminder shown on [today] with [prefs]; null while it is off, and while every pillar is in range. */
suspend fun LedgerDao.reminderAlert(prefs: Prefs, today: LocalDate): String? =
    if (!prefs.pillarAlertsOn) null else pillarAlert(pillars(today, prefs.pillarPrefs()).first(), prefs.hideAmounts)

/** The iPhone's daily reminder as it is booked: whether it is [on], at [minutes] after midnight, with the pillars' [alert]. */
data class ReminderBooking(val on: Boolean, val minutes: Int, val alert: String?)

/** How many reminders the iPhone books ahead: iOS keeps up to 64 waiting, and the reminder is Tasca's only one. */
const val REMINDERS_AHEAD = 60

/**
 * When the next [count] reminders come, one a day at [minutes] after midnight on the phone's clock: from today while
 * today's is still to come at [now], from tomorrow once it has.
 */
fun reminderTimes(now: LocalDateTime, minutes: Int, count: Int = REMINDERS_AHEAD): List<LocalDateTime> {
    val time = LocalTime(minutes / 60, minutes % 60)
    val first = if (time > now.time) now.date else now.date.plus(1, DateTimeUnit.DAY)
    return List(count) { LocalDateTime(first.plus(it, DateTimeUnit.DAY), time) }
}

/**
 * The reminder to book, again each time [prefs] or [days] change what it says or when. The pillars are worked out only
 * while their line is on ([pillarAlertsOn]); a change that leaves the booking as it was emits nothing.
 */
fun LedgerDao.reminderBookings(prefs: Flow<Prefs>, days: Flow<LocalDate>): Flow<ReminderBooking> =
    reminderBookings(prefs, days) { day, p -> pillars(day, p) }

/**
 * [reminderBookings], with the pillars from [pillars]. Pillars that can't be worked out leave the usual line, as on
 * Android, and never stop the reminder's own booking.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun reminderBookings(
    prefs: Flow<Prefs>, days: Flow<LocalDate>, pillars: (LocalDate, PillarPrefs) -> Flow<PillarsResult>,
): Flow<ReminderBooking> =
    combine(prefs.map { Wanted(it) }.distinctUntilChanged(), days, ::Pair).flatMapLatest { (w, day) ->
        val alerts = if (w.pillars == null) flowOf(null)
        else pillars(day, w.pillars).map<PillarsResult, String?> { pillarAlert(it, w.hidden) }.catch { emit(null) }
        alerts.map { ReminderBooking(w.on, w.minutes, it) }
    }.distinctUntilChanged()

/**
 * What of [Prefs] the reminder reads, so that a change to anything else books nothing again: the [currency] is in
 * the line's amounts. [pillars] is null while the line is off.
 */
private data class Wanted(val on: Boolean, val minutes: Int, val pillars: PillarPrefs?, val hidden: Boolean, val currency: String) {
    constructor(p: Prefs) : this(p.reminder, p.reminderMinutes, p.pillarPrefs().takeIf { p.pillarAlertsOn }, p.hideAmounts, p.currency)
}
