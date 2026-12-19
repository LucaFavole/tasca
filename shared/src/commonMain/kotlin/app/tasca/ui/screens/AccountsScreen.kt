package app.tasca.ui.screens

import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.IconButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.tasca.data.Account
import app.tasca.data.AccountBalance
import app.tasca.data.Closing
import app.tasca.data.NetWorth
import app.tasca.data.Palette
import app.tasca.data.Portfolio
import app.tasca.data.TxnKind
import app.tasca.domain.Money
import app.tasca.ui.AppViewModel
import app.tasca.ui.HideAmountsButton
import app.tasca.ui.LocalAmountsHidden
import app.tasca.ui.MoneyText
import app.tasca.ui.defaultAccount
import app.tasca.ui.ShowAmounts
import app.tasca.ui.AmountsText
import app.tasca.ui.money
import app.tasca.ui.components.Amount
import app.tasca.ui.components.IconBubble
import app.tasca.ui.components.SideBySideOrStacked
import app.tasca.ui.theme.LocalMoneyColors
import kotlin.math.abs

/**
 * The accounts by the cash in each, and beside it what its investments are worth now. The figure on top is the two
 * together; before any investment it is the Total of the accounts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(
    vm: AppViewModel, contentPadding: PaddingValues, onTransfer: () -> Unit, onTransactions: (Long) -> Unit, onInvestments: () -> Unit,
    onSettings: () -> Unit,
) {
    val balances by vm.balances.collectAsStateWithLifecycle()
    val holdings by vm.holdings.collectAsStateWithLifecycle()
    val quotes by vm.quotes.collectAsStateWithLifecycle()
    val defaults by vm.defaultAccounts.collectAsStateWithLifecycle()
    val main = defaultAccount(defaults, balances, TxnKind.EXPENSE)
    // The dialog open, by its account's id, survives rotation and Android closing the app in the background.
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var closingId by rememberSaveable { mutableStateOf<Long?>(null) }
    val visible = balances.filter { !it.deleted }
    val stuck = balances.filter { it.deleted && it.balanceCents != 0L }
    val bySymbol = quotes.associateBy { it.symbol }
    val invested = holdings.groupBy { it.accountId }.mapValues { Portfolio.of(it.value, bySymbol) }
    val worth = NetWorth.of(balances, Portfolio.of(holdings, bySymbol))

    Column {
        TopAppBar(
            title = { Text("Accounts", fontWeight = FontWeight.Bold) },
            actions = {
                HideAmountsButton(vm)
                IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp)) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (holdings.isEmpty()) "Total" else "Net worth", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Amount(worth.netWorthCents, MaterialTheme.typography.displaySmall)
                    if (holdings.isNotEmpty()) SideBySideOrStacked(
                        // Centred, like the stack, when a figure wraps at large text.
                        first = {
                            val cash = "Cash ${money(worth.cashCents)}"
                            AmountsText(
                                cash, Modifier.padding(8.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                            )
                        },
                        separator = { Text("|", color = MaterialTheme.colorScheme.outlineVariant) },
                        second = {
                            val investments = "Investments ${money(worth.valueCents)}"
                            AmountsText(
                                investments,
                                Modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onInvestments).padding(8.dp),
                                color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center,
                            )
                        },
                        stackedAlignment = Alignment.CenterHorizontally,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilledTonalButton(onClick = onTransfer) { Icon(Icons.Outlined.SwapHoriz, null); Spacer(Modifier.width(6.dp)); Text("Transfer") }
                        FilledTonalButton(onClick = { creating = true }) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(6.dp)); Text("Account") }
                    }
                }
            }
            items(visible, key = { it.id }) { a ->
                val hidden = LocalAmountsHidden.current
                // The default expense account shows its cash even while amounts are hidden, but not its investments.
                CompositionLocalProvider(LocalAmountsHidden provides (hidden && a.id != main)) {
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { editingId = a.id }.padding(vertical = 12.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconBubble(a.icon, Color(a.color))
                        Spacer(Modifier.width(12.dp))
                        val p = invested[a.id]
                        val cash = a.balanceCents - (p?.investedCents ?: 0)
                        SideBySideOrStacked(
                            lead = {
                                Text(a.name, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            first = {
                                MoneyText(
                                    cash, fontWeight = FontWeight.SemiBold, rolling = true,
                                    color = if (cash < 0) LocalMoneyColors.current.expense else MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            separator = { if (p != null) Text("  |  ", color = MaterialTheme.colorScheme.outlineVariant) },
                            second = {
                                if (p != null) CompositionLocalProvider(LocalAmountsHidden provides hidden) {
                                    MoneyText(p.valueCents, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, rolling = true)
                                }
                            },
                            stackedAlignment = Alignment.End,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            if (stuck.isNotEmpty()) item {
                Text(
                    "Deleted, still counted in the Total",
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
                )
            }
            items(stuck, key = { "deleted${it.id}" }) { a ->
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { closingId = a.id }.padding(vertical = 12.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconBubble(a.icon, Color(a.color))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.name, style = MaterialTheme.typography.bodyLarge)
                        Text("Tap to settle it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    MoneyText(
                        a.balanceCents, fontWeight = FontWeight.SemiBold,
                        color = if (a.balanceCents < 0) LocalMoneyColors.current.expense else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }

    // Dialogs opened to change an account: they show its amounts.
    ShowAmounts {
        if (creating) {
            AccountDialog(null, onDismiss = { creating = false }) { account, balance ->
                vm.saveAccount(account.copy(initialCents = balance ?: 0))
                creating = false
            }
        }
        balances.firstOrNull { it.id == editingId }?.let { current ->
            val invested = holdings.filter { it.accountId == current.id }.sumOf { it.investedCents }
            AccountDialog(
                current,
                investedCents = invested,
                onDismiss = { editingId = null },
                onTransactions = { editingId = null; onTransactions(current.id) },
                onDelete = { closingId = current.id; editingId = null },
            ) { account, entered ->
                val balance = entered?.plus(invested)
                val correction = if (balance != null) balance - current.balanceCents else 0
                vm.saveAccount(account.copy(initialCents = current.initialCents + correction))
                editingId = null
            }
        }
        balances.firstOrNull { it.id == closingId }?.let { account ->
            CloseAccountDialog(
                account,
                others = visible.filter { it.id != account.id },
                holdsInvestments = holdings.any { it.accountId == account.id },
                preferred = vm.defaultAccount(TxnKind.EXPENSE),
                onDismiss = { closingId = null },
            ) { choice ->
                vm.deleteAccount(account.id, choice)
                closingId = null
            }
        }
    }
}

private enum class CloseChoice { SETTLE, ZERO, MERGE }

/**
 * Confirms deleting [account], or settling one deleted earlier. When it still holds money it asks where that goes,
 * so the Total never keeps the balance of an account the app no longer shows.
 */
