package app.tasca

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.tasca.data.Ledger
import app.tasca.data.TxnKind
import app.tasca.data.WidgetFigure
import app.tasca.data.figureOf
import app.tasca.data.get
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.Settings
import app.tasca.ui.amountText
import app.tasca.ui.defaultAccount
import app.tasca.ui.get
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch

/** Asks what a newly placed balance widget shows: the Total, the Net worth or one account; also opens on reconfigure. */
class BalanceWidgetConfig : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val done = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        setResult(RESULT_CANCELED, done)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
        val ledger = Ledger.get(this)
        val accounts = ledger.dao.balances()
        val prefs = runBlocking { Settings.get(this@BalanceWidgetConfig).current() }
        enableEdgeToEdge()
        setContent {
            val all by accounts.collectAsState(emptyList())
            val choices by produceState(emptyList<Pair<WidgetFigure, Pair<String, Long>>>(), all) {
                val figures = listOf(WidgetFigure.Total, WidgetFigure.NetWorth) + all.filter { !it.deleted }.map { WidgetFigure.Account(it.id) }
                value = figures.mapNotNull { f -> ledger.figureOf(f, all)?.let { f to it } }
            }
            TascaTheme(prefs.theme, prefs.colors) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                        Text("Show what?", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(8.dp))
                        LazyColumn {
                            items(choices, key = { it.first.encode() }) { (figure, shown) ->
                                ListItem(
                                    headlineContent = { Text(shown.first) },
                                    trailingContent = { Text(amountText(shown.second, prefs.widgetHides(figure, defaultAccount(prefs.defaultAccounts, all, TxnKind.EXPENSE)))) },
                                    modifier = Modifier.clickable {
                                        lifecycleScope.launch {
                                            LeftWidget.setFigure(this@BalanceWidgetConfig, widgetId, figure)
                                            runCatching { LeftWidget.refresh(this@BalanceWidgetConfig) }
                                            setResult(RESULT_OK, done)
                                            finish()
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
