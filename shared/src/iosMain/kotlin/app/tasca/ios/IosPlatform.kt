package app.tasca.ios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import app.tasca.domain.OcrLine
import app.tasca.domain.ReceiptParser
import app.tasca.domain.ReceiptScan
import app.tasca.domain.receiptRows
import app.tasca.domain.today
import app.tasca.io.toByteArray
import app.tasca.io.toNSData
import app.tasca.ui.NotificationAsk
import app.tasca.ui.OpenPickers
import app.tasca.ui.Platform
import app.tasca.ui.ScanFailure
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.writeToURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenNotificationSettingsURLString
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIImage
import platform.UIKit.UIViewController
import platform.UniformTypeIdentifiers.UTType
import platform.UniformTypeIdentifiers.UTTypeData
import platform.Vision.VNImageRequestHandler
import platform.Vision.VNRecognizeTextRequest
import platform.Vision.VNRecognizedText
import platform.Vision.VNRecognizedTextObservation
import platform.Vision.VNRequestTextRecognitionLevelAccurate
import platform.VisionKit.VNDocumentCameraScan
import platform.VisionKit.VNDocumentCameraViewController
import platform.VisionKit.VNDocumentCameraViewControllerDelegateProtocol
import platform.darwin.NSObject
import platform.darwin.DISPATCH_QUEUE_PRIORITY_HIGH
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_get_main_queue
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** The shared screens' doors on iOS: VisionKit and Vision for receipts, the Files pickers, the notification permission. */
internal object IosPlatform : Platform {
    /** The Compose screen, which presents the camera and the pickers. */
    var host: UIViewController? = null

    /**
     * Shows [controller] over whatever is on screen, and says whether iOS did. iOS refuses, leaving only a warning in
     * the log, while the screen under it is still opening or another one is, and there is no screen before the app has
     * drawn.
     */
    fun present(controller: UIViewController): Boolean {
        var top = host ?: return false
        while (true) {
            val next = top.presentedViewController
            if (next == null || next.isBeingDismissed()) break
            top = next
        }
        top.presentViewController(controller, animated = true, completion = null)
        return controller.presentingViewController != null
    }

    @Composable
    override fun rememberReceiptScanner(onStart: () -> Unit, onFailed: (ScanFailure) -> Unit, onResult: (ReceiptScan?) -> Unit): () -> Unit {
        val start by rememberUpdatedState(onStart)
        val failed by rememberUpdatedState(onFailed)
        val result by rememberUpdatedState(onResult)
        return remember { { ReceiptCamera.scan(onStart = { start() }, onFailed = { failed(it) }, onResult = { result(it) }) } }
    }

    // To verify on a Mac: the picker offers .xlsx files from Files and iCloud Drive, and importing one works as on Android.
    @Composable
    override fun rememberImportPicker(onPicked: (read: () -> ByteArray) -> Unit): () -> Unit {
        val picked by rememberUpdatedState(onPicked)
        return remember {
            {
                val xlsx = UTType.typeWithFilenameExtension("xlsx") ?: UTTypeData
                Files.show(UIDocumentPickerViewController(forOpeningContentTypes = listOf(xlsx), asCopy = true)) { urls ->
                    // A picker iOS didn't show fails the import, so its message says so instead of nothing happening.
                    if (urls == null) picked { error(Files.NOT_SHOWN) }
                    else urls.firstOrNull()?.let { url -> picked { NSData.dataWithContentsOfURL(url)!!.toByteArray() } }
                }
            }
        }
    }

    // To verify on a Mac: the export saves tasca_<date>.xlsx where the user picks, and backing out shows no message.
    @Composable
    override fun rememberExportPicker(onPicked: (write: suspend (ByteArray) -> Boolean) -> Unit): (fileName: String) -> Unit {
        val picked by rememberUpdatedState(onPicked)
        return remember { { name -> picked { bytes -> Files.export(name, bytes) } } }
    }

    @Composable
    override fun rememberNotificationAsk(onAnswer: () -> Unit): NotificationAsk {
        val answered by rememberUpdatedState(onAnswer)
        val scope = rememberCoroutineScope()
        return remember {
            val ask = { Reminder.ask { answered() } }
            NotificationAsk(
                allowed = Reminder::allowed,
                ask = ask,
                blocked = "Notifications are off for Tasca in the iPhone's Settings.",
                // Until iOS has asked, Tasca's page in Settings has no switch for notifications, so this asks instead.
                openSettings = { scope.launch { if (Reminder.notAskedYet()) ask() else openNotificationSettings() } },
            )
        }
    }

    // To verify on a Mac: Open Settings, under the daily reminder, opens Tasca's Notifications page in the Settings app;
    // after a question dismissed with no answer, it asks again instead.
    /** Tasca's own page in the Settings app's Notifications, or Tasca's page in Settings should that fail to open. */
    private fun openNotificationSettings() {
        val app = UIApplication.sharedApplication
        app.openURL(NSURL(string = UIApplicationOpenNotificationSettingsURLString), options = emptyMap<Any?, Any>()) { opened ->
            if (!opened) app.openURL(NSURL(string = UIApplicationOpenSettingsURLString), options = emptyMap<Any?, Any>(), completionHandler = null)
        }
    }

    override val version: String
        get() = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: ""
}

// To verify on a Mac: Import tapped while an export is still being prepared opens its picker, and both pickers work.
private object Files {
    /** What the import and the export say when iOS didn't show their picker. */
    const val NOT_SHOWN = "Couldn't open Files: try again"
    /** The pickers on screen, each with its delegate, which the picker holds only weakly. */
    private val open = OpenPickers<PickerDelegate>()

