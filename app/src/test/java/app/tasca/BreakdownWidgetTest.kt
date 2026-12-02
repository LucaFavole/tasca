package app.tasca

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.tasca.data.Fund
import app.tasca.data.Holding
import app.tasca.data.Ledger
import app.tasca.data.LookThrough
import app.tasca.data.get
import app.tasca.domain.AssetClass
import app.tasca.domain.CapSize
import app.tasca.domain.Sector
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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

/** Made-up holdings: a stock ETF worth 6.000,00 with extraETF data, and a bond ETF worth 4.000,00 that stays out. */
private fun seedPortfolio(context: Context) = runBlocking {
    val ledger = Ledger.get(context)
    ledger.ensureSeeded()
    val main = ledger.dao.accounts().single().id
    ledger.dao.upsertHolding(Holding(1, main, "TASCA-WORLD.TEST", "World ETF", 10.0, 600_000))
    ledger.dao.upsertHolding(Holding(2, main, "TASCA-BOND.TEST", "Bond ETF", 5.0, 400_000))
    ledger.dao.upsertFund(world)
    ledger.dao.upsertFund(Fund("TASCA-BOND.TEST", extraEtf = LookThrough(assets = mapOf(AssetClass.BONDS to 1.0), fetchedAt = 1)))
}

private val world = Fund(
    "TASCA-WORLD.TEST",
    extraEtf = LookThrough(
        assets = mapOf(AssetClass.STOCKS to 1.0),
        countries = mapOf("US" to 0.7, "JP" to 0.1, "GB" to 0.1),
        sectors = mapOf(
            Sector.TECHNOLOGY to 0.30, Sector.FINANCIAL_SERVICES to 0.20, Sector.HEALTHCARE to 0.15, Sector.INDUSTRIALS to 0.10,
            Sector.CONSUMER_CYCLICAL to 0.10, Sector.COMMUNICATION_SERVICES to 0.08, Sector.ENERGY to 0.07,
        ),
        sizes = mapOf(CapSize.LARGE to 0.85, CapSize.MID to 0.15),
        fetchedAt = 1,
    ),
)

private val kinds = listOf(RegionsWidget::class.java, SectorsWidget::class.java, SizesWidget::class.java)

/** The title, the centre's percent while the donut shows, each legend line, then the message while it shows. */
private fun View.shown(): List<String> {
    fun text(id: Int) = findViewById<TextView>(id).text.toString()
    fun visible(id: Int) = findViewById<View>(id).visibility == View.VISIBLE
    val legend = findViewById<ViewGroup>(R.id.legend)
    val lines = (0 until legend.childCount).map { i ->
        legend.getChildAt(i).let { it.findViewById<TextView>(R.id.label).text.toString() + " " + it.findViewById<TextView>(R.id.percent).text }
    }
    return listOf(text(R.id.title)) + listOfNotNull(text(R.id.centre).takeIf { visible(R.id.donut) }) + lines +
        listOfNotNull(text(R.id.message).takeIf { visible(R.id.message) })
}

/** Placing a widget draws it in the background, so wait for it. */
private fun ShadowAppWidgetManager.awaitShown(widget: Int, expected: List<String>) {
    val deadline = System.currentTimeMillis() + 10_000
    while (getViewFor(widget).shown() != expected && System.currentTimeMillis() < deadline) Thread.sleep(20)
    assertEquals("widget $widget", expected, getViewFor(widget).shown())
}

