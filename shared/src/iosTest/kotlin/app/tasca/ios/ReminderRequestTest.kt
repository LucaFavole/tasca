package app.tasca.ios

import app.tasca.ui.DEFAULT_REMINDER_MINUTES
import app.tasca.ui.REMINDERS_AHEAD
import app.tasca.ui.REMINDER_LINE
import app.tasca.ui.REMINDER_TITLE
import app.tasca.ui.ReminderBooking
import kotlinx.datetime.LocalDateTime
import platform.UserNotifications.UNCalendarNotificationTrigger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/**
 * The reminders' requests as the iPhone books them: one a day, each for its own date, since iOS shows a request as it
 * was booked. A request replaces a pending one with the same identifier, so booking again, with a new pillars line or
 * on a later day, leaves one reminder a day. A test can't reach the notification center itself, which needs an app
 * around it.
 */
class ReminderRequestTest {
    @Test fun eachDayHasARequestOfItsOwnAndOnlyTheNextIsLedByThePillarsLine() {
        val line = "Liquidity is under its target"
        val requests = Reminder.requests(22 * 60 + 30, line, LocalDateTime(2026, 12, 30, 23, 0))
        assertEquals(REMINDERS_AHEAD, requests.size)
        val dates = requests.map {
            val trigger = it.trigger as UNCalendarNotificationTrigger
            assertFalse(trigger.repeats)
            assertEquals(REMINDER_TITLE, it.content.title)
            assertEquals("reminder", it.content.categoryIdentifier)
            trigger.dateComponents.let { d -> listOf(d.year, d.month, d.day, d.hour, d.minute) }
        }
        assertEquals(listOf(2026L, 12L, 31L, 22L, 30L), dates[0], "today's has come")
        assertEquals(listOf(2027L, 1L, 1L, 22L, 30L), dates[1])
        assertEquals("$line\n$REMINDER_LINE", requests[0].content.body)
        assertEquals(listOf(REMINDER_LINE), requests.drop(1).map { it.content.body }.distinct())

        // Booked again the next day, with no line: the same identifiers, each moved on by a day.
        val again = Reminder.requests(22 * 60 + 30, null, LocalDateTime(2026, 12, 31, 9, 0))
        assertEquals(requests.map { it.identifier }, again.map { it.identifier })
        assertEquals(REMINDERS_AHEAD, requests.map { it.identifier }.distinct().size)
        assertEquals(REMINDER_LINE, again[0].content.body)
        assertEquals(31L, (again[0].trigger as UNCalendarNotificationTrigger).dateComponents.day)
    }

    @Test fun bookingAgainKeepsTheLastLineAndTimeAndTheYesTurnsItOn() {
        val last = ReminderBooking(on = false, minutes = 21 * 60, alert = "Liquidity is under its target")
        assertNull(Reminder.again(null, allowed = false), "nothing before the first booking")
        assertEquals(last, Reminder.again(last, allowed = false), "as the app comes back")
        assertEquals(last.copy(on = true), Reminder.again(last, allowed = true), "once notifications are allowed")
        assertEquals(ReminderBooking(true, DEFAULT_REMINDER_MINUTES, null), Reminder.again(null, allowed = true))
    }
}
