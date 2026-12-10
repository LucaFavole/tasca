package app.tasca

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.tasca.data.Account
import app.tasca.data.Ledger
import app.tasca.data.NetWorth
import app.tasca.data.NetWorthPoint
import app.tasca.data.get
import app.tasca.domain.NetWorthRange
import app.tasca.domain.today
import app.tasca.ui.Settings
import app.tasca.ui.get
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAppWidgetManager
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Made-up points over [days] days up to today, every seventh one missing, rising from 32.000 € with a wave, and an
 * account that holds today's figure, 45.900,70 €.
 */
private fun seedNetWorth(context: Context, days: Int = 730) = runBlocking {
    val ledger = Ledger.get(context)
    ledger.ensureSeeded()
    ledger.saveAccount(Account(name = "Risparmi", color = 0, initialCents = 4_590_070))
    val today = today()
    ledger.dao.insertPoints(
        (0 until days).filter { it % 7 != 3 }.map { i ->
            val cents = 3_200_000L + i * 1_904L + (120_000 * sin(i / 25.0)).toLong()
            NetWorthPoint(today.minus(days - 1 - i, DateTimeUnit.DAY), NetWorth(cents, 0, 0))
        },
    )
}

/** The texts on show, top to bottom: the title, the range, the figure, the scale's top and bottom, then the message. */
private fun View.shown(): List<String> {
    fun visible(id: Int): Boolean {
        var view: View? = findViewById(id)
        while (view != null && view != this) {
            if (view.visibility != View.VISIBLE) return false
            view = view.parent as? View
        }
        return true
    }
    fun text(id: Int) = findViewById<TextView>(id).text.toString().takeIf { visible(id) }
    return listOfNotNull(text(R.id.title), text(R.id.range), text(R.id.amount), text(R.id.high), text(R.id.low), text(R.id.message))
}

/** The line the widget drew, or null while it shows none. */
private fun View.line(): Bitmap? =
    findViewById<View>(R.id.chart).takeIf { it.visibility == View.VISIBLE }?.let { (findViewById<ImageView>(R.id.line).drawable as? BitmapDrawable)?.bitmap }

/** Placing a widget draws it in the background, so wait for it. */
private fun ShadowAppWidgetManager.awaitShown(widget: Int, expected: List<String>) {
    val deadline = System.currentTimeMillis() + 10_000
    while (getViewFor(widget).shown() != expected && System.currentTimeMillis() < deadline) Thread.sleep(20)
    assertEquals("widget $widget", expected, getViewFor(widget).shown())
}

private fun AppWidgetManager.resize(id: Int, widthDp: Int, heightDp: Int) = updateAppWidgetOptions(
    id,
    Bundle().apply {
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, widthDp)
        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, heightDp)
    },
)

