package app.tasca

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.widget.RemoteViews
import app.tasca.data.Ledger
import app.tasca.data.get
import app.tasca.ui.BreakdownChart
import app.tasca.ui.DonutPart
import app.tasca.ui.PartColor
import app.tasca.ui.components.DonutArc
import app.tasca.ui.components.donutArcs
import app.tasca.ui.theme.WidgetColors

/**
 * Home-screen widget with one donut of Stats › Investments, the same parts in the same colours, with percents but no
 * amounts. It draws what is stored and never fetches; tapping it opens Stats on Investments.
 */
abstract class BreakdownWidget(private val chart: BreakdownChart) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = inBackground {
        update(context, manager, ids, chart)
    }

    /** An app update resets placed widgets to their empty layout, so redraw them as soon as it lands. */
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: android.os.Bundle) =
        onUpdate(context, manager, intArrayOf(id))

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return super.onReceive(context, intent)
        val manager = AppWidgetManager.getInstance(context)
        onUpdate(context, manager, manager.getAppWidgetIds(ComponentName(context, javaClass)))
    }

    companion object {
        private val kinds = mapOf(
            RegionsWidget::class.java to BreakdownChart.REGIONS,
            SectorsWidget::class.java to BreakdownChart.SECTORS,
            SizesWidget::class.java to BreakdownChart.SIZES,
        )

        /** One layer per part the largest donut can have: five sectors, Other sectors and No data. */
        private val ARCS = listOf(R.id.arc0, R.id.arc1, R.id.arc2, R.id.arc3, R.id.arc4, R.id.arc5, R.id.arc6)

        suspend fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            for ((type, chart) in kinds) {
                val ids = manager.getAppWidgetIds(ComponentName(context, type))
                if (ids.isNotEmpty()) update(context, manager, ids, chart)
            }
        }

        internal fun opening(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 200,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_INVESTMENTS, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /**
         * Each part is a white arc on its own layer, tinted like the other widgets' shapes, so the donut follows the
         * phone between light and dark mode as their colours do.
         */
        private suspend fun update(context: Context, manager: AppWidgetManager, ids: IntArray, chart: BreakdownChart) {
            val dao = Ledger.get(context).dao
            val shown = chart.widget(dao.holdings(), dao.quotes().associateBy { it.symbol }, dao.funds())
            val paint = WidgetPaint.of(context)
            val arcs = donutArcs(shown.parts.map { it.cents })
            for (id in ids) manager.updateAppWidget(id, RemoteViews(context.packageName, layout(manager, id)).apply {
                val alone = layoutId == R.layout.widget_breakdown_donut
                val size = context.resources.getDimensionPixelSize(if (alone) R.dimen.widget_donut_alone else R.dimen.widget_donut)
                val ring = context.resources.getDimension(if (alone) R.dimen.widget_donut_alone_ring else R.dimen.widget_donut_ring)
                setTextViewText(R.id.title, chart.title)
                setTextViewText(R.id.message, shown.message)
                setViewVisibility(R.id.message, if (shown.message == null) View.GONE else View.VISIBLE)
                setViewVisibility(R.id.donut, if (shown.parts.isEmpty()) View.GONE else View.VISIBLE)
                setTextViewText(R.id.centre, shown.parts.firstOrNull()?.percent)
                setTextViewText(R.id.centre_label, shown.parts.firstOrNull()?.label)
                removeAllViews(R.id.legend)
                with(paint) {
                    tint(R.id.bg) { it.background }
                    text(R.id.title) { it.subtext }
                    text(R.id.message) { it.subtext }
                    text(R.id.centre) { it.text }
                    text(R.id.centre_label) { it.subtext }
                    ARCS.forEachIndexed { i, id ->
                        val part = shown.parts.getOrNull(i)?.takeIf { arcs[i].sweep > 0f }
                        setViewVisibility(id, if (part == null) View.GONE else View.VISIBLE)
                        if (part != null) {
                            setImageViewBitmap(id, arc(size, ring, arcs[i]))
                            tint(id) { it.of(part.color) }
                        }
                    }
                    shown.parts.take(legendRows(manager, id, alone)).forEach { addView(R.id.legend, legendRow(context, paint, it, short = alone)) }
                }
                setOnClickPendingIntent(R.id.root, opening(context))
            })
        }

        /**
         * The donut alone, as the widget is placed by default, or with its legend once it is made wide enough for one.
         * A host that gives no size gets the legend.
         */
        private fun layout(manager: AppWidgetManager, id: Int): Int {
            val width = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
            return if (width in 1 until 250) R.layout.widget_breakdown_donut else R.layout.widget_breakdown
        }

        /**
         * How many legend rows fit at the widget's current height, the largest parts first: under the title beside the
         * donut, or under the donut when it stands [alone], where three or four names are all there is room for.
         */
        private fun legendRows(manager: AppWidgetManager, id: Int, alone: Boolean): Int {
            val height = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).takeIf { it > 0 } ?: 150
            return if (alone) ((height - 100) / 16).coerceIn(3, 4) else ((height - 40) / 16).coerceIn(3, ARCS.size)
        }

        /** Names short enough for a row of the square widget. */
        private val SHORT = mapOf(
            "North America" to "N. America", "Emerging markets" to "Emerging", "Asia-Pacific developed" to "Asia-Pac. dev.",
            "Other or no data" to "Other", "Financial services" to "Financials", "Communication services" to "Comm. services",
            "Consumer cyclical" to "Cons. cyclical", "Consumer defensive" to "Cons. defensive", "Basic materials" to "Materials",
            "Other sectors" to "Others",
        )

        private fun legendRow(context: Context, paint: WidgetPaint, part: DonutPart, short: Boolean) =
            RemoteViews(context.packageName, R.layout.widget_breakdown_row).apply {
                setTextViewText(R.id.label, if (short) SHORT[part.label] ?: part.label else part.label)
                setTextViewText(R.id.percent, part.percent)
                with(paint) {
                    tint(R.id.dot) { it.of(part.color) }
                    text(R.id.label) { it.text }
                    text(R.id.percent) { it.subtext }
                }
            }

        /** A white arc on a transparent square of [size] pixels, as a mask the widget tints; ALPHA_8 keeps it small. */
        private fun arc(size: Int, ring: Float, arc: DonutArc): Bitmap {
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8)
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = ring
            }
            val inset = ring / 2
            Canvas(bitmap).drawArc(inset, inset, size - inset, size - inset, arc.start, arc.sweep, false, stroke)
            return bitmap
        }

        private fun WidgetColors.of(color: PartColor) = when (color) {
            is PartColor.Palette -> chart[color.index]
            PartColor.Rest -> subtext
            PartColor.NoData -> noData
        }
    }
}

class RegionsWidget : BreakdownWidget(BreakdownChart.REGIONS)

class SectorsWidget : BreakdownWidget(BreakdownChart.SECTORS)

class SizesWidget : BreakdownWidget(BreakdownChart.SIZES)
