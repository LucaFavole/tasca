package app.tasca

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.tasca.ui.Settings
import app.tasca.ui.get
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * The reminder is booked on its own, for the time picked in Settings, and changing that time moves only the reminder:
 * the 23:00 job that records regular payments stays booked as it was.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34])
class DailyJobsTest {
    private val day = 24 * 60 * 60 * 1000L

    @Test fun changingTheReminderTimeMovesTheReminderAndLeavesThePaymentsJobAlone() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        if (!WorkManager.isInitialized()) WorkManager.initialize(context, Configuration.Builder().build())
        val work = WorkManager.getInstance(context)
        fun booked(name: String) = work.getWorkInfosForUniqueWork(name).get().single { it.state == WorkInfo.State.ENQUEUED }

        Daily.schedule(context)
        Reminder.schedule(context)
        val payments = booked("daily")
        val reminder = booked("reminder")
        assertTrue("both wait for the same 23:00", abs(payments.initialDelayMillis - reminder.initialDelayMillis) < 60_000)

        // Booking again, as every launch does, keeps both.
        Daily.schedule(context)
        Reminder.schedule(context)
        assertEquals(payments.id, booked("daily").id)
        assertEquals(reminder.id, booked("reminder").id)

        // A new time, 12 hours from 23:00: the reminder is booked again, about 12 hours apart from the payments job.
        Settings.get(context).update { it.copy(reminderMinutes = 11 * 60) }
        Reminder.schedule(context, ExistingWorkPolicy.REPLACE)
        val moved = booked("reminder")
        assertNotEquals(reminder.id, moved.id)
        assertTrue("the reminder waits for 11:00", abs(abs(moved.initialDelayMillis - payments.initialDelayMillis) - day / 2) < 60_000)
        assertEquals("the payments job is the one booked before", payments.id, booked("daily").id)
    }
}
