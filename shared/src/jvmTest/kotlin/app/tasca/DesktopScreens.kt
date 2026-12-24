package app.tasca

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import app.tasca.domain.ReceiptScan
import app.tasca.ui.AppViewModel
import app.tasca.ui.NotificationAsk
import app.tasca.ui.Platform
import app.tasca.ui.Prefs
import app.tasca.ui.ScanFailure
import app.tasca.ui.Settings
import app.tasca.ui.TascaUi
import java.io.File
import javax.imageio.ImageIO
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// What the tests that render screens on the desktop JVM share.

/** Pixels per dp in these tests' screens. */
internal const val PX_PER_DP = 2f

/** A 411 × 914 dp phone, in pixels at [PX_PER_DP]. */
internal const val PHONE_WIDTH = 822
internal const val PHONE_HEIGHT = 1828

/** The version [FakePhone] says it is. */
internal const val FAKE_VERSION = "9.8.7"

/**
 * A phone with no files, whose camera shows and then fails a receipt scan with [scanFailure] or, while that is null,
 * is cancelled, and whose settings allow notifications while [notificationsAllowed] is true and exact alarms while
 * [exactAllowed] is. It counts the questions about notifications and the visits to its notification and exact alarm
 * settings. The user refuses each question at once, or, when the phone [grantsWhenAsked], allows notifications a
 * moment later, as from a dialog.
 */
internal class FakePhone(@Volatile var notificationsAllowed: Boolean = true, private val grantsWhenAsked: Boolean = false) : Platform {
    @Volatile var asked = 0
    @Volatile var settingsOpened = 0
    @Volatile var exactAllowed = true
    @Volatile var exactSettingsOpened = 0
    /** How many times the app read notifications as blocked while a question was open, before its answer. */
    @Volatile var blockedWhileAsking = 0
    @Volatile private var asking = false
    @Volatile var scanFailure: ScanFailure? = null

    @Composable override fun rememberReceiptScanner(onStart: () -> Unit, onFailed: (ScanFailure) -> Unit, onResult: (ReceiptScan?) -> Unit): () -> Unit = {
        onStart()
        val failure = scanFailure
        if (failure != null) onFailed(failure) else onResult(null)
    }
    @Composable override fun rememberImportPicker(onPicked: (read: () -> ByteArray) -> Unit): () -> Unit = {}
    @Composable override fun rememberExportPicker(onPicked: (write: suspend (ByteArray) -> Boolean) -> Unit): (String) -> Unit = {}
    @Composable override fun rememberNotificationAsk(onAnswer: () -> Unit): NotificationAsk {
        val scope = rememberCoroutineScope()
        return NotificationAsk(
            allowed = {
                if (asking && !notificationsAllowed) blockedWhileAsking++
                notificationsAllowed
            },
            ask = {
                asked++
                if (!grantsWhenAsked) onAnswer()
                // A few frames later, so the screen first reads notifications as blocked while the question is open.
                else {
                    asking = true
                    scope.launch {
                        repeat(5) { withFrameNanos { } }
                        notificationsAllowed = true
                        asking = false
                        onAnswer()
                    }
                }
            },
            blocked = "Notifications are off for Tasca in the phone's settings.",
            openSettings = { settingsOpened++ },
            late = { !exactAllowed },
            allowExact = { exactSettingsOpened++ },
        )
    }
    override val version = FAKE_VERSION
}

/** A phone whose receipt scans are cancelled, with no files and notifications allowed. */
internal val NoPlatform: Platform = FakePhone()

/**
 * Fresh settings, kept in memory. The month recap is off unless [recap]: it opens over Home by itself in the first days
 * of a month when there is data in the months before, so a test about anything else would find Home covered.
 */
internal fun tempSettings(recap: Boolean = false): Settings =
    Settings(MemoryStore(if (recap) emptyPreferences() else preferencesOf(booleanPreferencesKey("monthRecap") to false)))

