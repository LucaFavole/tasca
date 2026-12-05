package app.tasca

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Looper
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import org.junit.Assume.assumeTrue
import org.robolectric.annotation.GraphicsMode
import java.io.File
import android.view.View
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.tasca.data.Ledger
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.data.get
import app.tasca.domain.Money
import app.tasca.domain.today
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** The typing widget opens a field; Send saves the line as an expense at once, and saves nothing without a clear amount. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class TypingWidgetTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val ledger = Ledger.get(app)

    @Test fun theWidgetOpensTheFieldAndSendSavesTheLine() {
        ActivityScenario.launch<TypingActivity>(widgetTap()).use { scenario ->
            compose.waitUntilAtLeastOneExists(hasText("Amount, category and reason, in any order"), 30_000)
            compose.onNode(hasSetTextAction()).performTextInput("3,20 caffè cornetto")
            compose.waitUntilAtLeastOneExists(hasText("${Money.format(320)} · Caffè · cornetto"), 10_000)
            compose.onNodeWithContentDescription("Save").performClick()

            await { var closing = false; scenario.onActivity { closing = it.isFinishing }; closing }
            await { ShadowToast.getTextOfLatestToast() != null }
            val main = runBlocking { ledger.dao.accounts() }.single().id
            val coffee = runBlocking { ledger.dao.categories() }.first { it.name == "Caffè" }.id
            val saved = runBlocking { ledger.dao.allTxns() }.single()
            assertEquals(
                Txn(
                    kind = TxnKind.EXPENSE, amountCents = 320, date = today(), accountId = main, categoryId = coffee,
                    note = "cornetto", createdAt = 0,
                ),
                saved.copy(id = 0, createdAt = 0),
            )
            assertEquals("Saved ${Money.format(320)} · Caffè · cornetto", ShadowToast.getTextOfLatestToast())
        }
    }

    @Test fun withoutAClearAmountNothingIsSaved() {
        ActivityScenario.launch<TypingActivity>(widgetTap()).use { scenario ->
            compose.waitUntilAtLeastOneExists(hasText("Amount, category and reason, in any order"), 30_000)
            val before = runBlocking { ledger.dao.allTxns() }
            compose.onNode(hasSetTextAction()).performTextInput("caffè cornetto")
            compose.waitUntilAtLeastOneExists(hasText("Add an amount"), 10_000)
            compose.onNodeWithContentDescription("Save").assertIsNotEnabled()
            compose.onNode(hasSetTextAction()).performImeAction()
            compose.waitForIdle()

            compose.onNode(hasSetTextAction()).performTextReplacement("2 birre 10")
            compose.waitUntilAtLeastOneExists(hasText("Which number is the amount? Put € next to it"), 10_000)
            compose.onNodeWithContentDescription("Save").assertIsNotEnabled()

            scenario.onActivity { assertFalse(it.isFinishing) }
            assertEquals(before, runBlocking { ledger.dao.allTxns() })
        }
    }

    @Test fun aKnownNoteIsGuessedAndAChipChangesTheCategory() {
        seedFakeHistory(ledger)
        ActivityScenario.launch<TypingActivity>(widgetTap()).use {
            compose.waitUntilAtLeastOneExists(hasText("Amount, category and reason, in any order"), 30_000)
            compose.onNode(hasSetTextAction()).performTextInput("12 esselunga")
            compose.waitUntilAtLeastOneExists(hasText("${Money.format(1_200)} · Alimentari · esselunga"), 10_000)
            compose.onNode(hasText("Trasporti") and hasClickAction()).performClick()
            compose.waitUntilAtLeastOneExists(hasText("${Money.format(1_200)} · Trasporti · esselunga"), 10_000)
            compose.onNode(hasText("Trasporti") and hasClickAction()).performClick()
            compose.waitUntilAtLeastOneExists(hasText("${Money.format(1_200)} · Alimentari · esselunga"), 10_000)

            compose.onNode(hasText("Trasporti") and hasClickAction()).performClick()
            compose.onNode(hasSetTextAction()).performTextReplacement("3 caffè")
            compose.waitUntilAtLeastOneExists(hasText("${Money.format(300)} · Caffè"), 10_000)
        }
    }

    /** Places the widget, waits for it to become tappable and returns what a tap starts. */
    private fun widgetTap(): Intent {
        val widgets = shadowOf(AppWidgetManager.getInstance(app))
        val id = widgets.createWidget(TypingWidget::class.java, R.layout.widget_typing)
        await { widgets.getViewFor(id).findViewById<View>(R.id.root).hasOnClickListeners() }
        val tap = shadowOf(TypingActivity.pending(app)).savedIntent
        assertEquals(TypingActivity::class.java.name, tap.component?.className)
        return tap
    }

    /** Waits for work done in the background, such as drawing a widget or saving. */
    private fun await(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!done() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        assertEquals("waited 10 s", true, done())
    }
}

/** 36 made-up expenses, so the guesser has enough history to suggest and pre-select. */
internal fun seedFakeHistory(ledger: Ledger) = runBlocking {
    ledger.ensureSeeded()
    val main = ledger.dao.accounts().first().id
    val cats = ledger.dao.categories().associateBy { it.name }
    val notes = listOf("Esselunga" to "Alimentari", "benzina" to "Trasporti", "cappuccino" to "Caffè")
    ledger.dao.insertTxns((0 until 36).map { i ->
        val (note, cat) = notes[i % 3]
        Txn(kind = TxnKind.EXPENSE, amountCents = 1_000L + i, date = today(), accountId = main,
            categoryId = cats.getValue(cat).id, note = note)
    })
}

/**
 * A PNG of the typing window with its category chips, from made-up expenses, only when asked for:
 * ./gradlew :app:testDebugUnitTest --tests app.tasca.TypingWidgetScreenshots -Pscreenshots=<folder>
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TypingWidgetScreenshots {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun theChips() {
        val folder = System.getProperty("tasca.screenshots")
        assumeTrue("no screenshot folder given", folder != null)
        val app = ApplicationProvider.getApplicationContext<Application>()
        seedFakeHistory(Ledger.get(app))
        ActivityScenario.launch<TypingActivity>(Intent(app, TypingActivity::class.java)).use {
            compose.waitUntilAtLeastOneExists(hasText("Amount, category and reason, in any order"), 30_000)
            compose.onNode(hasSetTextAction()).performTextInput("12 esselunga")
            compose.waitUntilAtLeastOneExists(hasText("${Money.format(1_200)} · Alimentari · esselunga"), 10_000)
            val image = compose.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap()
            File(folder).mkdirs()
            File(folder, "typing-widget-chips.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
