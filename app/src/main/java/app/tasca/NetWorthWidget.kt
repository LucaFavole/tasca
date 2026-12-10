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
import android.graphics.Path
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import app.tasca.data.Ledger
import app.tasca.data.get
import app.tasca.domain.WidgetSeries
import app.tasca.domain.today
import app.tasca.ui.Settings
import app.tasca.ui.WidgetNetWorth
import app.tasca.ui.get
import app.tasca.ui.theme.WidgetColors
import app.tasca.ui.widgetNetWorth
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Home-screen widget with today's net worth, the figure Accounts shows, and its line over the Stats card's range, as
 * [WidgetNetWorth] has them for both phones. Small, it is the figure and the line. Once wide enough, it adds the range
 * and a faint rule at the line's bottom and top, each with its round amount while amounts show. It draws what is
 * stored and never fetches; a tap opens Stats at the Net worth card.
 */
class NetWorthWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = inBackground {
        update(context, manager, ids)
    }

    /** The line is drawn at the widget's size, so a new size draws it again. */
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        onUpdate(context, manager, intArrayOf(id))

    /** An app update resets placed widgets to their empty layout, so redraw them as soon as it lands. */
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return super.onReceive(context, intent)
        val manager = AppWidgetManager.getInstance(context)
        onUpdate(context, manager, manager.getAppWidgetIds(ComponentName(context, NetWorthWidget::class.java)))
    }

    companion object {
        /** The width, in dp, from which the widget shows the range and the scale, as the breakdown widgets show their legend. */
        private const val WIDE = 250

        suspend fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, NetWorthWidget::class.java))
            if (ids.isNotEmpty()) update(context, manager, ids)
        }

        /** Opens Stats scrolled to the Net worth card. */
        internal fun opening(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 300,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_NET_WORTH, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** One redraw at a time: a resize, the app's redraws and the daily job can come together, and the last one asked for lands last. */
        private val drawing = Mutex()

        /**
         * The line and the rules are white shapes on layers of their own, tinted like the other widgets' shapes, so
         * they follow the phone between light and dark mode as the texts do.
         */
        private suspend fun update(context: Context, manager: AppWidgetManager, ids: IntArray) = drawing.withLock {
            val prefs = Settings.get(context).current()
            val shown = Ledger.get(context).widgetNetWorth(prefs.netWorthRange, today(), prefs.widgetsHideAmounts)
            val paint = WidgetPaint.of(context)
            for (id in ids) manager.updateAppWidget(id, RemoteViews(context.packageName, R.layout.widget_net_worth).apply {
                val options = manager.getAppWidgetOptions(id)
                // In portrait, which is how a phone mostly shows its home screen, a widget is its least width and its most height.
                val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
                // A host that gives no size gets the wide widget, as the breakdown widgets give their legend.
                val wide = width == 0 || width >= WIDE
                val series = shown.series
                val plot = Plot.of(
                    context, width.takeIf { it > 0 } ?: 320, height.takeIf { it > 0 } ?: 150, wide,
                    listOfNotNull(shown.highLabel, shown.lowLabel).takeIf { wide && it.size == 2 },
                )
                val labels = plot.labels
                setTextViewText(R.id.range, shown.range.label)
                setViewVisibility(R.id.range, if (wide && series != null) View.VISIBLE else View.GONE)
                setTextViewText(R.id.amount, shown.amount)
                setContentDescription(R.id.amount, if (shown.hidden) "Amount hidden" else null)
                setTextViewText(R.id.message, shown.message)
                setViewVisibility(R.id.message, if (shown.message == null) View.GONE else View.VISIBLE)
                setViewVisibility(R.id.chart, if (series == null) View.GONE else View.VISIBLE)
                setContentDescription(R.id.chart, shown.description)
                setViewVisibility(R.id.scale, if (labels == null) View.GONE else View.VISIBLE)
                labels?.let { (high, low) ->
                    setTextViewText(R.id.high, high)
                    setTextViewText(R.id.low, low)
                }
                with(paint) {
                    tint(R.id.bg) { it.background }
                    text(R.id.title) { it.subtext }
                    text(R.id.range) { it.subtext }
                    text(R.id.amount) { it.text }
                    text(R.id.message) { it.subtext }
                    text(R.id.high) { it.subtext }
                    text(R.id.low) { it.subtext }
                    if (series != null) {
                        setImageViewBitmap(R.id.line, line(series, plot))
                        tint(R.id.line) { it.accent }
                        setViewVisibility(R.id.grid, if (wide) View.VISIBLE else View.GONE)
                        if (wide) {
                            setImageViewBitmap(R.id.grid, rules(plot))
                            tint(R.id.grid) { it.subtext }
                        }
                    }
                }
                setOnClickPendingIntent(R.id.root, opening(context))
            })
        }

        /**
         * The line on a transparent mask of the plot's size, with the area under it at the Stats card's 12 %, from 0 on
         * the range's first day to 1 today; a single day is a dot. ALPHA_8 keeps it small.
         */
        private fun line(series: WidgetSeries, plot: Plot): Bitmap {
            val bitmap = Bitmap.createBitmap(plot.width, plot.height, Bitmap.Config.ALPHA_8)
            val canvas = Canvas(bitmap)
            val low = series.scale.low
            val span = (series.scale.high - low).coerceAtLeast(1).toFloat()
            fun x(position: Float) = plot.stroke / 2 + position * (plot.width - plot.stroke)
            fun y(cents: Long) = plot.bottom - (cents - low) / span * (plot.bottom - plot.top)
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = plot.stroke
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            if (series.values.size == 1) {
                // A dot as wide as the line is thick, kept whole at either end.
                val radius = plot.stroke
                val x = radius + series.positions[0] * (plot.width - 2 * radius)
                canvas.drawCircle(x, y(series.values[0]).coerceIn(radius, plot.height - radius), radius, stroke.apply { style = Paint.Style.FILL })
                return bitmap
            }
            val path = Path()
            series.positions.zip(series.values).forEachIndexed { i, (position, cents) ->
                if (i == 0) path.moveTo(x(position), y(cents)) else path.lineTo(x(position), y(cents))
            }
            val under = Path(path).apply {
                lineTo(x(series.positions.last()), plot.bottom)
                lineTo(x(series.positions.first()), plot.bottom)
                close()
            }
            canvas.drawPath(under, Paint(Paint.ANTI_ALIAS_FLAG).apply { alpha = (255 * 0.12f).roundToInt() })
            canvas.drawPath(path, stroke)
            return bitmap
        }

        /** The faint rules at the line's bottom and top, where the scale's two amounts sit, on a mask of the plot's size. */
        private fun rules(plot: Plot): Bitmap {
            val bitmap = Bitmap.createBitmap(plot.width, plot.height, Bitmap.Config.ALPHA_8)
            val rule = Paint().apply {
                strokeWidth = plot.rule
                alpha = (255 * 0.35f).roundToInt()
            }
            Canvas(bitmap).apply {
                drawLine(0f, plot.top, plot.width.toFloat(), plot.top, rule)
                drawLine(0f, plot.bottom, plot.width.toFloat(), plot.bottom, rule)
            }
            return bitmap
        }

        /** The theme's accent, which the Stats card draws its net worth line in; the voice button has it too. */
        private val WidgetColors.accent get() = voice
    }
}

