package app.tasca

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.tasca.ui.ScanFailure
import app.tasca.ui.scanFailure
import com.google.mlkit.common.MlKitException
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A failed receipt scan says why: a part of ML Kit that Play services is still downloading, else what failed. The text
 * reader is asked for with the app, so it is usually there by the first scan.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34])
class ReceiptScannerTest {
    @Test fun aPartStillDownloadingSaysSoAndAnyOtherFailureSaysWhatFailed() {
        val downloading = MlKitException("Waiting for the text optional module to be downloaded. Please wait.", MlKitException.UNAVAILABLE)
        assertEquals(ScanFailure.DOWNLOADING, scanFailure(downloading, ScanFailure.UNREADABLE))
        assertEquals(ScanFailure.DOWNLOADING, scanFailure(downloading, ScanFailure.NO_SCANNER))
        assertEquals(ScanFailure.NO_SCANNER, scanFailure(MlKitException("Internal error", MlKitException.INTERNAL), ScanFailure.NO_SCANNER))
        assertEquals(ScanFailure.UNREADABLE, scanFailure(IllegalStateException("No image"), ScanFailure.UNREADABLE))
    }

    @Test fun theTextReaderIsDownloadedWithTheApp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val info = context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
        assertEquals("ocr", info.metaData.getString("com.google.mlkit.vision.DEPENDENCIES"))
    }
}
