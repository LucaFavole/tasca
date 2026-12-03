package app.tasca

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.text.TextLayoutResult
import app.tasca.domain.ReceiptScan
import app.tasca.ui.NotificationAsk
import app.tasca.ui.Platform
import app.tasca.ui.Settings
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// What the tests that render screens on the desktop JVM share.

/** A 411 × 914 dp phone, in pixels at Density(2f). */
internal const val PHONE_WIDTH = 822
internal const val PHONE_HEIGHT = 1828

/** A phone with no camera, no files and notifications allowed. */
internal object NoPlatform : Platform {
    @Composable override fun rememberReceiptScanner(onStart: () -> Unit, onResult: (ReceiptScan?) -> Unit): () -> Unit = {}
    @Composable override fun rememberImportPicker(onPicked: (read: () -> ByteArray) -> Unit): () -> Unit = {}
    @Composable override fun rememberExportPicker(onPicked: (write: suspend (ByteArray) -> Boolean) -> Unit): (String) -> Unit = {}
    @Composable override fun rememberNotificationAsk(onDenied: () -> Unit): NotificationAsk = NotificationAsk(allowed = { true }, ask = {})
}

/** Settings in a fresh folder of their own. */
internal fun tempSettings() = Settings.at(Files.createTempDirectory("settings").resolve("settings.preferences_pb").toString())

/** The folder for PNGs of the screens, only when the build is run with -Pscreenshots=<folder>. */
internal val shots = System.getProperty("tasca.screenshots")?.let { File(it).apply { mkdirs() } }

/** Writes the screen as [name].png, when pictures are asked for. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.png(name: String) {
    val dir = shots ?: return
    ImageIO.write(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), "png", File(dir, "$name.png"))
}

@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.waitFor(text: String, substring: Boolean = false) =
    waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text, substring, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

/** The text [matching] is drawn on one line, in the room it has; [what] names it in the failure. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.assertWhole(matching: SemanticsMatcher, what: String) {
    val layouts = mutableListOf<TextLayoutResult>()
    onNode(matching, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
    val layout = layouts.single()
    assertEquals(1, layout.lineCount, "$what wraps")
    val width = layout.multiParagraph.intrinsics.maxIntrinsicWidth
    assertTrue(width <= layout.layoutInput.constraints.maxWidth, "$what needs $width px of ${layout.layoutInput.constraints.maxWidth}")
}
