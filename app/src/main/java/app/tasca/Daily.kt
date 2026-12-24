package app.tasca

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as SystemSettings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * Once a day at 23:00: records the regular payments due today, then takes the day's net worth point if Tasca hasn't
 * yet: it tries a price update first, and uses the last prices only when that fails. A run that Doze held past
 * midnight does this for the day it was booked for, then records what falls due on the new day. Each run books the
 * next one for the following 23:00, so the time never drifts. The reminder has an alarm of its own, [ReminderReceiver],
 * so the time picked for it never moves this one.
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
 * The reminder's alarm, and the phone's events that move it. The alarm shows the reminder and books the next one
 * ([Reminder.fire]). A restart of the phone, which clears alarms, a new time zone, which moves the picked time, and
 * exact alarms being allowed book it again. Kept alive by goAsync, a receiver has up to a minute, plenty for the
 * pillars' line.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val done = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (intent.action == Reminder.FIRE) Reminder.fire(app) else Reminder.schedule(app)
            } catch (e: Exception) {
                Log.w("ReminderReceiver", "Reminder failed", e)
            } finally {
                done.finish()
            }
        }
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
    /** The action of the reminder's alarm; [ReminderReceiver]'s other actions are the phone's own. */
    internal const val FIRE = "app.tasca.action.REMINDER"
    /** The WorkManager job that showed the reminder before it moved to an alarm, which Doze held for hours. */
    const val OLD_WORK = "reminder"
    /** The key of the time the alarm is booked for, in milliseconds since 1970. */
    private const val BOOKED = "booked"
    /** One booking at a time, so a ring and a change in Settings at once can't leave the older one booked. */
    private val booking = Mutex()

    suspend fun isOn(context: Context) = Settings.get(context).current().reminder

    /**
     * Books the reminder for the time picked in Settings, on the phone's clock at [now], or removes it when the
     * reminder is off. Today's reminder, due and not come yet, is left to come, or booked again after a restart, so it
     * comes at once rather than the next day; otherwise, and once it [rang], the next one is booked. Booking replaces
     * the alarm booked before, so booking again, as each launch, a restart of the phone, a new time zone and exact
     * alarms being allowed do, also brings back an alarm the phone dropped while keeping Tasca's handle on it, as a
     * force stop does.
     */
    suspend fun schedule(context: Context, rang: Boolean = false, now: ZonedDateTime = ZonedDateTime.now()) =
        booking.withLock { book(context, rang, now) }

    private suspend fun book(context: Context, rang: Boolean, now: ZonedDateTime) {
        val prefs = Settings.get(context).current()
        val alarms = context.getSystemService(AlarmManager::class.java)
        val store = context.getSharedPreferences("reminder", Context.MODE_PRIVATE)
        if (!prefs.reminder) {
            alarm(context, create = false)?.let {
                alarms.cancel(it)
                it.cancel()
            }
            store.edit(commit = true) { remove(BOOKED) }
            return
        }
        val time = LocalTime.of(prefs.reminderMinutes / 60, prefs.reminderMinutes % 60)
        val today = now.with(time)
        val due = !rang && !today.isAfter(now) && store.getLong(BOOKED, 0) == today.toInstant().toEpochMilli()
        // While Tasca has a handle on it, the reminder due is on its way: Android is holding it, or it is ringing now
        // and starting the app. With none, as after a restart, the phone dropped it, and booked again it comes at once.
        if (due && alarm(context, create = false) != null) return
        val at = (if (due) today else nextAt(now, time)).toInstant().toEpochMilli()
        store.edit(commit = true) { putLong(BOOKED, at) }
        val alarm = alarm(context, create = true)!!
        // Both come in Doze too. Without exact alarms Android may hold the reminder for up to about an hour.
        try {
            if (exact(context)) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm)
        } catch (_: SecurityException) {
            // Exact alarms were taken back between the question and the booking.
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm)
        }
    }

    /** Tasca's handle on the reminder's alarm; null when there is none and [create] is false. */
    private fun alarm(context: Context, create: Boolean): PendingIntent? = PendingIntent.getBroadcast(
        context, 0, Intent(context, ReminderReceiver::class.java).setAction(FIRE),
        PendingIntent.FLAG_IMMUTABLE or if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE,
    )

    /**
     * What the alarm does as it rings at [now]: books the next reminder first, so that nothing after it can leave
     * none booked, then shows this one while the reminder is on, led by the pillars' line from [alert] while one is
     * out of range and that line is on.
     */
    internal suspend fun fire(
        context: Context,
        now: ZonedDateTime = ZonedDateTime.now(),
        alert: suspend (Context) -> String? = { c -> Ledger.get(c).dao.reminderAlert(Settings.get(c).current(), today()) },
    ) {
        schedule(context, rang = true, now = now)
        if (isOn(context)) show(context, pillarsLine(context, alert))
    }

    /** The pillars' line, or null; pillars that can't be worked out never keep the reminder from showing. */
    private suspend fun pillarsLine(context: Context, alert: suspend (Context) -> String?): String? = try {
        alert(context)
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Log.w("Reminder", "Pillars line failed", e)
        null
    }

    /** Whether the reminder comes at its exact time: always before Android 12, then only while the phone allows Tasca exact alarms. */
    fun exact(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** Opens where the phone allows Tasca exact alarms, or Tasca's page in the phone's settings should that fail to open. */
    fun openExactSettings(context: Context) {
        val app = Uri.fromParts("package", context.packageName, null)
        val details = Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, app)
        if (Build.VERSION.SDK_INT < 31) return context.startActivity(details)
        runCatching { context.startActivity(Intent(SystemSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, app)) }.onFailure { context.startActivity(details) }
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
