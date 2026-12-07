package app.tasca

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import app.tasca.ui.Settings
import app.tasca.ui.get
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * The reminder is booked on its own, for the time picked in Settings, and only while it is on. Changing its time or
 * turning it off touches only the reminder: the 23:00 job that records regular payments stays booked as it was.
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
}