/** The net worth widget shows the figure Accounts shows and the line over the Stats range, wide with its range and scale. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34])
// The widget measures its text to fit the scale, which needs the real font metrics.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NetWorthWidgetTest {
    @Test fun wideItShowsTheRangeAndARoundScaleAndSmallOnlyTheFigureAndTheLine() {
        val context: Context = ApplicationProvider.getApplicationContext()
        seedNetWorth(context)
        val manager = AppWidgetManager.getInstance(context)
        val widgets = shadowOf(manager)
        val id = widgets.createWidget(NetWorthWidget::class.java, R.layout.widget_net_worth)
        widgets.awaitShown(id, listOf("Net worth", "All", "45.900,70\u00A0€", "50.000\u00A0€", "30.000\u00A0€"))
        manager.resize(id, 320, 150)
        runBlocking { NetWorthWidget.refresh(context) }
        widgets.awaitShown(id, listOf("Net worth", "All", "45.900,70\u00A0€", "50.000\u00A0€", "30.000\u00A0€"))
        val wide = widgets.getViewFor(id).line()!!
        val density = context.resources.displayMetrics.density
        assertTrue("the line is drawn about as wide as the widget leaves it: ${wide.width}", wide.width in (200 * density).toInt()..(292 * density).toInt())
        assertEquals("the chart reads the line's way", true, widgets.getViewFor(id).findViewById<View>(R.id.chart).contentDescription?.startsWith("Net worth chart from"))

        manager.resize(id, 170, 170)
        runBlocking { NetWorthWidget.refresh(context) }
        widgets.awaitShown(id, listOf("Net worth", "45.900,70\u00A0€"))
        assertTrue("small, the line is drawn again at its size", widgets.getViewFor(id).line()!!.width < wide.width)
    }

}

/** The widget follows the Stats card's range and Hide amounts. Each class runs in a JVM of its own, with a fresh database. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34])
// The widget measures its text to fit the scale, which needs the real font metrics.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NetWorthWidgetSettingsTest {
    @Test fun itFollowsTheStatsRangeAndHidesTheAmountsWithTheApp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        seedNetWorth(context)
        val manager = AppWidgetManager.getInstance(context)
        val widgets = shadowOf(manager)
        val id = widgets.createWidget(NetWorthWidget::class.java, R.layout.widget_net_worth)
        // Placing it draws it in the background with the settings then; wait for that before changing them.
        widgets.awaitShown(id, listOf("Net worth", "All", "45.900,70\u00A0€", "50.000\u00A0€", "30.000\u00A0€"))
        manager.resize(id, 320, 150)
        val settings = Settings.get(context)
        runBlocking {
            settings.update { it.copy(netWorthRange = NetWorthRange.FIVE_YEARS) }
            NetWorthWidget.refresh(context)
        }
        widgets.awaitShown(id, listOf("Net worth", "5Y", "45.900,70\u00A0€", "50.000\u00A0€", "30.000\u00A0€"))

        runBlocking {
            settings.update { it.copy(hideAmounts = true) }
            NetWorthWidget.refresh(context)
        }
        widgets.awaitShown(id, listOf("Net worth", "5Y", "****\u00A0€"))
        val view = widgets.getViewFor(id)
        assertEquals("Amount hidden", view.findViewById<TextView>(R.id.amount).contentDescription?.toString())
        assertTrue("the line stays", view.line() != null)
        assertTrue(view.findViewById<View>(R.id.chart).contentDescription.toString().let { "€" !in it && it.isNotEmpty() })
    }

}

/** With the largest text on a short wide widget, the scale's two amounts don't fit one above the other: they go, and the line stays. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34])
// The widget measures its text to fit the scale, which needs the real font metrics.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NetWorthWidgetLargeTextTest {
    @Test fun aShortWideWidgetAtTwiceTheTextKeepsItsLineWithoutTheScale() {
        RuntimeEnvironment.setFontScale(2f)
        val context: Context = ApplicationProvider.getApplicationContext()
        seedNetWorth(context)
        val manager = AppWidgetManager.getInstance(context)
        val widgets = shadowOf(manager)
        val id = widgets.createWidget(NetWorthWidget::class.java, R.layout.widget_net_worth)
        widgets.awaitShown(id, listOf("Net worth", "All", "45.900,70\u00A0€", "50.000\u00A0€", "30.000\u00A0€"))
        manager.resize(id, 320, 110)
        runBlocking { NetWorthWidget.refresh(context) }
        widgets.awaitShown(id, listOf("Net worth", "All", "45.900,70\u00A0€"))
        val line = widgets.getViewFor(id).line()!!
        assertTrue("the line has a plot of its own: ${line.width} by ${line.height}", line.height > 0 && line.width > line.height)
    }
}

/** Before the first point, and with the chart off, the widget says why there is no line. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34])
// The widget measures its text to fit the scale, which needs the real font metrics.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NetWorthWidgetEmptyTest {
    @After fun turnBackOn() {
        Features.netWorthChart = true
    }

    @Test fun withNoPointOrTheChartOffItSaysWhyInsteadOfALine() {
        val context: Context = ApplicationProvider.getApplicationContext()
        runBlocking {
            Ledger.get(context).ensureSeeded()
            Ledger.get(context).saveAccount(Account(name = "Risparmi", color = 0, initialCents = 1_000))
        }
        val widgets = shadowOf(AppWidgetManager.getInstance(context))
        val id = widgets.createWidget(NetWorthWidget::class.java, R.layout.widget_net_worth)
        widgets.awaitShown(id, listOf("Net worth", "10,00\u00A0€", "No days recorded yet"))
        assertEquals(null, widgets.getViewFor(id).line())

        seedNetWorth(context, days = 30)
        Features.netWorthChart = false
        runBlocking { NetWorthWidget.refresh(context) }
        widgets.awaitShown(id, listOf("Net worth", "45.910,70\u00A0€", "Not available"))
    }
}

/**
 * PNGs of the widget on made-up data, small and medium, light and dark, and with amounts hidden, only when asked for:
 * ./gradlew :app:testDebugUnitTest -Pscreenshots=<folder>
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NetWorthWidgetScreenshots {
    @Test fun renderTheWidget() {
        val folder = System.getProperty("tasca.screenshots")
        assumeTrue("no screenshot folder given", folder != null)
        val context: Context = ApplicationProvider.getApplicationContext()
        val manager = AppWidgetManager.getInstance(context)
        val widgets = shadowOf(manager)
        runBlocking { Ledger.get(context).ensureSeeded() }
        val empty = widgets.createWidget(NetWorthWidget::class.java, R.layout.widget_net_worth)
        manager.resize(empty, 320, 150)
        runBlocking { NetWorthWidget.refresh(context) }
        widgets.awaitShown(empty, listOf("Net worth", "0,00\u00A0€", "No days recorded yet"))
        widgets.getViewFor(empty).png(File(folder, "net-worth-widget-empty-light.png"), 320, 150)
        seedNetWorth(context, days = 3 * 365)
        val settings = Settings.get(context)
        val sizes = listOf("medium" to (320 to 150), "small" to (170 to 170), "narrow" to (250 to 110))
        for (mode in listOf("light", "dark")) {
            if (mode == "dark") RuntimeEnvironment.setQualifiers("+night")
            for (hidden in listOf(false, true)) {
                runBlocking { settings.update { it.copy(hideAmounts = hidden, netWorthRange = NetWorthRange.ALL) } }
                for ((name, size) in sizes) {
                    val (width, height) = size
                    val id = widgets.createWidget(NetWorthWidget::class.java, R.layout.widget_net_worth)
                    awaitLine(widgets, id)
                    manager.resize(id, width, height)
                    runBlocking { NetWorthWidget.refresh(context) }
                    awaitLine(widgets, id)
                    widgets.getViewFor(id).png(File(folder, "net-worth-widget-$name-$mode${if (hidden) "-hidden" else ""}.png"), width, height)
                }
            }
        }
        // Medium, short and small at twice the text: the scale goes where its two amounts don't fit one above the other.
        runBlocking { settings.update { it.copy(hideAmounts = false) } }
        RuntimeEnvironment.setFontScale(2f)
        for ((name, size) in listOf("medium" to (320 to 150), "short" to (320 to 110), "small" to (170 to 170))) {
            val (width, height) = size
            val id = widgets.createWidget(NetWorthWidget::class.java, R.layout.widget_net_worth)
            awaitLine(widgets, id)
            manager.resize(id, width, height)
            runBlocking { NetWorthWidget.refresh(context) }
            awaitLine(widgets, id)
            widgets.getViewFor(id).png(File(folder, "net-worth-widget-$name-dark-200.png"), width, height)
        }
        RuntimeEnvironment.setFontScale(1f)
        // Five years with three years of points: the line starts partway across.
        runBlocking { settings.update { it.copy(hideAmounts = false, netWorthRange = NetWorthRange.FIVE_YEARS) } }
        val five = widgets.createWidget(NetWorthWidget::class.java, R.layout.widget_net_worth)
        awaitLine(widgets, five)
        manager.resize(five, 320, 150)
        runBlocking { NetWorthWidget.refresh(context) }
        awaitLine(widgets, five)
        widgets.getViewFor(five).png(File(folder, "net-worth-widget-medium-dark-5y.png"), 320, 150)
    }

    /** Waits for the line; [NetWorthWidgetTest] checks what the widget says, these PNGs are for looking at. */
    private fun awaitLine(widgets: ShadowAppWidgetManager, widget: Int) {
        val deadline = System.currentTimeMillis() + 10_000
        while (widgets.getViewFor(widget).line() == null && System.currentTimeMillis() < deadline) Thread.sleep(20)
        Thread.sleep(300)
    }

    /** Draws the widget at [widthDp] by [heightDp] over a mid-grey wallpaper. */
    private fun View.png(file: File, widthDp: Int, heightDp: Int) {
        val density = resources.displayMetrics.density
        val w = (widthDp * density).roundToInt()
        val h = (heightDp * density).roundToInt()
        measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply { drawColor(0xFF6B7A8A.toInt()) }.also { draw(it) }
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
