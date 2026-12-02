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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.tasca.data.Category
import app.tasca.data.Ledger
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.data.get
import app.tasca.domain.Money
import app.tasca.domain.TypedExpense
import app.tasca.domain.TypedParser
import app.tasca.domain.today
import app.tasca.ui.Settings
import app.tasca.ui.defaultAccount
import app.tasca.ui.get
import app.tasca.ui.theme.TascaTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

/** Home-screen widget shaped like a text field: tapping it opens [TypeActivity] to type an expense. */
class TypeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = inBackground {
        update(context, manager, ids)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return super.onReceive(context, intent)
        val manager = AppWidgetManager.getInstance(context)
        onUpdate(context, manager, manager.getAppWidgetIds(ComponentName(context, TypeWidget::class.java)))
    }

    companion object {
        suspend fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, TypeWidget::class.java))
            if (ids.isNotEmpty()) update(context, manager, ids)
        }

        private suspend fun update(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val paint = WidgetPaint.of(context)
            val views = RemoteViews(context.packageName, R.layout.widget_type).apply {
                with(paint) {
                    tint(R.id.bg) { it.background }
                    text(R.id.hint) { it.subtext }
                    tint(R.id.send_bg) { it.add }
                    tint(R.id.send_icon) { it.onAdd }
                }
                setOnClickPendingIntent(R.id.root, TypeActivity.pending(context))
            }
            manager.updateAppWidget(ids, views)
        }
    }
}

/**
 * The typing widget's window: a text field over the home screen with the keyboard up. Send saves the line as an
 * expense on the default account, today, and closes; nothing is asked, and the line under the field shows what Send
 * will save. Without an amount Send does nothing.
 */
class TypeActivity : ComponentActivity() {
    private var sending = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ledger = Ledger.get(this)
        val prefs = runBlocking { Settings.get(this@TypeActivity).current() }
        enableEdgeToEdge()
        setContent {
            val categories by produceState(emptyList<Category>()) {
                ledger.ensureSeeded()
                value = ledger.dao.categories()
            }
            TascaTheme(prefs.theme, prefs.colors) {
                TypeSheet(categories, onSend = { send(ledger, it, categories) }, onDismiss = ::finish)
            }
        }
    }

    /** [categories] are the ones [typed] was read against; while they load, Send waits. */
    private fun send(ledger: Ledger, typed: TypedExpense, categories: List<Category>) {
        val amount = typed.amountCents ?: return
        if (sending || categories.isEmpty()) return
        sending = true
        lifecycleScope.launch {
            val prefs = Settings.get(this@TypeActivity).current()
            val account = defaultAccount(prefs.defaultAccounts, ledger.dao.balances().first(), TxnKind.EXPENSE)
            val category = categories.firstOrNull { it.id == typed.categoryId }
            if (account == null || category == null) {
                val problem = if (account == null) "add an account in Tasca first" else "no category matched and there is no Altro"
                Toast.makeText(this@TypeActivity, "Nothing saved: $problem", Toast.LENGTH_LONG).show()
                sending = false
                return@launch
            }
            ledger.dao.upsertTxn(
                Txn(kind = TxnKind.EXPENSE, amountCents = amount, date = typed.date, accountId = account, categoryId = category.id, note = typed.note),
            )
            Toast.makeText(applicationContext, "Saved ${Money.format(amount)} in ${category.name}", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    companion object {
        fun pending(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, TypeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

@Composable
private fun TypeSheet(categories: List<Category>, onSend: (TypedExpense) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val today = remember { today() }
    val typed = remember(text, categories) { TypedParser.parse(text, categories, today) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))
                .clickable(interactionSource = null, indication = null, onClickLabel = "Close", onClick = onDismiss),
        )
        Surface(
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        modifier = Modifier.weight(1f).focusRequester(focus),
                        placeholder = { Text("3,20 caffè cornetto") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onSend(typed) }),
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(onClick = { onSend(typed) }, enabled = typed.amountCents != null && categories.isNotEmpty()) {
                        Icon(painterResource(R.drawable.ic_send), contentDescription = "Save")
                    }
                }
                Text(
                    preview(text, typed, categories, today),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (text.isNotBlank() && typed.amountCents == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
            }
        }
    }
}

/** What Send will save, e.g. "3,20 € · Caffè · cornetto", or what is missing. */
private fun preview(text: String, typed: TypedExpense, categories: List<Category>, today: LocalDate): String {
    val amount = typed.amountCents
    return when {
        text.isBlank() -> "Amount, category and reason, in any order"
        amount == null -> "Add an amount"
        else -> listOfNotNull(
            Money.format(amount),
            categories.firstOrNull { it.id == typed.categoryId }?.name,
            typed.note.ifBlank { null },
            when (val days = typed.date.daysUntil(today)) {
                0 -> null
                1 -> "yesterday"
                else -> "$days days ago"
            },
        ).joinToString(" · ")
    }
}
