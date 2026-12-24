package app.tasca

import android.appwidget.AppWidgetManager
import android.content.Context
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.tasca.data.Ledger
import app.tasca.data.get
import app.tasca.domain.Money
import app.tasca.ui.Settings
import app.tasca.ui.get
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A new currency picked in Settings shows on the widgets at once, without waiting for a change in the ledger or the
 * 23:00 job. The app itself repaints them, so this runs Tasca's own Application.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = TascaApp::class, sdk = [34])
class CurrencyWidgetTest {
    @Test fun aNewCurrencyShowsOnTheWidgetsAtOnce() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val settings = Settings.get(context)
        Ledger.get(context).ensureSeeded()
        val widgets = shadowOf(AppWidgetManager.getInstance(context))
        val id = widgets.createWidget(LeftWidget::class.java, R.layout.widget_left)
        fun amount() = widgets.getViewFor(id).findViewById<TextView>(R.id.amount).text.toString()
        val euros = Money.format(0)
        awaitShown(euros, ::amount)
        // The repaint after the ledger first opens comes half a second later; let it pass, so only the new currency
        // can repaint the widget below.
        Thread.sleep(1_500)
        try {
            // As Settings › Currency does: the amounts' currency at once, then the stored one, which the app watches.
            Money.currency = "USD"
            settings.update { it.copy(currency = "USD") }
            awaitShown(Money.format(0), ::amount)
        } finally {
            Money.currency = "EUR"
            settings.update { it.copy(currency = "EUR") }
        }
    }

    /** The widget draws in the background, so wait for it to show [expected]. */
    private fun awaitShown(expected: String, shown: () -> String) {
        val deadline = System.currentTimeMillis() + 10_000
        while (shown() != expected && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals(expected, shown())
    }
}