    /**
     * iOS saves a file that already exists, so the bytes come first and the user then picks where to put a copy.
     * True once saved, false when the user backed out; a picker iOS didn't show fails the export with [NOT_SHOWN].
     * Each export has a folder of its own, so one that fails never removes the file under another one's picker.
     */
    @OptIn(ExperimentalForeignApi::class)
    suspend fun export(name: String, bytes: ByteArray): Boolean {
        val folder = NSTemporaryDirectory() + NSUUID().UUIDString + "/"
        val files = NSFileManager.defaultManager
        check(files.createDirectoryAtPath(folder, withIntermediateDirectories = true, attributes = null, error = null)) { "Couldn't prepare $name" }
        val file = NSURL.fileURLWithPath(folder + name)
        check(bytes.toNSData().writeToURL(file, atomically = true)) { "Couldn't prepare $name" }
        val saved = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Boolean?> { done ->
                show(UIDocumentPickerViewController(forExportingURLs = listOf(file), asCopy = true)) { urls -> done.resume(urls?.isNotEmpty()) }
            }
        }
        if (saved == null) {
            files.removeItemAtPath(folder, error = null)
            error(NOT_SHOWN)
        }
        return saved
    }

    /** Shows [picker]. [onDone] gets the files picked, none when the user backed out, or null when iOS didn't show it. */
    fun show(picker: UIDocumentPickerViewController, onDone: (List<NSURL>?) -> Unit) {
        lateinit var listener: PickerDelegate
        listener = PickerDelegate { urls ->
            // Only once: a picker already answered, or one iOS was taken to have refused, has been dealt with.
            if (open.isOpen(listener)) {
                open.answered(listener)
                onDone(urls)
            }
        }
        picker.delegate = listener
        if (!open.show(listener) { IosPlatform.present(picker) }) onDone(null)
    }
}

private class PickerDelegate(private val done: (List<NSURL>) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) =
        done(didPickDocumentsAtURLs.filterIsInstance<NSURL>())

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) = done(emptyList())
}

/** Android's ML Kit document scanner, rebuilt from VisionKit's document camera and Vision's text recognition. */
private object ReceiptCamera {
    /** The camera keeps only a weak reference to its delegate. */
    private var delegate: CameraDelegate? = null

    // To verify on a Mac: the camera opens, and a scanned receipt fills amount, date and shop as on Android.
    fun scan(onStart: () -> Unit, onFailed: (ScanFailure) -> Unit, onResult: (ReceiptScan?) -> Unit) {
        if (!VNDocumentCameraViewController.supported) return onFailed(ScanFailure.NO_CAMERA)
        val camera = VNDocumentCameraViewController()
        val listener = CameraDelegate { scan, failed ->
            delegate = null
            camera.dismissViewControllerAnimated(true, completion = null)
            when {
                scan == null -> if (failed) onFailed(ScanFailure.UNREADABLE) else onResult(null)
                scan.pageCount == 0uL -> onFailed(ScanFailure.UNREADABLE)
                else -> read(scan.imageOfPageAtIndex(0u), onFailed, onResult)
            }
        }
        delegate = listener
        camera.delegate = listener
        // The delegate stays, so a camera that iOS shows after all can still close.
        if (!IosPlatform.present(camera)) return onFailed(ScanFailure.NOT_OPENED)
        onStart()
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun read(image: UIImage, onFailed: (ScanFailure) -> Unit, onResult: (ReceiptScan?) -> Unit) {
        val cgImage = image.CGImage ?: return onFailed(ScanFailure.UNREADABLE)
        val width = CGImageGetWidth(cgImage).toDouble()
        val height = CGImageGetHeight(cgImage).toDouble()
        var answered = false
        val answer = { scan: ReceiptScan? ->
            if (!answered) {
                answered = true
                dispatch_async(dispatch_get_main_queue()) { if (scan == null) onFailed(ScanFailure.UNREADABLE) else onResult(scan) }
            }
        }
        val request = VNRecognizeTextRequest { done, error ->
            val lines = done?.results.orEmpty().filterIsInstance<VNRecognizedTextObservation>().mapNotNull { it.line(width, height) }
            answer(if (error != null) null else ReceiptParser.parse(receiptRows(lines), today()))
        }.apply {
            recognitionLevel = VNRequestTextRecognitionLevelAccurate
            recognitionLanguages = listOf("it-IT", "en-US")
            usesLanguageCorrection = true
        }
        dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_HIGH.toLong(), 0u)) {
            if (!VNImageRequestHandler(cGImage = cgImage, options = emptyMap<Any?, Any>()).performRequests(listOf(request), error = null)) answer(null)
        }
    }
}

/** Vision measures from the bottom left, in fractions of the image; the receipt rows want pixels from the top left. */
@OptIn(ExperimentalForeignApi::class)
private fun VNRecognizedTextObservation.line(width: Double, height: Double): OcrLine? {
    val text = (topCandidates(1u).firstOrNull() as? VNRecognizedText)?.string ?: return null
    return boundingBox.useContents {
        OcrLine(text, (origin.x * width).roundToInt(), ((1 - origin.y - size.height) * height).roundToInt(), ((1 - origin.y) * height).roundToInt())
    }
}

/** Gets the scan, or null and whether the camera failed rather than being cancelled. */
private class CameraDelegate(private val done: (scan: VNDocumentCameraScan?, failed: Boolean) -> Unit) : NSObject(), VNDocumentCameraViewControllerDelegateProtocol {
    override fun documentCameraViewController(controller: VNDocumentCameraViewController, didFinishWithScan: VNDocumentCameraScan) =
        done(didFinishWithScan, false)

    override fun documentCameraViewController(controller: VNDocumentCameraViewController, didFailWithError: NSError) = done(null, true)

    override fun documentCameraViewControllerDidCancel(controller: VNDocumentCameraViewController) = done(null, false)
}
