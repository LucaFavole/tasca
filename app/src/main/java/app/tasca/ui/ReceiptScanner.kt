package app.tasca.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import app.tasca.domain.OcrLine
import app.tasca.domain.ReceiptLine
import app.tasca.domain.ReceiptParser
import app.tasca.domain.ReceiptScan
import app.tasca.domain.receiptRows
import app.tasca.domain.today
import com.google.android.gms.common.api.OptionalModuleApi
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * Photographs a receipt with Google's document scanner and reads it on the phone with ML Kit; nothing is uploaded.
 * Returns the function that starts a scan. [onFailed] says why a scan failed; [onResult] gets null when it was cancelled.
 */
@Composable
fun rememberReceiptScanner(onStart: () -> Unit, onFailed: (ScanFailure) -> Unit, onResult: (ReceiptScan?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val result by rememberUpdatedState(onResult)
    val failed by rememberUpdatedState(onFailed)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val uri = GmsDocumentScanningResult.fromActivityResultIntent(r.data)?.pages?.firstOrNull()?.imageUri
        when {
            r.resultCode != Activity.RESULT_OK -> result(null)
            uri == null -> failed(ScanFailure.UNREADABLE)
            else -> read(context, uri, result, failed)
        }
    }
    return {
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(1)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_BASE)
            .build()
        val scanner = GmsDocumentScanning.getClient(options)
        scanner.getStartScanIntent(context.activity())
            .addOnSuccessListener {
                // The screen may have closed while the intent was prepared, leaving the launcher unregistered.
                runCatching { launcher.launch(IntentSenderRequest.Builder(it).build()) }
                    .onSuccess { onStart() }
                    .onFailure { result(null) }
            }
            .addOnFailureListener { failed(failure(context, it, scanner, ScanFailure.NO_SCANNER)) }
    }
}

private fun read(context: Context, uri: Uri, onResult: (ReceiptScan?) -> Unit, onFailed: (ScanFailure) -> Unit) {
    val image = runCatching { InputImage.fromFilePath(context, uri) }.getOrElse { onFailed(ScanFailure.UNREADABLE); return }
    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    recognizer.process(image)
        .addOnSuccessListener { text -> onResult(ReceiptParser.parse(rows(text), today())) }
        .addOnFailureListener { onFailed(failure(context, it, recognizer, ScanFailure.UNREADABLE)) }
        .addOnCompleteListener { recognizer.close() }
}

/** Why [e] stopped a scan, as [scanFailure] reads it; Play services is asked to download a missing [part] now, not at its leisure. */
private fun failure(context: Context, e: Exception, part: OptionalModuleApi, otherwise: ScanFailure): ScanFailure =
    scanFailure(e, otherwise).also {
        if (it == ScanFailure.DOWNLOADING) ModuleInstall.getClient(context).installModules(ModuleInstallRequest.newBuilder().addApi(part).build())
    }

/** [ScanFailure.DOWNLOADING] when [e] says a part of ML Kit isn't on the phone yet, else [otherwise]. */
internal fun scanFailure(e: Exception, otherwise: ScanFailure): ScanFailure =
    if ((e as? MlKitException)?.errorCode == MlKitException.UNAVAILABLE) ScanFailure.DOWNLOADING else otherwise

private fun rows(text: Text): List<ReceiptLine> = receiptRows(
    text.textBlocks.flatMap { it.lines }.mapNotNull { line -> line.boundingBox?.let { OcrLine(line.text, it.left, it.top, it.bottom) } },
)

private fun Context.activity(): Activity {
    var c: Context = this
    while (c !is Activity) c = (c as ContextWrapper).baseContext
    return c
}
