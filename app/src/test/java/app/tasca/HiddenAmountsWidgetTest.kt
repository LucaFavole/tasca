package app.tasca

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Context
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.tasca.data.Account
import app.tasca.data.Ledger
import app.tasca.data.WidgetFigure
import app.tasca.data.get
import app.tasca.domain.Money
import app.tasca.ui.Settings
import app.tasca.ui.get
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** With Hide amounts on, a balance widget shows the mask in a plain colour unless it shows the default expense account, and shows its balance again once it is off. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34])
class HiddenAmountsWidgetTest {
    @Test fun aBalanceWidgetHidesItsAmountWithTheAppUnlessItShowsTheDefaultAccount() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val ledger = Ledger.get(context)
        ledger.ensureSeeded()
        val main = ledger.dao.accounts().first { it.name == "Main" }.id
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
        LeftWidget.setFigure(context, id, WidgetFigure.Total)
        LeftWidget.refresh(context)

        assertEquals("Total", title())
        assertEquals("****\u00A0€", amount().text.toString())
        assertEquals("Amount hidden", amount().contentDescription?.toString())
        val mask = amount().text.toString()
        val masked = amount().currentTextColor

        LeftWidget.setFigure(context, id, WidgetFigure.Account(card))
        LeftWidget.refresh(context)
        assertEquals("Carta", title())
        assertEquals(mask, amount().text.toString())
        assertEquals("Amount hidden", amount().contentDescription?.toString())
        assertEquals("a hidden debt is not drawn in the expense red", masked, amount().currentTextColor)

        LeftWidget.setFigure(context, id, WidgetFigure.Account(main))
        LeftWidget.refresh(context)
        assertEquals("Main", title())
        assertEquals(Money.format(0), amount().text.toString())
        assertEquals(null, amount().contentDescription)
        assertNotEquals(amount().currentTextColor, masked)

        settings.update { it.copy(hideAmounts = false) }
        LeftWidget.setFigure(context, id, WidgetFigure.Account(card))
        LeftWidget.refresh(context)
        assertEquals("Carta", title())
        assertEquals(Money.format(-1_250), amount().text.toString())
        assertEquals(null, amount().contentDescription)
        assertNotEquals(amount().currentTextColor, masked)
    }
}