/**
 * Where the line goes, in pixels: a plot [width] by [height], drawn between [top] and [bottom]. On the wide widget with
 * its two amounts, [labels], these are the middles of the amounts, so each rule runs through its own; otherwise the
 * line only keeps clear of the edges. The sizes follow widget_net_worth.xml, with the text at the phone's font size.
 */
private class Plot(
    val width: Int, val height: Int, val top: Float, val bottom: Float, val stroke: Float, val rule: Float, val labels: List<String>?,
) {
    companion object {
        /**
         * The plot for a widget of [widthDp] by [heightDp], with the scale's two amounts [labels] when they are given and
         * fit one above the other: with large text on a short widget they don't, and the line shows without them.
         */
        fun of(context: Context, widthDp: Int, heightDp: Int, wide: Boolean, labels: List<String>?): Plot {
            val metrics = context.resources.displayMetrics
            fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, metrics)
            fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, metrics)
            fun lineHeight(size: Float) = Paint().apply { textSize = sp(size) }.fontMetricsInt.let { it.bottom - it.top }
            // The padding, the title row, the figure and the gap above the chart.
            val height = (dp(heightDp - 24f - 30f - 6f) - lineHeight(12f)).roundToInt().coerceAtLeast(dp(16f).roundToInt())
            val labelled = labels?.takeIf { height >= 2 * lineHeight(10f) }
            val label = Paint().apply { textSize = sp(10f) }
            val scale = labelled?.let { dp(6f) + it.maxOf(label::measureText) } ?: 0f
            val width = (dp(widthDp - 28f) - scale).roundToInt().coerceAtLeast(1)
            val stroke = dp(3f)
            val edge = (if (wide && labelled != null) maxOf(lineHeight(10f) / 2f, stroke) else stroke).coerceAtMost(height / 2f)
            return Plot(width, height, edge, height - edge, stroke, ceil(dp(1f)), labelled)
        }
    }
}
