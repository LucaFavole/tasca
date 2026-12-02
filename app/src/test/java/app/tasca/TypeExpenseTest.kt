package app.tasca

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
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

/** The typing widget opens a field; Send saves the line as an expense at once, and without an amount saves nothing. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class TypeExpenseTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val ledger = Ledger.get(app)

    @Test fun theWidgetOpensTheFieldAndSendSavesTheLine() {
        ActivityScenario.launch<TypeActivity>(widgetTap()).use { scenario ->
            compose.waitUntilAtLeastOneExists(hasText("Amount, category and reason, in any order"), 30_000)
            compose.onNode(hasSetTextAction()).performTextInput("3,20 caffè cornetto")
            compose.waitUntilAtLeastOneExists(hasText("${Money.format(320)} · Caffè · cornetto"), 10_000)
            compose.onNodeWithContentDescription("Save").performClick()

            await { runBlocking { ledger.dao.allTxns() }.isNotEmpty() }
            await { var closing = false; scenario.onActivity { closing = it.isFinishing }; closing }
            val (main, coffee) = runBlocking { ledger.dao.accounts().single().id to ledger.dao.categories().first { it.name == "Caffè" }.id }
            val saved = runBlocking { ledger.dao.allTxns() }.single()
            assertEquals(
                Txn(kind = TxnKind.EXPENSE, amountCents = 320, date = today(), accountId = main, categoryId = coffee, note = "cornetto", createdAt = 0),
                saved.copy(id = 0, createdAt = 0),
            )
            assertEquals("Saved ${Money.format(320)} in Caffè", ShadowToast.getTextOfLatestToast())
        }
    }

    @Test fun withoutAnAmountNothingIsSaved() {
        ActivityScenario.launch<TypeActivity>(widgetTap()).use { scenario ->
            compose.waitUntilAtLeastOneExists(hasText("Amount, category and reason, in any order"), 30_000)
            val before = runBlocking { ledger.dao.allTxns() }
            compose.onNode(hasSetTextAction()).performTextInput("caffè cornetto")
            compose.waitUntilAtLeastOneExists(hasText("Add an amount"), 10_000)
            compose.onNodeWithContentDescription("Save").assertIsNotEnabled()
            compose.onNode(hasSetTextAction()).performImeAction()
            compose.waitForIdle()

            scenario.onActivity { assertFalse(it.isFinishing) }
            assertEquals(before, runBlocking { ledger.dao.allTxns() })
        }
    }

    /** Places the widget, waits for it to become tappable and returns what a tap starts. */
    private fun widgetTap(): Intent {
        val widgets = shadowOf(AppWidgetManager.getInstance(app))
        val id = widgets.createWidget(TypeWidget::class.java, R.layout.widget_type)
        await { widgets.getViewFor(id).findViewById<View>(R.id.root).hasOnClickListeners() }
        return shadowOf(TypeActivity.pending(app)).savedIntent.also { assertEquals(TypeActivity::class.java.name, it.component?.className) }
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
