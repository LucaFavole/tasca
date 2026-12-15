package app.tasca

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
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
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

/**
 * The reminder is booked on its own, for the time picked in Settings, and only while it is on. Changing its time or
 * turning it off touches only the reminder: the 23:00 job that records regular payments stays booked as it was. That
 * job carries the day it was booked for, so a run held past midnight still takes that day's net worth point.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34])
class DailyJobsTest {
    private val day = 24 * 60 * 60 * 1000L
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var work: WorkManager

    /** A WorkManager of the test's own, which books jobs and leaves them waiting. */
    @Before fun startWorkManager() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
        work = WorkManager.getInstance(context)
    }

    private fun waiting(name: String) = work.getWorkInfosForUniqueWork(name).get().filter { it.state == WorkInfo.State.ENQUEUED }
    private fun booked(name: String) = waiting(name).single()
    private fun shown() = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.size

    @Test fun changingTheReminderTimeMovesTheReminderAndLeavesThePaymentsJobAlone() = runBlocking {
        Settings.get(context).update { it.copy(reminder = true, reminderMinutes = 23 * 60) }
        Daily.schedule(context)
        Reminder.schedule(context)
        val payments = booked("daily")
        val reminder = booked(Reminder.WORK)
        assertTrue("both wait for the same 23:00", abs(payments.initialDelayMillis - reminder.initialDelayMillis) < 60_000)

        // Booking again, as every launch does, keeps both.
        Daily.schedule(context)
        Reminder.schedule(context)
        assertEquals(payments.id, booked("daily").id)
        assertEquals(reminder.id, booked(Reminder.WORK).id)

        // A new time, 12 hours from 23:00: the reminder is booked again, about 12 hours apart from the payments job.
        Settings.get(context).update { it.copy(reminderMinutes = 11 * 60) }
        Reminder.schedule(context, ExistingWorkPolicy.REPLACE)
        val moved = booked(Reminder.WORK)
        assertNotEquals(reminder.id, moved.id)
        assertTrue("the reminder waits for 11:00", abs(abs(moved.initialDelayMillis - payments.initialDelayMillis) - day / 2) < 60_000)
        assertEquals("the payments job is the one booked before", payments.id, booked("daily").id)
    }

    @Test fun turningTheReminderOffRemovesItsJobAndItStaysOff() = runBlocking {
        val settings = Settings.get(context)
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        settings.update { it.copy(reminder = true, reminderMinutes = 23 * 60) }
        Daily.schedule(context)
        Reminder.schedule(context)
        val payments = booked("daily")
        booked(Reminder.WORK)

        settings.update { it.copy(reminder = false) }
        Reminder.schedule(context, ExistingWorkPolicy.REPLACE)
        assertEquals("off, no reminder waits", 0, waiting(Reminder.WORK).size)
        assertEquals("the payments job is the one booked before", payments.id, booked("daily").id)

        // A new time while it is off books nothing, and neither does the next launch, as after a restart of the phone.
        settings.update { it.copy(reminderMinutes = 11 * 60) }
        Reminder.schedule(context, ExistingWorkPolicy.REPLACE)
        assertEquals(0, waiting(Reminder.WORK).size)
        Reminder.schedule(context)
        assertEquals(0, waiting(Reminder.WORK).size)

        // A run that had already started when it was turned off shows nothing and books no next one.
        val before = shown()
        assertEquals(ListenableWorker.Result.success(), TestListenableWorkerBuilder<ReminderWorker>(context).build().doWork())
        assertEquals("off, no notification", before, shown())
        assertEquals(0, waiting(Reminder.WORK).size)

        // On again: booked for the time it kept, and a run shows the notification and books the next one.
        settings.update { it.copy(reminder = true) }
        Reminder.schedule(context, ExistingWorkPolicy.REPLACE)
        val back = booked(Reminder.WORK)
        assertTrue("the reminder waits for 11:00", abs(abs(back.initialDelayMillis - payments.initialDelayMillis) - day / 2) < 60_000)
        assertEquals(ListenableWorker.Result.success(), TestListenableWorkerBuilder<ReminderWorker>(context).build().doWork())
        assertEquals("on, the notification shows", before + 1, shown())
        assertTrue("a next reminder waits", waiting(Reminder.WORK).isNotEmpty())
    }

    /** With the permission granted, Tasca's notifications turned off in the phone's settings, or the reminder's channel blocked there, show nothing. */
    @Test fun nothingShowsWhileThePhonesSettingsBlockTheReminder() = runBlocking {
        val manager = context.getSystemService(NotificationManager::class.java)
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Settings.get(context).update { it.copy(reminder = true) }
        suspend fun fire() = assertEquals(ListenableWorker.Result.success(), TestListenableWorkerBuilder<ReminderWorker>(context).build().doWork())

        shadowOf(manager).setNotificationsEnabled(false)
        assertFalse("Tasca's notifications are off", Reminder.allowed(context))
        fire()
        assertEquals(0, shown())

        shadowOf(manager).setNotificationsEnabled(true)
        assertTrue(Reminder.allowed(context))
        fire()
        assertEquals(1, shown())

        // The user blocks the channel the first reminder made, the only one Tasca has.
        manager.cancelAll()
        manager.notificationChannels.single().importance = NotificationManager.IMPORTANCE_NONE
        assertFalse("the reminder's channel is blocked", Reminder.allowed(context))
        fire()
        assertEquals(0, shown())
    }

    /** The reminder as the last run showed it: its folded line, and its unfolded text when it has one. */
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
        suspend fun fire() = assertEquals(ListenableWorker.Result.success(), TestListenableWorkerBuilder<ReminderWorker>(context).build().doWork())
        try {
            settings.update {
                it.copy(
                    reminder = true, pillars = true, pillarAlerts = true, pillarSpending = 1_000_00,
                    pillarTargets = PillarTargets(emergency = Target.Amount(0)),
                )
            }
            fire()
            assertEquals(line to "$line\n$REMINDER_LINE", reminderText())

            settings.update { it.copy(hideAmounts = true) }
            fire()
            assertEquals("Liquidity is under its target", reminderText().first)

            settings.update { it.copy(pillarAlerts = false) }
            fire()
            assertEquals("off, the reminder is as it always was", REMINDER_LINE to null, reminderText())

            // Pillars that can't be worked out still leave the reminder, as it always was.
            settings.update { it.copy(pillarAlerts = true) }
            context.getSystemService(NotificationManager::class.java).cancelAll()
            val broken = object : WorkerFactory() {
                override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
                    ReminderWorker(appContext, workerParameters) { error("no pillars") }
            }
            assertEquals(ListenableWorker.Result.success(), TestListenableWorkerBuilder<ReminderWorker>(context).setWorkerFactory(broken).build().doWork())
            assertEquals("the pillars failed", REMINDER_LINE to null, reminderText())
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