@Composable
private fun CloseAccountDialog(
    account: AccountBalance,
    others: List<AccountBalance>,
    holdsInvestments: Boolean,
    preferred: Long?,
    onDismiss: () -> Unit,
    onConfirm: (Closing?) -> Unit,
) {
    val balance = account.balanceCents
    // Investments can only move to another account, so with none to take them the account can't go yet.
    val kept = holdsInvestments && others.isEmpty()
    val choices = when {
        holdsInvestments -> listOfNotNull(CloseChoice.MERGE.takeIf { others.isNotEmpty() })
        balance == 0L -> emptyList()
        others.isEmpty() -> listOf(CloseChoice.ZERO)
        else -> CloseChoice.entries
    }
    var choice by rememberSaveable(account.id) { mutableStateOf(choices.firstOrNull()) }
    var target by rememberSaveable(account.id) { mutableStateOf((others.firstOrNull { it.id == preferred } ?: others.firstOrNull())?.id) }
    val targetName = others.firstOrNull { it.id == target }?.name.orEmpty()
    val amount = money(abs(balance))
    fun title(c: CloseChoice) = when (c) {
        CloseChoice.SETTLE -> if (balance < 0) "Pay it from another account" else "Move it to another account"
        CloseChoice.ZERO -> "Set it to zero"
        CloseChoice.MERGE -> "Move all its transactions to another account"
    }
    fun detail(c: CloseChoice) = when (c) {
        CloseChoice.SETTLE -> "$targetName goes ${if (balance < 0) "down" else "up"} by $amount. The Total doesn't change."
        CloseChoice.ZERO -> "The Total goes ${if (balance < 0) "up" else "down"} by $amount. Its transactions stay in your history."
        CloseChoice.MERGE -> "Its transactions, regular payments, investments and opening balance become $targetName's, " +
            "and transfers between the two disappear. The Total doesn't change."
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (account.deleted) account.name else "Delete ${account.name}?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val holds = when {
                    kept -> "It holds investments, and there's no other account to move them to. Add an account first, or delete its investments."
                    choices.isEmpty() -> "It disappears from the app. Its transactions stay in your history."
                    holdsInvestments -> "It holds investments, so everything in it moves to another account."
                    account.deleted -> "It was deleted, but its balance of ${money(balance)} still counts in the Total."
                    else -> "It still holds ${money(balance)}."
                }
                AmountsText(holds)
                choices.forEach { c ->
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                            .selectable(choice == c, role = Role.RadioButton) { choice = c }.padding(vertical = 4.dp),
                    ) {
                        RadioButton(choice == c, onClick = null, modifier = Modifier.padding(4.dp))
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            Text(title(c))
                            Text(detail(c), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (choice == CloseChoice.SETTLE || choice == CloseChoice.MERGE) {
                    ChipRow(others.map { it.id to it.name }, target) { target = it }
                }
            }
        },
        confirmButton = {
            if (kept) TextButton(onClick = onDismiss) { Text("OK") }
            else TextButton(onClick = {
                onConfirm(
                    when (choice) {
                        null -> null
                        CloseChoice.SETTLE -> Closing.Settle(target!!)
                        CloseChoice.ZERO -> Closing.WriteOff
                        CloseChoice.MERGE -> Closing.MergeInto(target!!)
                    },
                )
            }) { Text(if (account.deleted) "Settle" else "Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = if (kept) null else { { TextButton(onClick = onDismiss) { Text("Cancel") } } },
    )
}

@Composable
private fun AccountDialog(
    current: AccountBalance?,
    investedCents: Long = 0,
    onDismiss: () -> Unit,
    onTransactions: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onSave: (Account, balance: Long?) -> Unit,
) {
    // What was typed survives rotation and Android closing the app in the background.
    var name by rememberSaveable { mutableStateOf(current?.name ?: "") }
    var color by rememberSaveable { mutableStateOf(current?.color ?: Palette.at(0)) }
    var icon by rememberSaveable { mutableStateOf(current?.icon ?: "wallet") }
    val cashOnly = investedCents > 0
    // The balance the field was filled with. Left as it is, it corrects nothing, even after a regular payment was recorded
    // while the dialog was open.
    val filledWith = rememberSaveable { current?.let { Money.plain(it.balanceCents - investedCents).replace('.', ',') } ?: "" }
    // A value with its cursor, so that the sign key can keep the cursor after the sign.
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(filledWith)) }
    val balance = field.text
    var styling by rememberSaveable { mutableStateOf(current == null) }
    // Below zero for a card that owes money; empty keeps the balance, or starts a new account at zero.
    val entered = Money.parseSigned(balance)
    val unreadable = balance.isNotBlank() && entered == null
    // Said on Save, or once the entry can't become an amount, never for a lone "-" while typing.
    var tried by rememberSaveable { mutableStateOf(false) }
    val showError = unreadable && (tried || !Money.mayBecome(balance, signed = true))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            if (current == null) Text("New account")
            else Row(verticalAlignment = Alignment.CenterVertically) {
                Text(current.name, Modifier.weight(1f, fill = false))
                Text(
                    "  ${current.code}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onTransactions != null) FilledTonalButton(onClick = onTransactions, Modifier.fillMaxWidth()) { Text("See transactions") }
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(
                    field, { field = it; tried = false },
                    label = { Text(if (current == null) "Starting balance" else if (cashOnly) "Cash, not invested" else "Current balance") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = showError,
                    // An iPhone's decimal pad has no minus key.
                    trailingIcon = {
                        IconButton(onClick = { field = flipSign(field); tried = false }, Modifier.semantics { contentDescription = "Change the sign" }) {
                            Text("±", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleLarge)
                        }
                    },
                    supportingText = {
                        val plus = "Plus ${money(investedCents)} invested. Changing it corrects the balance without adding a transaction"
                        if (showError) Text("Write an amount, such as 1.234,56 or -50")
                        else if (cashOnly) AmountsText(plus)
                        else if (current != null) Text("Changing it corrects the balance without adding a transaction")
                    },
                )
                if (styling) StylePicker(icon, color, onIcon = { icon = it }, onColor = { color = it })
                else TextButton(onClick = { styling = true }) { Text("Change icon and colour") }
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete account", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && !showError, onClick = {
                if (unreadable) {
                    tried = true
                    return@TextButton
                }
                val base = current?.toAccount() ?: Account(name = "", color = color)
                onSave(base.copy(name = name.trim(), color = color, icon = icon), entered.takeIf { balance != filledWith })
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** [value] with its minus sign taken away, or put in front, and the cursor where it was among the digits. */
private fun flipSign(value: TextFieldValue): TextFieldValue {
    val text = value.text
    val at = text.length - text.trimStart().length
    val negative = text.getOrNull(at) == '-' || text.getOrNull(at) == '−'
    val flipped = if (negative) text.removeRange(at, at + 1) else text.substring(0, at) + "-" + text.substring(at)
    fun moved(i: Int) = when {
        negative -> if (i > at) i - 1 else i
        else -> if (i >= at) i + 1 else i
    }
    return TextFieldValue(flipped, TextRange(moved(value.selection.start), moved(value.selection.end)))
}
