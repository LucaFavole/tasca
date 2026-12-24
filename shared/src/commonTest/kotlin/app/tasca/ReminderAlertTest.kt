package app.tasca

import app.tasca.data.Account
import app.tasca.data.Holding
import app.tasca.domain.Money
import app.tasca.domain.PillarTargets
import app.tasca.domain.Target
import app.tasca.ui.Prefs
import app.tasca.ui.REMINDERS_AHEAD
import app.tasca.ui.REMINDER_LINE
import app.tasca.ui.ReminderBooking
import app.tasca.ui.reminderAlert
import app.tasca.ui.reminderBody
import app.tasca.ui.reminderBookings
import app.tasca.ui.reminderTimes
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The line the daily reminder adds about the pillars: only while the pillars, the reminder and the line are all on,
 * and, on iPhone, booked again only when it or the reminder's time changes. Amounts are made up.
 */
class ReminderAlertTest {
    private val ledger = inMemoryLedger()
    private val today = LocalDate(2026, 12, 12)

    @AfterTest fun close() {
        ledger.close()
        Features.pillars = true
        Money.currency = "EUR"
    }

    /**
     * 1.000 € a month typed, so Liquidity aims at 3.000 €; the emergency fund aims at nothing, so that Main's 1.000 €
     * leaves only Liquidity out of range, 2.000 € under.
     */
    private val on = Prefs(
        reminder = true, pillars = true, pillarAlerts = true, pillarSpending = 1_000_00,
        pillarTargets = PillarTargets(emergency = Target.Amount(0)),
    )
    private val line = "Liquidity is ${Money.format(2_000_00, true)} under its target"

    private suspend fun main() = ledger.saveAccount(Account(name = "Main", color = 0, initialCents = 1_000_00))

    @Test fun theLineComesOnlyWhileThePillarsTheReminderAndTheLineAreAllOn() = runTest {
        main()
        assertEquals(line, ledger.dao.reminderAlert(on, today))
        assertEquals("Liquidity is under its target", ledger.dao.reminderAlert(on.copy(hideAmounts = true), today))
        for (off in listOf(on.copy(reminder = false), on.copy(pillars = false), on.copy(pillarAlerts = false))) {
            assertNull(ledger.dao.reminderAlert(off, today), off.toString())
        }
        Features.pillars = false
        assertNull(ledger.dao.reminderAlert(on, today), "with the pillars built out of the app")
    }

    @Test fun theLineComesFirstAndTheUsualLineStays() {
        assertEquals(REMINDER_LINE, reminderBody(null))
        assertEquals("$line\n$REMINDER_LINE", reminderBody(line))
    }

    @Test fun theIphonesReminderIsBookedAgainOnlyWhenWhatItSaysOrItsTimeChanges() = runTest {
        main()
        val prefs = MutableStateFlow(on)
        val days = MutableStateFlow(today)
        val seen = MutableStateFlow(emptyList<ReminderBooking>())
        // Room answers on threads of its own, so this waits by the clock.
        withContext(Dispatchers.Default) {
            val job = launch { ledger.dao.reminderBookings(prefs, days).collect { b -> seen.update { it + b } } }
            suspend fun after(n: Int) = withTimeout(5_000) { seen.first { it.size >= n } }
            suspend fun settle() = delay(500)

            assertEquals(listOf(ReminderBooking(true, 23 * 60, line)), after(1))
            // A setting the reminder doesn't read, and new data that leaves the line as it was, book nothing.
            prefs.update { it.copy(theme = ThemeMode.DARK) }
            settle()
            ledger.dao.upsertHolding(Holding(accountId = ledger.dao.accounts().single().id, symbol = "VWCE.DE", name = "All-World", quantity = 1.0, investedCents = 0))
            settle()
            assertEquals(1, seen.value.size, seen.value.toString())

            // A new currency is in the line's amount, as the app sets it before saving it.
            Money.currency = "USD"
            prefs.update { it.copy(currency = "USD") }
            assertEquals(ReminderBooking(true, 23 * 60, "Liquidity is ${Money.format(2_000_00, true)} under its target"), after(2)[1])
            prefs.update { it.copy(hideAmounts = true) }
            assertEquals(ReminderBooking(true, 23 * 60, "Liquidity is under its target"), after(3)[2])
            // Money in Main fills Liquidity: the line goes, and the usual reminder is booked.
            ledger.saveAccount(ledger.dao.accounts().single().copy(initialCents = 3_000_00))
            assertEquals(ReminderBooking(true, 23 * 60, null), after(4)[3])
            // Off with nothing to say leaves the booking as it was; a new time books again.
            prefs.update { it.copy(pillarAlerts = false) }
            settle()
            prefs.update { it.copy(reminderMinutes = 21 * 60) }
            assertEquals(listOf(ReminderBooking(true, 21 * 60, null)), after(5).drop(4))
            job.cancel()
        }
    }

    @Test fun pillarsThatCantBeWorkedOutLeaveTheUsualReminderBooked() = runTest {
        val broken = reminderBookings(MutableStateFlow(on), MutableStateFlow(today)) { _, _ -> flow { throw IllegalStateException("no pillars") } }
        assertEquals(ReminderBooking(true, 23 * 60, null), broken.first())
    }

    /** The iPhone books the reminders ahead, one a day: from today while today's is still to come. */
    @Test fun theRemindersBookedAheadStartWithTheNextToCome() {
        val evening = 21 * 60 + 30
        val before = reminderTimes(LocalDateTime(2026, 2, 27, 21, 29), evening)
        assertEquals(REMINDERS_AHEAD, before.size)
        assertEquals(
            "through the end of February and on, one a day",
            listOf(LocalDateTime(2026, 2, 27, 21, 30), LocalDateTime(2026, 2, 28, 21, 30), LocalDateTime(2026, 3, 1, 21, 30)),
            before.take(3),
        )
        assertEquals(LocalDateTime(2026, 4, 27, 21, 30), before.last())
        assertEquals("today's has come", LocalDateTime(2026, 2, 28, 21, 30), reminderTimes(LocalDateTime(2026, 2, 27, 21, 30), evening).first())
        assertEquals(
            "into the new year",
            listOf(LocalDateTime(2026, 12, 31, 0, 5), LocalDateTime(2027, 1, 1, 0, 5)),
            reminderTimes(LocalDateTime(2026, 12, 30, 23, 0), 5, count = 2),
        )
    }
}
