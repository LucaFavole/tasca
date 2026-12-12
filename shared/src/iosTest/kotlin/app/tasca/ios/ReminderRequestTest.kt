package app.tasca.ios

import app.tasca.ui.DEFAULT_REMINDER_MINUTES
import app.tasca.ui.REMINDER_LINE
import app.tasca.ui.REMINDER_TITLE
import app.tasca.ui.ReminderBooking
import platform.UserNotifications.UNCalendarNotificationTrigger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The reminder's request as the iPhone books it. A request replaces a pending one with the same identifier, so a new
 * pillars line, booked with the same identifier and time, leaves one reminder that comes when it always did. A test
 * can't reach the notification center itself, which needs an app around it.
 */
class ReminderRequestTest {
    @Test fun aNewPillarsLineIsBookedAsTheSameReminderAtTheSameTime() {
        val usual = Reminder.request(22 * 60 + 30, null)
        val alert = Reminder.request(22 * 60 + 30, "Liquidity is under its target")
        assertEquals(usual.identifier, alert.identifier)
        for (request in listOf(usual, alert)) {
            val trigger = request.trigger as UNCalendarNotificationTrigger
            assertEquals(22L to 30L, trigger.dateComponents.hour to trigger.dateComponents.minute)
            assertTrue(trigger.repeats)
            assertEquals(REMINDER_TITLE, request.content.title)
            assertEquals(usual.content.categoryIdentifier, request.content.categoryIdentifier)
        }
        assertEquals(REMINDER_LINE, usual.content.body)
        assertEquals("Liquidity is under its target\n$REMINDER_LINE", alert.content.body)
    }

    @Test fun bookingAgainKeepsTheLastLineAndTimeAndTheYesTurnsItOn() {
        val last = ReminderBooking(on = false, minutes = 21 * 60, alert = "Liquidity is under its target")
        assertNull(Reminder.again(null, allowed = false), "nothing before the first booking")
        assertEquals(last, Reminder.again(last, allowed = false), "as the app comes back")
        assertEquals(last.copy(on = true), Reminder.again(last, allowed = true), "once notifications are allowed")
        assertEquals(ReminderBooking(true, DEFAULT_REMINDER_MINUTES, null), Reminder.again(null, allowed = true))
    }
}
