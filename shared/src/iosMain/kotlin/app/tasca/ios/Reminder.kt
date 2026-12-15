package app.tasca.ios

import app.tasca.ui.DEFAULT_REMINDER_MINUTES
import app.tasca.ui.REMINDER_TITLE
import app.tasca.ui.ReminderBooking
import app.tasca.ui.reminderBody
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSDateComponents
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

/** The daily reminder, with the texts and the "Add expense" action of Android's Reminder in Daily.kt. */
internal object Reminder {
    private const val ID = "reminder"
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
    /**
     * Adds or removes the repeating request. A request with the same identifier replaces the one pending, so booking
     * again, with a new pillars line, leaves one reminder at the same time, and this can run on every launch.
     */
    fun schedule(booking: ReminderBooking) {
        booked = booking
        if (!booking.on) return center.removePendingNotificationRequestsWithIdentifiers(listOf(ID))
        center.addNotificationRequest(request(booking.minutes, booking.alert), withCompletionHandler = null)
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

    /** The repeating request at [minutes] after midnight, its text led by the pillars' [alert] while there is one. */
    fun request(minutes: Int, alert: String?): UNNotificationRequest {
        val content = UNMutableNotificationContent().apply {
            setTitle(REMINDER_TITLE)
            setBody(reminderBody(alert))
            setCategoryIdentifier(ID)
            setSound(UNNotificationSound.defaultSound)
        }
        val at = NSDateComponents().apply {
            hour = (minutes / 60).toLong()
            minute = (minutes % 60).toLong()
        }
        val trigger = UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(at, repeats = true)
        return UNNotificationRequest.requestWithIdentifier(ID, content, trigger)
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
