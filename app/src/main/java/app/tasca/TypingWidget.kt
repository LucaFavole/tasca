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
import androidx.compose.foundation.layout.height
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
import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Ledger
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.data.get
import app.tasca.domain.CategoryGuesser
import app.tasca.domain.Money
import app.tasca.domain.PastExpense
import app.tasca.domain.TypedLine
import app.tasca.domain.TypedParser
import app.tasca.domain.today
import app.tasca.ui.Settings
import app.tasca.ui.defaultAccount
import app.tasca.ui.get
import app.tasca.ui.screens.SuggestedCategories
import app.tasca.ui.theme.TascaTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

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
            val choices by produceState<Choices?>(null) {
                ledger.ensureSeeded()
                val account = defaultAccount(prefs.defaultAccounts, ledger.dao.balances().first(), TxnKind.EXPENSE)
                val guesser = withContext(Dispatchers.Default) {
                    CategoryGuesser(ledger.dao.categorizedFlow().first().mapNotNull { t ->
                        t.categoryId?.let { PastExpense(t.note, t.amountCents, t.date, it) }
                    })
                }
                value = Choices(ledger.dao.categories(), account, guesser)
            }
            TascaTheme(prefs.theme, prefs.colors) {
                TypingSheet(choices, onSend = { status -> send(ledger, status) }, onDismiss = ::finish)
            }
        }
    }

    /** Closes at once while the insert runs on, so neither Back nor a rotation can cancel or repeat it. */
    private fun send(ledger: Ledger, status: Status) {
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

/**
 * What a typed line is read against: the categories, the account an expense goes on when there is one, and the
 * guesser built from the expenses already saved.
 */
private class Choices(val categories: List<Category>, val accountId: Long?, val guesser: CategoryGuesser)

/** The line under the field; [txn] is what Send saves, null while it can't; [suggested] are the category chips. */
private class Status(
    val message: String, val error: Boolean, val txn: Txn? = null, val suggested: List<Category> = emptyList(),
)

/**
 * The category is the chip tapped ([chosen]) since the text last changed, else the one a word names, else the guesser's pick for a note it knows
 * well, else the one a word hints at, else Altro.
 */
private fun status(text: String, choices: Choices?, today: LocalDate, chosen: Long?): Status {
    if (text.isBlank()) return Status("Amount, category and reason, in any order", error = false)
    if (choices == null) return Status("Loading…", error = false)
    val accountId = choices.accountId ?: return Status("Add an account in Tasca first", error = true)
    return when (val line = TypedParser.parse(text, choices.categories, today)) {
        TypedLine.NoAmount -> Status("Add an amount", error = true)
        TypedLine.UnclearAmount -> Status("Which number is the amount? Put € next to it", error = true)
        is TypedLine.Expense -> {
            val expense = choices.categories.filter { it.kind == CategoryKind.EXPENSE }.associateBy { it.id }
            val guess = choices.guesser.guess(line.note, line.amountCents, line.date, allowed = expense.keys)
            val suggested = guess.ranked.mapNotNull { expense[it] }
            val category = chosen?.let { expense[it] }
                ?: line.category?.takeIf { line.named }
                ?: guess.pick?.let { expense[it] }
                ?: line.category
                ?: return Status("No category fits and there is no Altro", error = true, suggested = suggested)
            val txn = Txn(
                kind = TxnKind.EXPENSE, amountCents = line.amountCents, date = line.date, accountId = accountId,
                categoryId = category.id, note = line.note,
            )
            Status(summary(line, category, today), error = false, txn, suggested)
        }
    }
}

/** What Send will save, e.g. "3,20 € · Caffè · cornetto · yesterday". */
private fun summary(line: TypedLine.Expense, category: Category, today: LocalDate): String = listOfNotNull(
    Money.format(line.amountCents),
    category.name,
    line.note.ifBlank { null },
    when (val days = line.date.daysUntil(today)) {
        0 -> null
        1 -> "yesterday"
        else -> "$days days ago"
    },
).joinToString(" · ")

@Composable
private fun TypingSheet(choices: Choices?, onSend: (Status) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf<Long?>(null) }
    val today = remember { today() }
    val shown = remember(text, choices, chosen) { status(text, choices, today, chosen) }
    // Read the text again on Send: the keyboard may commit a correction and Send in the same frame.
    val send = { onSend(status(text, choices, today, chosen)) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))
                .clickable(interactionSource = null, indication = null, onClickLabel = "Close", onClick = onDismiss),
        )
        Surface(
            Modifier.align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                .fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { if (it != text) chosen = null; text = it },
                        modifier = Modifier.weight(1f).focusRequester(focus),
                        placeholder = { Text("3,20 caffè cornetto") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { send() }),
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(onClick = send, enabled = shown.txn != null) {
                        Icon(painterResource(R.drawable.ic_send), contentDescription = "Save")
                    }
                }
                if (shown.suggested.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    SuggestedCategories(shown.suggested, shown.txn?.categoryId) { id ->
                        chosen = id.takeIf { it != chosen }
                    }
                }
                Text(
                    shown.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (shown.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
            }
        }
    }
}
