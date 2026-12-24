package app.tasca.ios

import app.tasca.ui.DEFAULT_REMINDER_MINUTES
import app.tasca.ui.REMINDERS_AHEAD
import app.tasca.ui.REMINDER_TITLE
import app.tasca.ui.ReminderBooking
import app.tasca.ui.reminderBody
import app.tasca.ui.reminderTimes
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitDay
import platform.Foundation.NSCalendarUnitHour
import platform.Foundation.NSCalendarUnitMinute
import platform.Foundation.NSCalendarUnitMonth
import platform.Foundation.NSCalendarUnitYear
import platform.Foundation.NSDate
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatus
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusEphemeral
import platform.UserNotifications.UNAuthorizationStatusNotDetermined
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNCalendarNotificationTrigger
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationAction
import platform.UserNotifications.UNNotificationActionOptionForeground
import platform.UserNotifications.UNNotificationCategory
import platform.UserNotifications.UNNotificationCategoryOptionNone
import platform.UserNotifications.UNNotificationDefaultActionIdentifier
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionList
import platform.UserNotifications.UNNotificationPresentationOptionSound
import platform.UserNotifications.UNNotificationPresentationOptions
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationResponse
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.coroutines.resume
import kotlin.time.Clock

/** The daily reminder, with the texts and the "Add expense" action of Android's Reminder in Daily.kt. */
internal object Reminder {
    /** The reminders' category, and the identifier of the one repeating request that older versions booked. */
    private const val ID = "reminder"
    /** One identifier for each reminder booked ahead, the next to come first. */
    private val ids = List(REMINDERS_AHEAD) { "$ID-$it" }
    const val ADD = "add"
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()
    /** The center keeps only a weak reference to its delegate. */
    private var delegate: TapDelegate? = null
    /** The reminder last booked, for when the app comes back and when iOS answers the permission question. */
    private var booked: ReminderBooking? = null

    // To verify on a Mac: a tap on the reminder opens Home, its "Add expense" action the keypad, also from a cold launch.
    fun install(onLink: (String) -> Unit) {
        val tap = TapDelegate(onLink)
        delegate = tap
        center.delegate = tap
        val add = UNNotificationAction.actionWithIdentifier(ADD, title = "Add expense", options = UNNotificationActionOptionForeground)
        center.setNotificationCategories(
            setOf(UNNotificationCategory.categoryWithIdentifier(ID, listOf(add), emptyList<String>(), UNNotificationCategoryOptionNone)),
        )
    }

    // To verify on a Mac: with the reminder on and notifications allowed, it arrives every day at the time picked in Settings, 23:00 unless changed; off removes it.
    // To verify on a Mac: a reminder with the pillars' line, left unopened, has the usual line the next day.
    /**
     * Books the next [REMINDERS_AHEAD] reminders, or removes them. iOS shows a request as it was booked and runs no
     * code as it comes, so each day has a request of its own, and only the next to come is led by the pillars' line,
     * which may no longer hold the day after. The app books them all again as it comes back and whenever the line or
     * the time changes. A request with the same identifier replaces the one pending, so booking again leaves one
     * reminder a day, and this can run on every launch. Unopened for [REMINDERS_AHEAD] days, the reminders stop.
     */
    fun schedule(booking: ReminderBooking) {
        booked = booking
        center.removePendingNotificationRequestsWithIdentifiers(if (booking.on) listOf(ID) else ids + ID)
        if (!booking.on) return
        val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        for (request in requests(booking.minutes, booking.alert, now)) center.addNotificationRequest(request, withCompletionHandler = null)
    }

    /** Books the last reminder again, as the app comes back. */
    fun rebook() = again(booked, allowed = false)?.let(::schedule)

    /**
     * What booking again books after [last]: as the app comes back, [last] as it was, and nothing before the first
     * booking; once notifications are [allowed], [last] turned on, its time and line kept, or the default time before
     * any.
     */
    fun again(last: ReminderBooking?, allowed: Boolean): ReminderBooking? =
        if (allowed) (last ?: ReminderBooking(true, DEFAULT_REMINDER_MINUTES, null)).copy(on = true) else last

    /**
     * The reminders booked at [now]: one a day at [minutes] after midnight, on the phone's clock wherever it is, the
     * first led by the pillars' [alert] while there is one.
     */
    fun requests(minutes: Int, alert: String?, now: LocalDateTime): List<UNNotificationRequest> =
        reminderTimes(now, minutes).mapIndexed { i, at -> request(ids[i], at, if (i == 0) alert else null) }

    private fun request(id: String, at: LocalDateTime, alert: String?): UNNotificationRequest {
        val content = UNMutableNotificationContent().apply {
            setTitle(REMINDER_TITLE)
            setBody(reminderBody(alert))
            setCategoryIdentifier(ID)
            setSound(UNNotificationSound.defaultSound)
        }
        // The date in the phone's own calendar, which the trigger reads it in and may not be the Gregorian one, as in
        // Thailand or Japan. With no time zone, the trigger follows the phone's.
        val instant = at.toInstant(TimeZone.currentSystemDefault())
        val units = NSCalendarUnitYear or NSCalendarUnitMonth or NSCalendarUnitDay or NSCalendarUnitHour or NSCalendarUnitMinute
        val date = NSCalendar.currentCalendar.components(units, fromDate = NSDate.dateWithTimeIntervalSince1970(instant.epochSeconds.toDouble()))
        val trigger = UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(date, repeats = false)
        return UNNotificationRequest.requestWithIdentifier(id, content, trigger)
    }

    // To verify on a Mac: the first time the reminder needs it, iOS asks; refusing leaves the reminder on, and Settings
    // says that notifications are off. Allowed later in the Settings app, the reminder is booked as the app comes back.
    suspend fun allowed(): Boolean = status().let {
        it == UNAuthorizationStatusAuthorized || it == UNAuthorizationStatusProvisional || it == UNAuthorizationStatusEphemeral
    }

    /** Whether iOS has yet to ask about notifications: until it has, Tasca's page in Settings has no switch for them. */
    suspend fun notAskedYet(): Boolean = status() == UNAuthorizationStatusNotDetermined

    private suspend fun status(): UNAuthorizationStatus? = suspendCancellableCoroutine { done ->
        center.getNotificationSettingsWithCompletionHandler { settings -> done.resume(settings?.authorizationStatus) }
    }

    fun ask(onAnswer: (Boolean) -> Unit) {
        center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge) { granted, _ ->
            dispatch_async(dispatch_get_main_queue()) {
                if (granted) again(booked, allowed = true)?.let(::schedule)
                onAnswer(granted)
            }
        }
    }
}

private class TapDelegate(private val onLink: (String) -> Unit) : NSObject(), UNUserNotificationCenterDelegateProtocol {
    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        didReceiveNotificationResponse: UNNotificationResponse,
        withCompletionHandler: () -> Unit,
    ) {
        when (didReceiveNotificationResponse.actionIdentifier) {
            Reminder.ADD -> onLink("tasca://add")
            UNNotificationDefaultActionIdentifier -> onLink("tasca://open")
        }
        withCompletionHandler()
    }

    /** Android shows the reminder whether or not the app is open; iOS hides it in the foreground unless asked. */
    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        willPresentNotification: UNNotification,
        withCompletionHandler: (UNNotificationPresentationOptions) -> Unit,
    ) {
        withCompletionHandler(UNNotificationPresentationOptionBanner or UNNotificationPresentationOptionList or UNNotificationPresentationOptionSound)
    }
}
