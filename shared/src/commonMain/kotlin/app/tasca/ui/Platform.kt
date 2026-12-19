package app.tasca.ui

import androidx.compose.runtime.Composable
import app.tasca.domain.ReceiptScan

/** What the shared screens need from the phone itself. Android and iOS each implement it with their own tools. */
interface Platform {
    /**
     * Returns the function that starts a receipt scan. [onStart] runs once the camera is showing.
     * [onResult] gets null when the scan was cancelled or failed.
     */
    @Composable fun rememberReceiptScanner(onStart: () -> Unit, onResult: (ReceiptScan?) -> Unit): () -> Unit

    /** Returns the function that lets the user pick a spreadsheet. [onPicked] gets a reader to call off the main thread. */
    @Composable fun rememberImportPicker(onPicked: (read: () -> ByteArray) -> Unit): () -> Unit

    /**
     * Returns the function that lets the user save a spreadsheet under a file name. [onPicked] gets a writer to call
     * off the main thread, which returns false when the user backed out. Android asks where before the file is
     * written, iOS after.
     */
    @Composable fun rememberExportPicker(onPicked: (write: suspend (ByteArray) -> Boolean) -> Unit): (fileName: String) -> Unit

    /**
     * The permission the daily reminder needs. [onAnswer] runs once the question is settled, whatever the answer: when
     * the user answers, or at once when the phone asks nothing, as after an earlier refusal or before Android 13.
     */
    @Composable fun rememberNotificationAsk(onAnswer: () -> Unit): NotificationAsk

    /** The version people see, such as "1.2.4": Android's versionName, the iPhone's CFBundleShortVersionString. */
    val version: String
}

/**
 * Whether the reminder may show a notification, and a way to ask the user for that. While the phone's settings block
 * notifications, [blocked] says so in the phone's own words and [openSettings] leads to where they can be allowed:
 * Tasca's notification settings, or the question itself on an iPhone that has never asked it.
 */
class NotificationAsk(val allowed: suspend () -> Boolean, val ask: () -> Unit, val blocked: String, val openSettings: () -> Unit)
