package app.tasca

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import app.tasca.data.Account
import app.tasca.data.Ledger
import app.tasca.data.get
import app.tasca.domain.Money
import app.tasca.domain.PillarTargets
import app.tasca.domain.Target
import app.tasca.ui.REMINDER_LINE
import app.tasca.ui.Settings
import app.tasca.ui.get
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.TimeZone

/**
 * The reminder is an alarm of its own, booked for the time picked in Settings in the phone's time zone, and only while
 * it is on. Changing its time or turning it off touches only the reminder: the 23:00 job that records regular payments
 * stays booked as it was. That job carries the day it was booked for, so a run held past midnight still takes that
 * day's net worth point. The alarm comes in Doze too, and at its exact time while the phone allows exact alarms.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34])
class DailyJobsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var work: WorkManager
    private val alarms get() = shadowOf(context.getSystemService(AlarmManager::class.java))

    /** A WorkManager of the test's own, which books jobs and leaves them waiting. */
    @Before fun startWorkManager() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
        work = WorkManager.getInstance(context)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    private fun waiting(name: String) = work.getWorkInfosForUniqueWork(name).get().filter { it.state == WorkInfo.State.ENQUEUED }
    private fun booked(name: String) = waiting(name).single()
    private fun shown() = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.size

    /** The reminder's alarms: one while it is on, none while it is off. */
    private fun reminderAlarms() = alarms.scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == Reminder.FIRE }
    private fun reminderAlarm() = reminderAlarms().single()

    /** When the reminder's alarm rings, on the clock of [zone]. */
    private fun ringsAt(zone: ZoneId = ZoneId.systemDefault()): ZonedDateTime = Instant.ofEpochMilli(reminderAlarm().triggerAtMs).atZone(zone)

    /** Sends [action] as the phone does, and waits for the receiver to be [done]. */
    private fun phoneSends(action: String, done: () -> Boolean) {
        context.sendBroadcast(Intent(action).setPackage(context.packageName))
        shadowOf(Looper.getMainLooper()).idle()
        val end = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < end) { "$action changed nothing" }
            Thread.sleep(20)
        }
    }

    @Test fun changingTheReminderTimeMovesTheReminderAndLeavesThePaymentsJobAlone() = runBlocking {
        Settings.get(context).update { it.copy(reminder = true, reminderMinutes = 23 * 60) }
        Daily.schedule(context)
        Reminder.schedule(context, keep = true)
        val payments = booked("daily")
        val first = ringsAt()
        assertEquals(LocalTime.of(23, 0), first.toLocalTime())
        assertTrue("within the next day", first.isAfter(ZonedDateTime.now()) && first.isBefore(ZonedDateTime.now().plusDays(1)))

        // Booking again, as every launch does, keeps both, even with a new time, which only Settings books.
        Settings.get(context).update { it.copy(reminderMinutes = 11 * 60) }
        Daily.schedule(context)
        Reminder.schedule(context, keep = true)
        assertEquals(payments.id, booked("daily").id)
        assertEquals(first, ringsAt())

        // The new time, booked from Settings: the reminder moves to 11:00, and the payments job stays as it was.
        Reminder.schedule(context)
        assertEquals(LocalTime.of(11, 0), ringsAt().toLocalTime())
        assertEquals("the payments job is the one booked before", payments.id, booked("daily").id)
    }

    @Test fun turningTheReminderOffRemovesItsAlarmAndItStaysOff() = runBlocking {
        val settings = Settings.get(context)
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        settings.update { it.copy(reminder = true, reminderMinutes = 23 * 60) }
        Daily.schedule(context)
        Reminder.schedule(context, keep = true)
        val payments = booked("daily")
        reminderAlarm()

        settings.update { it.copy(reminder = false) }
        Reminder.schedule(context)
        assertEquals("off, no reminder waits", 0, reminderAlarms().size)
        assertEquals("the payments job is the one booked before", payments.id, booked("daily").id)

        // A new time while it is off books nothing, and neither does the next launch, as after a restart of the phone.
        settings.update { it.copy(reminderMinutes = 11 * 60) }
        Reminder.schedule(context)
        assertEquals(0, reminderAlarms().size)
        Reminder.schedule(context, keep = true)
        assertEquals(0, reminderAlarms().size)

        // An alarm that rang as it was turned off shows nothing and books no next one.
        val before = shown()
        Reminder.fire(context)
        assertEquals("off, no notification", before, shown())
        assertEquals(0, reminderAlarms().size)

        // On again: booked for the time it kept, and the alarm shows the notification and books the next one.
        settings.update { it.copy(reminder = true) }
        Reminder.schedule(context)
        assertEquals(LocalTime.of(11, 0), ringsAt().toLocalTime())
        Reminder.fire(context)
        assertEquals("on, the notification shows", before + 1, shown())
        assertEquals("the next reminder waits for 11:00", LocalTime.of(11, 0), ringsAt().toLocalTime())
    }

    /** A new time zone moves the reminder to the picked time on the new clock. */
    @Test fun theReminderKeepsItsTimeOnTheClockOfANewTimeZone() = runBlocking {
        val zone = TimeZone.getDefault()
        val rome = ZoneId.of("Europe/Rome")
        val newYork = ZoneId.of("America/New_York")
        try {
            TimeZone.setDefault(TimeZone.getTimeZone(rome))
            Settings.get(context).update { it.copy(reminder = true, reminderMinutes = 21 * 60) }
            Reminder.schedule(context)
            assertEquals(LocalTime.of(21, 0), ringsAt(rome).toLocalTime())

            TimeZone.setDefault(TimeZone.getTimeZone(newYork))
            phoneSends(Intent.ACTION_TIMEZONE_CHANGED) { ringsAt(newYork).toLocalTime() == LocalTime.of(21, 0) }
            assertEquals(1, reminderAlarms().size)
        } finally {
            TimeZone.setDefault(zone)
        }
    }

    @Test fun aRestartOfThePhoneBooksTheReminderAgain() = runBlocking {
        // Alarms don't outlive a restart: on, with nothing booked.
        Settings.get(context).update { it.copy(reminder = true, reminderMinutes = 21 * 60) }
        assertEquals(0, reminderAlarms().size)
        phoneSends(Intent.ACTION_BOOT_COMPLETED) { reminderAlarms().isNotEmpty() }
        assertEquals(LocalTime.of(21, 0), ringsAt().toLocalTime())
    }

    /** Both come in Doze. Without exact alarms Android may hold the reminder up to about an hour; once allowed, it is exact. */
    @Test fun theReminderIsExactOnlyWhileThePhoneAllowsIt() = runBlocking {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        Settings.get(context).update { it.copy(reminder = true, reminderMinutes = 21 * 60) }
        assertFalse(Reminder.exact(context))
        Reminder.schedule(context)
        assertTrue(reminderAlarm().isAllowWhileIdle)
        assertNotEquals("not exact", ShadowAlarmManager.WINDOW_EXACT, reminderAlarm().windowLengthMs)

        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        assertTrue(Reminder.exact(context))
        phoneSends(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED) { reminderAlarm().windowLengthMs == ShadowAlarmManager.WINDOW_EXACT }
        assertTrue(reminderAlarm().isAllowWhileIdle)
        assertEquals(LocalTime.of(21, 0), ringsAt().toLocalTime())
    }

    /** With the permission granted, Tasca's notifications turned off in the phone's settings, or the reminder's channel blocked there, show nothing. */
    @Test fun nothingShowsWhileThePhonesSettingsBlockTheReminder() = runBlocking {
        val manager = context.getSystemService(NotificationManager::class.java)
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Settings.get(context).update { it.copy(reminder = true) }

        shadowOf(manager).setNotificationsEnabled(false)
        assertFalse("Tasca's notifications are off", Reminder.allowed(context))
        Reminder.fire(context)
        assertEquals(0, shown())
        assertEquals("the next one is booked all the same", 1, reminderAlarms().size)

        shadowOf(manager).setNotificationsEnabled(true)
        assertTrue(Reminder.allowed(context))
        Reminder.fire(context)
        assertEquals(1, shown())

        // The user blocks the channel the first reminder made, the only one Tasca has.
        manager.cancelAll()
        manager.notificationChannels.single().importance = NotificationManager.IMPORTANCE_NONE
        assertFalse("the reminder's channel is blocked", Reminder.allowed(context))
        Reminder.fire(context)
        assertEquals(0, shown())
    }

    /** The reminder as the last alarm showed it: its folded line, and its unfolded text when it has one. */
    private fun reminderText(): Pair<String?, String?> {
        val extras = shadowOf(context.getSystemService(NotificationManager::class.java)).getNotification(Reminder.ID).extras
        return extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() to extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
    }

    @Test fun theReminderLeadsWithThePillarsLineWhileItIsOn() = runBlocking {
        val settings = Settings.get(context)
        val ledger = Ledger.get(context)
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        // 1.000 € a month typed: Liquidity aims at 3.000 € and Main holds 1.000 €; the emergency fund aims at nothing.
        ledger.eraseAll()
        ledger.saveAccount(Account(name = "Main", color = 0, initialCents = 1_000_00))
        val line = "Liquidity is ${Money.format(2_000_00, true)} under its target"
        try {
            settings.update {
                it.copy(
                    reminder = true, pillars = true, pillarAlerts = true, pillarSpending = 1_000_00,
                    pillarTargets = PillarTargets(emergency = Target.Amount(0)),
                )
            }
            Reminder.fire(context)
            assertEquals(line to "$line\n$REMINDER_LINE", reminderText())

            settings.update { it.copy(hideAmounts = true) }
            Reminder.fire(context)
            assertEquals("Liquidity is under its target", reminderText().first)

            settings.update { it.copy(pillarAlerts = false) }
            Reminder.fire(context)
            assertEquals("off, the reminder is as it always was", REMINDER_LINE to null, reminderText())

            // Pillars that can't be worked out still leave the reminder, as it always was, and the next one booked.
            settings.update { it.copy(pillarAlerts = true) }
            context.getSystemService(NotificationManager::class.java).cancelAll()
            Reminder.fire(context) { error("no pillars") }
            assertEquals("the pillars failed", REMINDER_LINE to null, reminderText())
            assertEquals(1, reminderAlarms().size)
        } finally {
            settings.update { it.copy(hideAmounts = false, pillars = false, pillarAlerts = false, pillarSpending = null, pillarTargets = PillarTargets()) }
            ledger.eraseAll()
            ledger.ensureSeeded()
        }
    }

    @Test fun theDailyJobKeepsTheDayItWasBookedFor() {
        val evening = ZonedDateTime.of(2026, 12, 10, 22, 0, 0, 0, ZoneId.of("Europe/Rome"))
        val booked = Daily.input(evening)
        assertEquals("held past midnight by Doze", LocalDate(2026, 12, 10), Daily.bookedDay(booked, LocalDate(2026, 12, 11)))
        assertEquals("on time", LocalDate(2026, 12, 10), Daily.bookedDay(booked, LocalDate(2026, 12, 10)))
        assertEquals(
            "booked after 23:00, for the next one",
            LocalDate(2026, 12, 11), Daily.bookedDay(Daily.input(evening.withHour(23).withMinute(30)), LocalDate(2026, 12, 11)),
        )
        assertEquals("a run booked before the day was carried", LocalDate(2026, 12, 11), Daily.bookedDay(Data.EMPTY, LocalDate(2026, 12, 11)))
        assertEquals("never a day still to come", LocalDate(2026, 12, 9), Daily.bookedDay(booked, LocalDate(2026, 12, 9)))
    }
}