/** Each breakdown widget shows the dashboard's parts and percents of the stock part, with no amounts. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34])
class BreakdownWidgetTest {
    @Test fun eachWidgetShowsItsDonutsPercents() {
        val context: Context = ApplicationProvider.getApplicationContext()
        seedPortfolio(context)
        val widgets = shadowOf(AppWidgetManager.getInstance(context))
        val (regions, sectors, sizes) = kinds.map { widgets.createWidget(it, R.layout.widget_breakdown) }
        widgets.awaitShown(
            regions,
            listOf("Regions", "70,0%", "North America 70,0%", "Europe 10,0%", "Japan 10,0%", "Other or no data 10,0%"),
        )
        widgets.awaitShown(
            sectors,
            listOf(
                "Sectors", "30,0%", "Technology 30,0%", "Financial services 20,0%", "Healthcare 15,0%",
                "Consumer cyclical 10,0%", "Industrials 10,0%", "Other sectors 15,0%",
            ),
        )
        widgets.awaitShown(sizes, listOf("Company size", "85,0%", "Large cap 85,0%", "Mid cap 15,0%"))
    }

    @Test fun atItsDefaultSquareSizeAWidgetIsTheDonutAloneWithItsLargestPartNamed() {
        val context: Context = ApplicationProvider.getApplicationContext()
        seedPortfolio(context)
        val manager = AppWidgetManager.getInstance(context)
        val widgets = shadowOf(manager)
        val regions = widgets.createWidget(RegionsWidget::class.java, R.layout.widget_breakdown)
        widgets.awaitShown(regions, listOf("Regions", "70,0%", "North America 70,0%", "Europe 10,0%", "Japan 10,0%", "Other or no data 10,0%"))
        manager.updateAppWidgetOptions(regions, android.os.Bundle().apply { putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 170) })
        runBlocking { BreakdownWidget.refresh(context) }
        widgets.awaitShown(regions, listOf("Regions", "70,0%"))
        assertEquals("N. America", widgets.getViewFor(regions).findViewById<TextView>(R.id.centre_label).text.toString())
    }
}

/** Before Update fund data the widgets say to tap it, and they draw the donut once the app stores fund data. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34])
class BreakdownWidgetEmptyTest {
    @Test fun widgetsAskForFundDataThenShowItAfterARefresh() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val ledger = Ledger.get(context)
        runBlocking {
            ledger.ensureSeeded()
            ledger.dao.upsertHolding(Holding(1, ledger.dao.accounts().single().id, "TASCA-WORLD.TEST", "World ETF", 10.0, 600_000))
        }
        val widgets = shadowOf(AppWidgetManager.getInstance(context))
        val ids = kinds.map { widgets.createWidget(it, R.layout.widget_breakdown) }
        ids.zip(listOf("Regions", "Sectors", "Company size")).forEach { (id, title) ->
            widgets.awaitShown(id, listOf(title, "Open Tasca and tap Update fund data"))
        }

        runBlocking {
            ledger.dao.upsertFund(world)
            BreakdownWidget.refresh(context)
        }
        widgets.awaitShown(ids[2], listOf("Company size", "85,0%", "Large cap 85,0%", "Mid cap 15,0%"))
    }
}

/** With the investment breakdown off in the code, a placed widget says it is not available instead of its donut. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34])
class BreakdownWidgetOffTest {
    @After fun turnBackOn() {
        Features.investmentBreakdown = true
    }

    @Test fun offEachWidgetSaysItIsNotAvailable() {
        Features.investmentBreakdown = false
        val context: Context = ApplicationProvider.getApplicationContext()
        seedPortfolio(context)
        val widgets = shadowOf(AppWidgetManager.getInstance(context))
        val ids = kinds.map { widgets.createWidget(it, R.layout.widget_breakdown) }
        ids.zip(listOf("Regions", "Sectors", "Company size")).forEach { (id, title) ->
            widgets.awaitShown(id, listOf(title, "Not available"))
        }
    }
}

/**
 * PNGs of the widgets in light and dark mode, at a typical 4x2 size and at a narrow one, only when asked for:
 * ./gradlew :app:testDebugUnitTest -Pscreenshots=<folder>
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BreakdownWidgetScreenshots {
    @Test fun renderEachWidget() {
        val folder = System.getProperty("tasca.screenshots")
        assumeTrue("no screenshot folder given", folder != null)
        val context: Context = ApplicationProvider.getApplicationContext()
        val manager = AppWidgetManager.getInstance(context)
        val widgets = shadowOf(manager)
        val ledger = Ledger.get(context)
        runBlocking {
            ledger.ensureSeeded()
            ledger.dao.upsertHolding(Holding(1, ledger.dao.accounts().single().id, "TASCA-WORLD.TEST", "World ETF", 10.0, 600_000))
        }
        val empty = widgets.createWidget(SizesWidget::class.java, R.layout.widget_breakdown)
        widgets.awaitShown(empty, listOf("Company size", "Open Tasca and tap Update fund data"))
        widgets.getViewFor(empty).png(File(folder, "widget-empty-light.png"), 320, 150)
        seedPortfolio(context)
        for (mode in listOf("light", "dark")) {
            if (mode == "dark") RuntimeEnvironment.setQualifiers("+night")
            for (kind in kinds) {
                val id = widgets.createWidget(kind, R.layout.widget_breakdown)
                widgets.awaitDrawn(id)
                val name = kind.simpleName.removeSuffix("Widget").lowercase()
                widgets.getViewFor(id).png(File(folder, "widget-$name-$mode.png"), 320, 150)
                widgets.getViewFor(id).png(File(folder, "widget-$name-$mode-narrow.png"), 250, 150)
                manager.updateAppWidgetOptions(id, android.os.Bundle().apply { putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 170) })
                runBlocking { BreakdownWidget.refresh(context) }
                Thread.sleep(500)
                widgets.getViewFor(id).png(File(folder, "widget-$name-$mode-alone.png"), 170, 170)
            }
        }
    }

    /** Waits for the donut's legend; [BreakdownWidgetTest] checks what it says, these PNGs are for looking at. */
    private fun ShadowAppWidgetManager.awaitDrawn(widget: Int) {
        val deadline = System.currentTimeMillis() + 10_000
        while (getViewFor(widget).findViewById<ViewGroup>(R.id.legend).childCount == 0 && System.currentTimeMillis() < deadline) Thread.sleep(20)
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
