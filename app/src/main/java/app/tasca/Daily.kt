package app.tasca

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings as SystemSettings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.tasca.data.Ledger
import app.tasca.data.get
import app.tasca.domain.today
import app.tasca.ui.DailyPoint
import app.tasca.ui.REMINDER_LINE
import app.tasca.ui.REMINDER_TITLE
import app.tasca.ui.Settings
import app.tasca.ui.get
import app.tasca.ui.reminderAlert
import app.tasca.ui.reminderBody
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * Once a day at 23:00: records the regular payments due today, then takes the day's net worth point if Tasca hasn't
 * yet: it tries a price update first, and uses the last prices only when that fails. A run that Doze held past
 * midnight does this for the day it was booked for, then records what falls due on the new day. Each run books the
 * next one for the following 23:00, so the time never drifts. The reminder has a job of its own, [ReminderWorker], so
 * the time picked for it never moves this one.
 */
class DailyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val ledger = Ledger.get(applicationContext)
        val day = Daily.bookedDay(inputData, today())
        ledger.postDueRecurring(day)
        DailyPoint.take(ledger, Settings.get(applicationContext), lastChance = true, day = day)
        ledger.postDueRecurring()
        LeftWidget.refresh(applicationContext)
        RecentWidget.refresh(applicationContext)
        NetWorthWidget.refresh(applicationContext)
        Result.success()
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        // A failure would also fail the next run, which is chained after this one. Posting is idempotent, so tomorrow catches up.
        Log.w("DailyWorker", "Daily run failed", e)
        Result.success()
    } finally {
        // A stopped run is retried by WorkManager, and that retry books the next one.
        if (!isStopped) Daily.schedule(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
    }
}

/**
 * Once a day at the time picked in Settings: reminds to log the day's expenses, with a line about the pillars while one
 * is out of range and that line is on, worked out as it fires by [alert]. Each run books the next one, while the
 * reminder is on.
 */
class ReminderWorker @JvmOverloads constructor(
    context: Context,
    params: WorkerParameters,
    private val alert: suspend (Context) -> String? = { c -> Ledger.get(c).dao.reminderAlert(Settings.get(c).current(), today()) },
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // Turning the reminder off cancels this job, so this is only for a run that had already started.
        if (!Reminder.isOn(applicationContext)) return Result.success()
        return try {
            Reminder.show(applicationContext, pillarsLine())
            Result.success()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // A failure would also fail the next run, which is chained after this one.
            Log.w("ReminderWorker", "Reminder failed", e)
            Result.success()
        } finally {
            // A stopped run is retried by WorkManager, and that retry books the next one.
            if (!isStopped) Reminder.schedule(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        }
    }

    /** The pillars' line, or null; pillars that can't be worked out never keep the reminder from showing. */
    private suspend fun pillarsLine(): String? = try {
        alert(applicationContext)
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Log.w("ReminderWorker", "Pillars line failed", e)
        null
    }
}

/** The next time the clock shows [at] after [now]: later today, or tomorrow when today's has come. */
internal fun nextAt(now: ZonedDateTime, at: LocalTime): ZonedDateTime {
    val today = now.with(at)
    return if (today.isAfter(now)) today else today.plusDays(1)
}

object Daily {
    private val AT: LocalTime = LocalTime.of(23, 0)
    /** The input that carries the day a run is booked for, as yyyy-MM-dd. */
    private const val DAY = "day"

    /** [ExistingWorkPolicy.KEEP] leaves a run that is already booked alone, so calling it on every launch is safe. */
    fun schedule(context: Context, policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
        val now = ZonedDateTime.now()
        val run = OneTimeWorkRequestBuilder<DailyWorker>()
            .setInitialDelay(Duration.between(now, nextAt(now, AT)))
            .setInputData(input(now))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("daily", policy, run)
    }

    /** The input of the run booked at [now]: the day of the next 23:00. */
    internal fun input(now: ZonedDateTime): Data = workDataOf(DAY to nextAt(now, AT).toLocalDate().toString())

    /** The day the run with [input] was booked for, never after [today]; [today] for a run booked without one. */
    internal fun bookedDay(input: Data, today: LocalDate): LocalDate =
        input.getString(DAY)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let { minOf(it, today) } ?: today
}

object Reminder {
    const val ID = 1
    internal const val CHANNEL = "reminder"
    /** The name of the job that shows the reminder. */
    const val WORK = "reminder"

    suspend fun isOn(context: Context) = Settings.get(context).current().reminder

    /**
     * Books the next reminder for the time picked in Settings, or removes the one booked when the reminder is off.
     * [ExistingWorkPolicy.KEEP] leaves one that is already booked alone, so calling it on every launch is safe;
     * [ExistingWorkPolicy.REPLACE] moves it after the time was changed.
     */
    suspend fun schedule(context: Context, policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
        val prefs = Settings.get(context).current()
        val work = WorkManager.getInstance(context)
        if (!prefs.reminder) {
            work.cancelUniqueWork(WORK)
            return
        }
        val now = ZonedDateTime.now()
        val next = nextAt(now, LocalTime.of(prefs.reminderMinutes / 60, prefs.reminderMinutes % 60))
        val run = OneTimeWorkRequestBuilder<ReminderWorker>().setInitialDelay(Duration.between(now, next)).build()
        work.enqueueUniqueWork(WORK, policy, run)
    }

    /**
     * Whether the reminder can show: from Android 13 the permission is granted, and on every version Tasca's
     * notifications are on in the phone's settings and the reminder's own channel isn't blocked there.
     */
    fun allowed(context: Context): Boolean = appAllowed(context) && !channelBlocked(context)

    /** Whether Tasca may show notifications at all: the permission from Android 13, and its switch in the phone's settings. */
    private fun appAllowed(context: Context): Boolean {
        val granted = android.os.Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Whether the user blocked the reminder's channel; one not yet made, before the first reminder, isn't blocked. */
    private fun channelBlocked(context: Context) =
        NotificationManagerCompat.from(context).getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE

    /**
     * Opens where the reminder can be let through: the page of its channel while only that is blocked, otherwise
     * Tasca's notification settings, or Tasca's page in the phone's settings should that fail to open.
     */
    fun openSettings(context: Context) {
        val page = if (appAllowed(context) && channelBlocked(context)) {
            Intent(SystemSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_CHANNEL_ID, CHANNEL)
        } else {
            Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS)
        }
        runCatching { context.startActivity(page.putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName)) }.onFailure {
            context.startActivity(Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }

    /** Shows the reminder; the pillars' [alert], while there is one, is its first line, the one shown while it is folded. */
    fun show(context: Context, alert: String? = null) {
        if (!allowed(context)) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Daily reminder", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(REMINDER_TITLE)
            .setContentText(alert ?: REMINDER_LINE)
            .apply { if (alert != null) setStyle(NotificationCompat.BigTextStyle().bigText(reminderBody(alert))) }
            .setContentIntent(QuickAdd.OPEN.pending(context))
            .addAction(0, "Add expense", QuickAdd.KEYPAD.pending(context))
            .setAutoCancel(true)
            .build()
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(context).notify(ID, n)
    }
}
