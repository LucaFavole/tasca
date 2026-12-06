package app.tasca

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** When the daily job and the reminder are booked for: the next time the clock shows their time. */
class NextAtTest {
    private val rome = ZoneId.of("Europe/Rome")
    private fun at(day: Int, hour: Int, minute: Int) = ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, rome)

    @Test fun aTimeStillToComeIsToday() {
        assertEquals(at(6, 23, 0), nextAt(at(6, 22, 59), LocalTime.of(23, 0)))
        assertEquals(at(6, 21, 30), nextAt(at(6, 8, 0), LocalTime.of(21, 30)))
    }

    @Test fun aTimeThatHasComeIsTomorrow() {
        assertEquals(at(7, 23, 0), nextAt(at(6, 23, 0), LocalTime.of(23, 0)))
        assertEquals(at(7, 7, 5), nextAt(at(6, 22, 0), LocalTime.of(7, 5)))
    }
}
