package app.tasca.ui

import androidx.compose.runtime.Composable
import app.tasca.domain.ReceiptScan

/** Why a receipt scan failed, with the line the keypad shows for it. */
enum class ScanFailure(val message: String) {
    /** The photo, or the text in it, couldn't be read. */
    UNREADABLE("Couldn't read the receipt: try again or type it in"),
    /** Android: Play services is still downloading the scanner or the text reader. */
    DOWNLOADING("The receipt reader is still downloading: try again in a minute"),
    /** Android: Google's document scanner can't start on this phone. */
    NO_SCANNER("The scanner isn't available on this phone: type it in"),
    /** iPhone: the device has no document camera. */
    NO_CAMERA("This iPhone can't scan receipts: type it in"),
    /** iPhone: iOS didn't show the camera, as while another screen was still opening or closing. */
    NOT_OPENED("Couldn't open the camera: try again"),
}

/** Why voice entry couldn't listen, with the line shown over the keypad that opens instead. */
enum class VoiceFailure(val message: String) {
    /** iPhone: the microphone or speech recognition was refused. */
    REFUSED("Voice needs the microphone and speech recognition: allow them in Settings"),
    /** No speech recognizer on the phone, or none that can listen now. */
    UNAVAILABLE("Voice isn't available right now: type it in"),
    /** iPhone: another app holds the microphone. */
    MICROPHONE_BUSY("The microphone is in use, as during a call: try again later"),
}

/** What the shared screens need from the phone itself. Android and iOS each implement it with their own tools. */
interface Platform {
    /**
     * Returns the function that starts a receipt scan. [onStart] runs once the camera is showing. [onFailed] says why
     * a scan failed; [onResult] gets null when the user cancelled it.
     */
    @Composable fun rememberReceiptScanner(onStart: () -> Unit, onFailed: (ScanFailure) -> Unit, onResult: (ReceiptScan?) -> Unit): () -> Unit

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
 * Tasca's notification settings, or the question itself on an iPhone that has never asked it. [late] is true while
 * the phone may hold the reminder past its time, as Android does for up to about an hour unless the user allows
 * exact alarms, which [allowExact] leads to. An iPhone is never late.
 */
class NotificationAsk(
    val allowed: suspend () -> Boolean,
    val ask: () -> Unit,
    val blocked: String,
    val openSettings: () -> Unit,
    val late: () -> Boolean = { false },
    val allowExact: () -> Unit = {},
)