/**
 * A settings store that writes no file. On Windows a file store's write, which renames a new file over the old one,
 * now and then finds the old one still held open and fails, so the screens' tests keep their settings here.
 * SettingsTest keeps real files.
 */
private class MemoryStore(initial: Preferences) : DataStore<Preferences> {
    private val state = MutableStateFlow(initial)
    private val writing = Mutex()

    override val data: Flow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        writing.withLock { transform(state.value).toPreferences().also { state.value = it } }
}

/** What the settings hold once [done] is true of them: the screens save in the background. */
internal fun Settings.awaitStored(done: (Prefs) -> Boolean): Prefs {
    val deadline = System.currentTimeMillis() + 10_000
    while (true) {
        val stored = runBlocking { current() }
        if (done(stored)) return stored
        check(System.currentTimeMillis() < deadline) { "The settings were not saved: $stored" }
        Thread.sleep(20)
    }
}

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

/** How this text node is laid out. */
internal fun SemanticsNode.textLayout(): TextLayoutResult {
    val layouts = mutableListOf<TextLayoutResult>()
    config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
    return layouts.single()
}

/** Every text on screen that breaks a word across two lines, with where it breaks. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.brokenWords(): List<String> =
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
        .filter { it.layoutInfo.isPlaced }
        .mapNotNull { node ->
            val layout = node.textLayout()
            val text = layout.layoutInput.text.text
            // A line may end at a plain space or after a hyphen; the space before "€" is one that doesn't break.
            (0 until layout.lineCount - 1).map { layout.getLineEnd(it) }
                .firstOrNull { end -> end < text.length && text[end - 1] != ' ' && text[end - 1] != '-' }
                ?.let { "\"$text\" breaks after \"${text.take(it)}\"" }
        }

/** The text [matching] is drawn on one line, in the room it has; [what] names it in the failure. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.assertWhole(matching: SemanticsMatcher, what: String) {
    val layout = onNode(matching, useUnmergedTree = true).fetchSemanticsNode().textLayout()
    assertEquals(1, layout.lineCount, "$what wraps")
    val width = layout.multiParagraph.intrinsics.maxIntrinsicWidth
    assertTrue(width <= layout.layoutInput.constraints.maxWidth, "$what needs $width px of ${layout.layoutInput.constraints.maxWidth}")
}

/**
 * The whole app, as [platform] shows it, at [PX_PER_DP] and [fontScale]. Its vibrations go to [haptics], when one is
 * given.
 */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.showApp(vm: AppViewModel, fontScale: Float = 1f, haptics: HapticFeedback? = null, platform: Platform = NoPlatform) = setContent {
    CompositionLocalProvider(LocalDensity provides Density(PX_PER_DP, fontScale)) {
        if (haptics == null) TascaUi(vm, platform, mutableStateOf(null))
        else CompositionLocalProvider(LocalHapticFeedback provides haptics) { TascaUi(vm, platform, mutableStateOf(null)) }
    }
}

/** A phone that keeps what it was asked to vibrate, in order, instead of vibrating. */
internal class RecordedHaptics : HapticFeedback {
    val felt = mutableListOf<HapticFeedbackType>()
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) { felt += hapticFeedbackType }
}

/** The screen's pixels, to tell whether two moments look the same. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.pixels(): List<Int> {
    val image = onAllNodes(isRoot()).onLast().captureToImage().toAwtImage()
    return image.getRGB(0, 0, image.width, image.height, null, 0, image.width).toList()
}

/** A tab of the bar at the foot of the app, or one of Stats' pages, which read as tabs too. */
internal val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

/** The bar's four tabs alone. */
internal val isBarTab = isTab and (hasText("Home") or hasText("Accounts") or hasText("Stats") or hasText("Investments"))

/** Taps the tab, or Stats' page: performClick taps from the test's thread, where Navigation can't start the tab's screen. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.openTab(label: String) = onNode(hasText(label) and isTab).performSemanticsAction(SemanticsActions.OnClick)
