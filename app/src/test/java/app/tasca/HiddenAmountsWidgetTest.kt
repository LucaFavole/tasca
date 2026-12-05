package app.tasca

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.tasca.data.Account
import app.tasca.data.Ledger
import app.tasca.data.WidgetFigure
import app.tasca.data.get
import app.tasca.domain.Money
import app.tasca.ui.Settings
import app.tasca.ui.amountText
import app.tasca.ui.get
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** With Hide amounts on, a balance widget shows the mask in a plain colour, and shows the balance again once it is off. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34])
class HiddenAmountsWidgetTest {
    @Test fun aBalanceWidgetHidesItsAmountWithTheApp() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val ledger = Ledger.get(context)
        ledger.ensureSeeded()
        val card = ledger.saveAccount(Account(name = "Carta", color = 0, initialCents = -1_250))
        val settings = Settings.get(context)
        settings.update { it.copy(theme = ThemeMode.LIGHT, colors = ColorTheme.GRAPHITE, hideAmounts = true) }
        val widgets = shadowOf(AppWidgetManager.getInstance(context))
        val id = widgets.createWidget(LeftWidget::class.java, R.layout.widget_left)
        fun amount() = widgets.getViewFor(id).findViewById<TextView>(R.id.amount)
        fun title() = widgets.getViewFor(id).findViewById<TextView>(R.id.title).text.toString()
        // Placing a widget draws it in the background; wait for that before drawing it again from here.
        val deadline = System.currentTimeMillis() + 10_000
        while (title() == "Account" && System.currentTimeMillis() < deadline) Thread.sleep(20)
        LeftWidget.setFigure(context, id, WidgetFigure.Account(card))
        LeftWidget.refresh(context)

        assertEquals("Carta", title())
        assertEquals(amountText(-1_250, hidden = true), amount().text.toString())
        assertEquals("Amount hidden", amount().contentDescription?.toString())
        val masked = amount().currentTextColor

        settings.update { it.copy(hideAmounts = false) }
        LeftWidget.refresh(context)
        assertEquals(Money.format(-1_250), amount().text.toString())
        assertEquals(null, amount().contentDescription)
        assertNotEquals("a hidden debt is not drawn in the expense red", amount().currentTextColor, masked)
    }
}

/** With Hide amounts on, the toast after Send, which shows over whatever is on screen, leaves the amount out. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class HiddenAmountsTypingTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test fun theToastLeavesTheAmountOut() {
        runBlocking { Settings.get(app).update { it.copy(hideAmounts = true) } }
        val widgets = shadowOf(AppWidgetManager.getInstance(app))
        val id = widgets.createWidget(TypingWidget::class.java, R.layout.widget_typing)
        await { widgets.getViewFor(id).findViewById<View>(R.id.root).hasOnClickListeners() }
        ActivityScenario.launch<TypingActivity>(shadowOf(TypingActivity.pending(app)).savedIntent).use {
            compose.waitUntilAtLeastOneExists(hasText("Amount, category and reason, in any order"), 30_000)
            compose.onNode(hasSetTextAction()).performTextInput("3,20 caffè cornetto")
            // The line being typed still shows its amount.
            compose.waitUntilAtLeastOneExists(hasText("${Money.format(320)} · Caffè · cornetto"), 10_000)
            compose.onNodeWithContentDescription("Save").performClick()
            await { ShadowToast.getTextOfLatestToast() != null }
            assertEquals("Saved Caffè · cornetto", ShadowToast.getTextOfLatestToast())
            assertEquals(320L, runBlocking { Ledger.get(app).dao.allTxns() }.single().amountCents)
        }
    }

    private fun await(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!done() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        assertEquals("waited 10 s", true, done())
    }
}
