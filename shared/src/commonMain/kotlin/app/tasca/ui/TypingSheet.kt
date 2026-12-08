package app.tasca.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.tasca.data.Category
import app.tasca.data.Ledger
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.CategoryGuesser
import app.tasca.domain.PastExpense
import app.tasca.domain.TypedLine
import app.tasca.domain.TypedParser
import app.tasca.domain.guessTyped
import app.tasca.domain.today
import app.tasca.ui.screens.SuggestedCategories
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

/**
 * What a typed line is read against: the categories, the account an expense goes on when there is one, and the
 * guesser built from the expenses already saved.
 */
class TypingChoices(val categories: List<Category>, val accountId: Long?, val guesser: CategoryGuesser)

/** Loads the [TypingChoices] for the typing sheet: Android's typing widget and iPhone's `tasca://type`. */
suspend fun typingChoices(ledger: Ledger, defaults: DefaultAccounts): TypingChoices {
    ledger.ensureSeeded()
    val account = defaultAccount(defaults, ledger.dao.balances().first(), TxnKind.EXPENSE)
    val guesser = withContext(Dispatchers.Default) {
        CategoryGuesser(ledger.dao.categorizedFlow().first().mapNotNull { t ->
            t.categoryId?.let { PastExpense(t.note, t.amountCents, t.date, it, t.id) }
        })
    }
    return TypingChoices(ledger.dao.categories(), account, guesser)
}

/** The line under the field; [txn] is what Send saves, null while it can't; [suggested] are the category chips. */
class TypingStatus(
    val message: String, val error: Boolean, val txn: Txn? = null, val suggested: List<Category> = emptyList(),
)

/**
 * The category is the chip tapped ([chosen]) since the text last changed, else the one [guessTyped] settles on from
 * the words and the history.
 */
fun typingStatus(text: String, choices: TypingChoices?, today: LocalDate, chosen: Long?): TypingStatus {
    if (text.isBlank()) return TypingStatus("Amount, category and reason, in any order", error = false)
    if (choices == null) return TypingStatus("Loading…", error = false)
    val accountId = choices.accountId ?: return TypingStatus("Add an account in Tasca first", error = true)
    return when (val line = TypedParser.parse(text, choices.categories, today)) {
        TypedLine.NoAmount -> TypingStatus("Add an amount", error = true)
        TypedLine.UnclearAmount -> TypingStatus("Which number is the amount? Put € next to it", error = true)
        is TypedLine.Expense -> {
            val read = guessTyped(text, line, choices.categories, today, choices.guesser)
            val suggested = read.suggested
            val category = chosen?.let { id -> choices.categories.firstOrNull { it.id == id } }
                ?: read.category
                ?: return TypingStatus("No category fits and there is no Altro", error = true, suggested = suggested)
            val txn = Txn(
                kind = TxnKind.EXPENSE, amountCents = line.amountCents, date = line.date, accountId = accountId,
                categoryId = category.id, note = read.line.note,
            )
            TypingStatus(typedSummary(read.line, category, today), error = false, txn, suggested)
        }
    }
}

/**
 * A text field at the bottom of the screen with the keyboard up, over a dimmed backdrop that closes it. Send saves
 * what the line under the field shows, and waits until it can.
 */
@Composable
fun TypingSheet(choices: TypingChoices?, onSend: (TypingStatus) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf<Long?>(null) }
    val today = remember { today() }
    val shown = remember(text, choices, chosen) { typingStatus(text, choices, today, chosen) }
    // Read the text again on Send: the keyboard may commit a correction and Send in the same frame.
    val send = { onSend(typingStatus(text, choices, today, chosen)) }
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
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Save")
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
