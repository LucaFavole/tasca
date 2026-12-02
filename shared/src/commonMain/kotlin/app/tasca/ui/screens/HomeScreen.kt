package app.tasca.ui.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.clip
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import app.tasca.ui.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasca.data.AccountBalance
import app.tasca.data.TxnKind
import app.tasca.domain.Money
import app.tasca.domain.Period
import app.tasca.domain.PeriodKind
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.HomeView
import app.tasca.ui.formatDate
import app.tasca.ui.components.Donut
import app.tasca.ui.components.IconBubble
import app.tasca.ui.components.SectionCard
import app.tasca.data.TxnRow
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import app.tasca.ui.components.EmptyState
import app.tasca.ui.components.Segmented
import app.tasca.ui.tr
import app.tasca.ui.theme.LocalMoneyColors
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Savings
import app.tasca.ui.components.EmptyHint
import app.tasca.ui.components.LegendRow
import app.tasca.ui.components.Slice
import app.tasca.ui.components.TxnItem
import app.tasca.ui.components.kindColor
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.atTime
import kotlin.math.roundToLong

/**
 * The month at a glance and every transaction in it: one header (account, period, expenses and income),
 * then either the category breakdown or the transaction list, switched in place.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: AppViewModel, contentPadding: PaddingValues, onEditTxn: (Long) -> Unit, onPlan: () -> Unit, onSettings: () -> Unit) {
    val balances by vm.balances.collectAsStateWithLifecycle()
    val selected by vm.selectedAccount.collectAsStateWithLifecycle()
    val period by vm.homePeriod.collectAsStateWithLifecycle()
    val kind by vm.homeKind.collectAsStateWithLifecycle()
    val totals by vm.homeTotals.collectAsStateWithLifecycle()
    val summary by vm.homeSummary.collectAsStateWithLifecycle()
    val view by vm.homeView.collectAsStateWithLifecycle()
    val categoryId by vm.homeCategory.collectAsStateWithLifecycle()
    val query by vm.homeQuery.collectAsStateWithLifecycle()
    val rows by vm.homeRows.collectAsStateWithLifecycle()
    val listKind by vm.homeListKind.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    var searching by rememberSaveable { mutableStateOf(query.isNotEmpty()) }
    val narrowed by vm.homeNarrowed.collectAsStateWithLifecycle()
    // Deprecated for NavigationEventHandler, but on Android this one is androidx.activity's BackHandler, and the app's
    // activity 1.9 does not dispatch navigation events.
    @OptIn(ExperimentalComposeUiApi::class)
    @Suppress("DEPRECATION")
    BackHandler(enabled = searching || narrowed) {
        if (searching) {
            searching = false
            vm.homeQuery.value = ""
        } else vm.homeBack()
    }

    Column {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.weight(1f)) { AccountPicker(balances, selected) { vm.selectedAccount.value = it } }
            IconButton(onClick = {
                searching = !searching
                if (searching) vm.homeView.value = HomeView.TRANSACTIONS else vm.homeQuery.value = ""
            }) { Icon(if (searching) Icons.Outlined.SearchOff else Icons.Outlined.Search, tr("Search")) }
            IconButton(onClick = onPlan) { Icon(Icons.Outlined.EventRepeat, tr("Plan")) }
            IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, tr("Settings")) }
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = contentPadding.calculateBottomPadding() + 88.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (searching) item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { vm.homeQuery.value = it },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { vm.homeQuery.value = "" }) { Icon(Icons.Outlined.Close, tr("Clear")) }
                    },
                    placeholder = { Text("Search notes, categories, accounts") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { PeriodBar(period) { vm.homePeriod.value = it } }
                    val views = listOf(HomeView.CATEGORIES to Icons.Outlined.DonutLarge, HomeView.TRANSACTIONS to Icons.AutoMirrored.Outlined.ViewList)
                    Segmented(
                        views.indexOfFirst { it.first == view }, { vm.homeView.value = views[it].first }, Modifier.width(104.dp), 40.dp,
                        views.map { (v, icon) ->
                            { on: Boolean ->
                                Icon(
                                    icon, tr(if (v == HomeView.CATEGORIES) "Categories" else "Transactions"), Modifier.size(20.dp),
                                    tint = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                    )
                }
            }
            item {
                val spent = summary.filter { it.kind == TxnKind.EXPENSE }.sumOf { it.totalCents }
                val earned = summary.filter { it.kind == TxnKind.INCOME }.sumOf { it.totalCents }
                val kinds = listOf(TxnKind.EXPENSE to spent, TxnKind.INCOME to earned)
                Segmented(
                    kinds.indexOfFirst { (k, _) -> if (view == HomeView.CATEGORIES) kind == k else listKind == k },
                    { i ->
                        val k = kinds[i].first
                        if (view == HomeView.CATEGORIES) vm.homeKind.value = k
                        else vm.homeListKind.value = if (listKind == k) null else k
                    },
                    Modifier.fillMaxWidth(), 60.dp,
                    kinds.map { (k, cents) ->
                        { on: Boolean ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    if (k == TxnKind.EXPENSE) "Expenses" else "Income", style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(Money.format(cents), style = MaterialTheme.typography.titleMedium, color = kindColor(k))
                            }
                        }
                    },
                )
            }
            if (view == HomeView.CATEGORIES) {
                val sum = totals.sumOf { it.totalCents }
                if (totals.isEmpty()) item { NothingYet(kind) }
                else {
                    item {
                        SectionCard {
                            Donut(totals.map { Slice(it.totalCents, Color(it.color)) }, Modifier.fillMaxWidth().height(170.dp)) {
                                Text(Money.format(sum, compact = true), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(8.dp))
                            totals.forEach { t ->
                                LegendRow(t.icon, Color(t.color), t.name, if (sum > 0) (t.totalCents * 100.0 / sum).roundToLong().toInt() else 0, t.totalCents) {
                                    vm.homeCategory.value = t.categoryId
                                    vm.homeListKind.value = null
                                    vm.homeView.value = HomeView.TRANSACTIONS
                                }
                            }
                        }
                    }
                    val latest = rows.filter { it.kind == kind }.take(5)
                    if (latest.isNotEmpty()) item {
                        SectionCard(
                            title = if (kind == TxnKind.EXPENSE) "Latest expenses" else "Latest income",
                            action = {
                                TextButton(onClick = {
                                    vm.homeListKind.value = kind
                                    vm.homeView.value = HomeView.TRANSACTIONS
                                }) { Text("See all") }
                            },
                        ) {
                            latest.forEach { row -> LatestRow(row) { onEditTxn(row.id) } }
                        }
                    }
                }
            } else {
                categories.firstOrNull { it.id == categoryId }?.let { cat ->
                    item {
                        InputChip(
                            selected = true, onClick = { vm.homeCategory.value = null },
                            label = { Text(cat.name) },
                            trailingIcon = { Icon(Icons.Outlined.Close, tr("Remove filter")) },
                        )
                    }
                }
                val shown = if (listKind == null) rows else rows.filter { it.kind == listKind }
                if (shown.isEmpty()) item { if (rows.isEmpty() && query.isEmpty() && categoryId == null) NothingYet(listKind ?: TxnKind.EXPENSE) else EmptyHint("No transactions match") }
                shown.groupBy { it.date }.forEach { (date, dayRows) ->
                    item(key = "d$date") {
                        val net = dayRows.sumOf {
                            when (it.kind) { TxnKind.INCOME -> it.amountCents; TxnKind.EXPENSE -> -it.amountCents; else -> 0 }
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(relativeDay(date), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (net != 0L) Text(Money.signed(net), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(dayRows, key = { it.id }) { row ->
                        // Never settle as dismissed: the delete removes the row anyway, and the state is saved under the row's
                        // key, so a row brought back by Undo would otherwise return still swiped away and stop swiping.
                        val swipe = rememberSwipeToDismissBoxState(confirmValueChange = {
                            if (it == SwipeToDismissBoxValue.EndToStart) vm.deleteTxnUndoable(row.id)
                            false
                        })
                        SwipeToDismissBox(
                            swipe, enableDismissFromStartToEnd = false,
                            backgroundContent = {
                                Box(
                                    Modifier.fillMaxSize().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.errorContainer)
                                        .padding(horizontal = 20.dp),
                                    contentAlignment = Alignment.CenterEnd,
                                ) { Icon(Icons.Outlined.Delete, tr("Delete"), tint = MaterialTheme.colorScheme.onErrorContainer) }
                            },
                        ) {
                            Box(Modifier.background(MaterialTheme.colorScheme.background)) { TxnItem(row, selected) { onEditTxn(row.id) } }
                        }
                    }
                }
            }
        }
    }
}

/** One of the latest transactions: its category, then the date (and the note, if any) under it, and the amount at the end. */
@Composable
private fun LatestRow(row: TxnRow, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconBubble(row.categoryIcon, Color(row.categoryColor ?: 0xFF888888.toInt()), 36.dp)
        Column(Modifier.weight(1f)) {
            Text(row.categoryName.orEmpty(), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(tr(relativeDay(row.date)), row.note.ifBlank { null }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            (if (row.kind == TxnKind.INCOME) "+" else "−") + Money.format(row.amountCents),
            style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = kindColor(row.kind),
            textAlign = TextAlign.End, maxLines = 1,
        )
    }
}

/** What a period shows when it holds no [kind] yet: where to tap to record the first one (the New expense button below). */
@Composable
private fun NothingYet(kind: TxnKind) {
    val expense = kind != TxnKind.INCOME
    EmptyState(
        if (expense) Icons.Outlined.ReceiptLong else Icons.Outlined.Savings,
        if (expense) "No expenses in this period" else "No income in this period",
        if (expense) "Tap New expense below: an amount and a category are enough." else "To add one, tap New expense below and choose Income.",
    )
}

/** Title-bar dropdown: Total or one account, with its balance. */
@Composable
fun AccountPicker(balances: List<AccountBalance>, selected: Long?, showBalance: Boolean = true, onSelect: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val visible = balances.filter { !it.deleted }
    val current = balances.firstOrNull { it.id == selected }
    val cents = current?.balanceCents ?: balances.sumOf { it.balanceCents }
    Box {
        TextButton(onClick = { open = true }) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(current?.name ?: tr("Total"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Icon(Icons.Outlined.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (showBalance) Text(Money.format(cents), style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            }
        }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("Total") }, { onSelect(null); open = false })
            visible.forEach { a -> DropdownMenuItem({ Text(a.name) }, { onSelect(a.id); open = false }) }
        }
    }
}

/** One line: previous, the period (tap to switch week/month/year/all), next. */
@Composable
fun PeriodBar(period: Period, onChange: (Period) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val stepping = period.kind != PeriodKind.ALL
        IconButton(onClick = { onChange(period.shift(-1)) }, enabled = stepping) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, tr("Previous")) }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            TextButton(onClick = { open = true }) {
                Text(period.label(), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                Icon(Icons.Outlined.ArrowDropDown, null)
            }
            DropdownMenu(open, { open = false }) {
                PeriodKind.entries.forEach { k -> DropdownMenuItem({ Text(k.label) }, { onChange(Period.of(k)); open = false }) }
            }
        }
        IconButton(onClick = { onChange(period.shift(1)) }, enabled = stepping) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, tr("Next")) }
    }
}

fun relativeDay(d: LocalDate): String {
    val today = today()
    return when (d) {
        today -> "Today"
        today.plus(1, DateTimeUnit.DAY) -> "Tomorrow"
        today.minus(1, DateTimeUnit.DAY) -> "Yesterday"
        else -> formatDate(d.atTime(0, 0), "EEE d MMM")
    }
}
