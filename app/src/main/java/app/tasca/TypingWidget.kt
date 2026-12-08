package app.tasca

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import app.tasca.data.Ledger
import app.tasca.data.get
import app.tasca.ui.Settings
import app.tasca.ui.TypingChoices
import app.tasca.ui.TypingSheet
import app.tasca.ui.TypingStatus
import app.tasca.ui.get
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.typingChoices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** Home-screen widget shaped like a text field: tapping it opens [TypingActivity] to type an expense. */
class TypingWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = inBackground {
        update(context, manager, ids)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return super.onReceive(context, intent)
        val manager = AppWidgetManager.getInstance(context)
        onUpdate(context, manager, manager.getAppWidgetIds(ComponentName(context, TypingWidget::class.java)))
    }

    companion object {
        suspend fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, TypingWidget::class.java))
            if (ids.isNotEmpty()) update(context, manager, ids)
        }

        private suspend fun update(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val paint = WidgetPaint.of(context)
            val views = RemoteViews(context.packageName, R.layout.widget_typing).apply {
                with(paint) {
                    tint(R.id.bg) { it.background }
                    text(R.id.hint) { it.subtext }
                    tint(R.id.send_bg) { it.add }
                    tint(R.id.send_icon) { it.onAdd }
                }
                setOnClickPendingIntent(R.id.root, TypingActivity.pending(context))
            }
            manager.updateAppWidget(ids, views)
        }
    }
}

/**
 * The typing widget's window: a text field over the home screen with the keyboard up. Send saves the line as an
 * expense on the default account and closes; nothing is asked. The line under the field shows what Send will save,
 * or why it can't yet, and Send waits until it can.
 */
class TypingActivity : ComponentActivity() {
    private var sent = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ledger = Ledger.get(this)
        val prefs = runBlocking { Settings.get(this@TypingActivity).current() }
        enableEdgeToEdge()
        setContent {
            val choices by produceState<TypingChoices?>(null) { value = typingChoices(ledger, prefs.defaultAccounts) }
            TascaTheme(prefs.theme, prefs.colors) {
                TypingSheet(choices, onSend = { status -> send(ledger, status) }, onDismiss = ::finish)
            }
        }
    }

    /** Closes at once while the insert runs on, so neither Back nor a rotation can cancel or repeat it. */
    private fun send(ledger: Ledger, status: TypingStatus) {
        val txn = status.txn ?: return
        if (sent) return
        sent = true
        val app = applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val said = runCatching { ledger.dao.upsertTxn(txn) }
                .fold({ "Saved ${status.message}" }, { "Nothing saved: ${it.message}" })
            withContext(Dispatchers.Main) { Toast.makeText(app, said, Toast.LENGTH_SHORT).show() }
        }
        finish()
    }

    companion object {
        fun pending(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, TypingActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
