package app.tasca

import android.app.Application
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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A new currency picked in Settings shows on the widgets at once, as a new theme does, without waiting for a change
 * in the ledger or the 23:00 job.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34])
class CurrencyWidgetTest {
    @Test fun aNewCurrencyShowsOnTheWidgetsAtOnce() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        Ledger.get(context).ensureSeeded()
        val widgets = shadowOf(AppWidgetManager.getInstance(context))
        val id = widgets.createWidget(LeftWidget::class.java, R.layout.widget_left)
        fun amount() = widgets.getViewFor(id).findViewById<TextView>(R.id.amount).text.toString()
        awaitShown(Money.format(0), ::amount)

        // The settings as the app watches them, from before the change.
        val prefs = MutableStateFlow(Settings.get(context).current())
        val watching = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { repaintWidgetsOnChanges(context, prefs) }
        try {
            // As Settings › Currency does: the amounts' currency at once, then the stored one.
            Money.currency = "USD"
            prefs.update { it.copy(currency = "USD") }
            awaitShown(Money.format(0), ::amount)
        } finally {
            watching.cancel()
            Money.currency = "EUR"
        }
    }

    /** The widget draws in the background, so wait for it to show [expected]. */
    private fun awaitShown(expected: String, shown: () -> String) {
        val deadline = System.currentTimeMillis() + 10_000
        while (shown() != expected && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals(expected, shown())
    }
}
