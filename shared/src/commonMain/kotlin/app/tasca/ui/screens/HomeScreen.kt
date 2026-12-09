package app.tasca.ui.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.clip
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawOutline
import app.tasca.data.TxnRow
import app.tasca.ui.LocalReduceMotion
import app.tasca.ui.components.rememberHaptics
import app.tasca.ui.motion
import app.tasca.ui.theme.LocalMoneyColors
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.outlined.Add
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasca.data.AccountBalance
import app.tasca.data.TxnKind
import app.tasca.domain.Period
import app.tasca.domain.PeriodKind
import app.tasca.domain.monthName
import app.tasca.domain.today
import app.tasca.domain.Money
import app.tasca.ui.AppViewModel
import app.tasca.ui.HideAmountsButton
import app.tasca.ui.Illustration
import app.tasca.ui.MoneyText
import app.tasca.ui.defaultAccount
import app.tasca.ui.HomeView
import app.tasca.ui.formatDate
import app.tasca.ui.components.Donut
import app.tasca.ui.components.Amount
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
fun HomeScreen(
    vm: AppViewModel, contentPadding: PaddingValues, onEditTxn: (Long) -> Unit, onAdd: (TxnKind) -> Unit, onPlan: () -> Unit, onSettings: () -> Unit,
) {
    val balances by vm.balances.collectAsStateWithLifecycle()
    val selected by vm.selectedAccount.collectAsStateWithLifecycle()
    val defaults by vm.defaultAccounts.collectAsStateWithLifecycle()
    val period by vm.homePeriod.collectAsStateWithLifecycle()
    val kind by vm.homeKind.collectAsStateWithLifecycle()
    val totals by vm.homeTotals.collectAsStateWithLifecycle()
    val totalsKnown by vm.homeTotalsKnown.state.collectAsStateWithLifecycle()
    val summary by vm.homeSummary.collectAsStateWithLifecycle()
    val view by vm.homeView.collectAsStateWithLifecycle()
    val categoryId by vm.homeCategory.collectAsStateWithLifecycle()
    val query by vm.homeQuery.collectAsStateWithLifecycle()
    val rows by vm.homeRows.collectAsStateWithLifecycle()
    val rowsKnown by vm.homeRowsKnown.state.collectAsStateWithLifecycle()
    val listKind by vm.homeListKind.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    var searching by rememberSaveable { mutableStateOf(query.isNotEmpty()) }
    val narrowed by vm.homeNarrowed.collectAsStateWithLifecycle()
    val recap by vm.recap.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    val saved by vm.savedTxn.collectAsStateWithLifecycle()
    // The row just saved joins the list one frame after the rest, so that it slides in among them instead of being
    // there already when Home comes back.
    var landed by remember(saved) { mutableStateOf(saved == null) }
    LaunchedEffect(saved) {
        withFrameNanos { }
        landed = true
    }
    // An app left in the background on the 30th shows the new month's recap when it comes back on the 1st.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.recapDay.value = today() }
    // Deprecated for NavigationEventHandler, but on Android this one is androidx.activity's BackHandler, and the app's
    // activity 1.9 does not dispatch navigation events.
    @OptIn(ExperimentalComposeUiApi::class)
    @Suppress("DEPRECATION")
    BackHandler(enabled = searching || narrowed) {
        if (searching) {
            searching = false
            vm.clearHomeSearch()
        } else vm.homeBack()
    }

    Column {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.weight(1f)) { AccountPicker(balances, selected, alwaysShown = defaultAccount(defaults, balances, TxnKind.EXPENSE)) { vm.selectedAccount.value = it } }
            IconButton(onClick = {
                searching = !searching
                if (searching) vm.homeView.value = HomeView.TRANSACTIONS else vm.clearHomeSearch()
            }) { Icon(if (searching) Icons.Outlined.SearchOff else Icons.Outlined.Search, "Search") }
            IconButton(onClick = onPlan) { Icon(Icons.Outlined.EventRepeat, "Plan") }
            HideAmountsButton(vm)
            IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings") }
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = contentPadding.calculateBottomPadding() + 88.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Only on Home as it opens: this month, all accounts, the categories, no search.
            recap?.takeIf { !narrowed && !searching }?.let { r ->
                item(key = "recap", contentType = "recap") {
                    RecapCard(r, celebrate = { vm.celebrate(r.month) }, onOpen = { vm.openRecapMonth(r.month) }, onClose = { vm.closeRecap(r.month) })
                }
            }
            if (searching) item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { vm.homeQuery.value = it },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = vm::clearHomeSearch) { Icon(Icons.Outlined.Close, "Clear") }
                    },
                    placeholder = { Text("Search notes, categories, accounts") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { PeriodBar(period, vm::setHomePeriod) }
                    SingleChoiceSegmentedButtonRow(Modifier.width(112.dp)) {
                        listOf(
                            HomeView.CATEGORIES to Icons.Outlined.DonutLarge,
                            HomeView.TRANSACTIONS to Icons.AutoMirrored.Outlined.ViewList,
                        ).forEachIndexed { i, (v, icon) ->
                            SegmentedButton(view == v, {
                                if (view != v) haptics.tick()
                                vm.homeView.value = v
                            }, SegmentedButtonDefaults.itemShape(i, 2), icon = {}) {
                                Icon(icon, if (v == HomeView.CATEGORIES) "Categories" else "Transactions", Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
            item {
                val spent = summary.filter { it.kind == TxnKind.EXPENSE }.sumOf { it.totalCents }
                val earned = summary.filter { it.kind == TxnKind.INCOME }.sumOf { it.totalCents }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(TxnKind.EXPENSE to spent, TxnKind.INCOME to earned).forEachIndexed { i, (k, cents) ->
                        val on = if (view == HomeView.CATEGORIES) kind == k else listKind == k
                        SegmentedButton(on, {
                            // In the list a second tap on a kind shows both again, which is a change too.
                            if (!on || view == HomeView.TRANSACTIONS) haptics.tick()
                            if (view == HomeView.CATEGORIES) vm.homeKind.value = k
                            else vm.homeListKind.value = if (listKind == k) null else k
                        }, SegmentedButtonDefaults.itemShape(i, 2), icon = {}) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(if (k == TxnKind.EXPENSE) "Expenses" else "Income", style = MaterialTheme.typography.labelMedium)
                                Amount(cents, MaterialTheme.typography.titleLarge, color = kindColor(k))
                            }
                        }
                    }
                }
            }
            if (view == HomeView.CATEGORIES) {
                val sum = totals.sumOf { it.totalCents }
                if (totals.isNotEmpty()) item {
                    Donut(totals.map { Slice(it.totalCents, Color(it.color), it.categoryId) }, Modifier.fillMaxWidth().height(170.dp)) {
                        MoneyText(sum, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, compact = true, rolling = true)
                    }
                } else if (totalsKnown) item { EmptyHint(nothingIn(period, kind), Illustration.POCKET) { AddButton(kind, onAdd) } }
                totals.forEach { t ->
                    item(key = t.categoryId, contentType = "category") {
                        LegendRow(t.icon, Color(t.color), t.name, if (sum > 0) (t.totalCents * 100.0 / sum).roundToLong().toInt() else 0, t.totalCents) {
                            vm.homeCategory.value = t.categoryId
                            vm.homeListKind.value = null
                            vm.homeView.value = HomeView.TRANSACTIONS
                        }
                    }
                }
            } else {
                categories.firstOrNull { it.id == categoryId }?.let { cat ->
                    item {
                        InputChip(
                            selected = true, onClick = { vm.homeCategory.value = null },
                            label = { Text(cat.name) },
                            trailingIcon = { Icon(Icons.Outlined.Close, "Remove filter") },
                        )
                    }
                }
                val matching = if (listKind == null) rows else rows.filter { it.kind == listKind }
                if (matching.isEmpty() && rowsKnown) item {
                    when {
                        query.isBlank() && categoryId == null ->
                            EmptyHint(nothingIn(period, listKind), Illustration.POCKET) { AddButton(listKind ?: TxnKind.EXPENSE, onAdd) }
                        period.kind == PeriodKind.ALL -> EmptyHint(noMatch(query), Illustration.MAGNIFIER)
                        else -> EmptyHint(noMatch(query), Illustration.MAGNIFIER) { SearchAllTimeButton(vm::searchAllTime) }
                    }
                }
                val shown = matching.filter { landed || it.id != saved }
                shown.groupBy { it.date }.forEach { (date, dayRows) ->
                    item(key = "d$date", contentType = "day") {
                        val net = dayRows.sumOf {
                            when (it.kind) { TxnKind.INCOME -> it.amountCents; TxnKind.EXPENSE -> -it.amountCents; else -> 0 }
                        }
                        Row(Modifier.fillMaxWidth().then(landing(saved != null)).padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(relativeDay(date), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            if (net != 0L) Text(Money.signed(net), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(dayRows, key = { it.id }, contentType = { "txn" }) { row ->
                        // Never settle as dismissed: the delete removes the row anyway, and the state is saved under the row's
                        // key, so a row brought back by Undo would otherwise return still swiped away and stop swiping.
                        var swipedAway by remember { mutableStateOf(false) }
                        val swipe = rememberSwipeToDismissBoxState(confirmValueChange = {
                            if (it == SwipeToDismissBoxValue.EndToStart) {
                                // Once: the same swipe asks again as it ends, and a second delete racing the first
                                // would show "Deleted" twice, one after the other.
                                if (!swipedAway) {
                                    haptics.threshold()
                                    vm.deleteTxnUndoable(row.id)
                                }
                                swipedAway = true
                            }
                            false
                        })
                        SwipeToDismissBox(
                            swipe, modifier = landing(saved != null), enableDismissFromStartToEnd = false,
                            backgroundContent = {
                                // Only while the row moves: at rest the row hides it, and building it for every row slows scrolling.
                                if (swipe.dismissDirection == SwipeToDismissBoxValue.EndToStart) {
                                    Box(
                                        Modifier.fillMaxSize().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.errorContainer)
                                            .padding(horizontal = 20.dp),
                                        contentAlignment = Alignment.CenterEnd,
                                    ) { Icon(Icons.Outlined.Delete, "Delete", tint = MaterialTheme.colorScheme.onErrorContainer) }
                                }
                            },
                        ) {
                            val glow = if (row.id == saved) Modifier.savedGlow(rowColor(row)) else Modifier
                            Box(Modifier.background(MaterialTheme.colorScheme.background).then(glow)) { TxnItem(row, selected) { onEditTxn(row.id) } }
                        }
                    }
                }
            }
        }
    }
}

/**
 * How the rows and the days' headers of the list make room while a row was [justSaved]: that row fades in and the
 * ones below it slide down. At any other time the list changes at once, as when a period or a search replaces it or a
 * swipe deletes a row.
 */
@Composable
private fun LazyItemScope.landing(justSaved: Boolean): Modifier =
    if (justSaved) Modifier.animateItem(fadeInSpec = motion(250), placementSpec = motion(300), fadeOutSpec = null) else Modifier

/** The button of an empty Home that adds a transaction of [kind]: income when Home shows income, else an expense. */
@Composable
private fun AddButton(kind: TxnKind, onAdd: (TxnKind) -> Unit) {
    FilledTonalButton(onClick = { onAdd(kind) }) {
        Icon(Icons.Outlined.Add, null)
        Text(if (kind == TxnKind.INCOME) "Add income" else "Add an expense")
    }
}

/** The button of a search that found nothing in Home's period, which looks over all time instead. */
@Composable
private fun SearchAllTimeButton(onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick) {
        Icon(Icons.Outlined.Search, null)
        Text("Search all time")
    }
}

/** What Home says when nothing matches [query], or, with [query] blank, nothing is in the category it is narrowed to. */
private fun noMatch(query: String) = if (query.isBlank()) "No transactions match" else "No transactions match “${query.trim()}”"

/**
 * What Home says when [period] has nothing of [kind], or nothing at all when [kind] is null, such as "No expenses this
 * month yet", "Nothing this week yet", "No expenses in March" or "No income in March 2025": "yet" only while the
 * period has not ended.
 */
internal fun nothingIn(period: Period, kind: TxnKind?, today: LocalDate = today()): String {
    val what = when (kind) {
        TxnKind.EXPENSE -> "No expenses"
        TxnKind.INCOME -> "No income"
        else -> "Nothing"
    }
    val span = when {
        period.kind == PeriodKind.ALL -> ""
        period.kind == PeriodKind.WEEK && today in period.start..period.end -> " this week"
        period.kind == PeriodKind.MONTH && today in period.start..period.end -> " this month"
        period.kind == PeriodKind.MONTH && period.start.year == today.year -> " in " + monthName(period.start.month).replaceFirstChar(Char::uppercase)
        else -> " in " + period.label()
    }
    return what + span + if (period.end >= today) " yet" else ""
}

/** The colour a transaction's row is known by: its category's, or the transfers' own. */
@Composable
private fun rowColor(row: TxnRow): Color =
    if (row.kind == TxnKind.TRANSFER) LocalMoneyColors.current.transfer else Color(row.categoryColor ?: 0xFF888888.toInt())

/**
 * A wash of [color] behind the row just saved, which fades away in a second. While the phone reduces motion it stays
 * still for that second and then goes.
 */
@Composable
private fun Modifier.savedGlow(color: Color): Modifier {
    val still = LocalReduceMotion.current
    val strength = remember { Animatable(SAVED_GLOW) }
    LaunchedEffect(Unit) {
        if (still) {
            delay(1000)
            strength.snapTo(0f)
        } else strength.animateTo(0f, tween(1000))
    }
    val shape = MaterialTheme.shapes.medium
    return drawBehind { drawOutline(shape.createOutline(size, layoutDirection, this), color, alpha = strength.value) }
}

/** How strongly the saved row is washed in its colour at first. */
private const val SAVED_GLOW = 0.15f

/** Title-bar dropdown: Total or one account, with its balance, which is hidden with the other amounts unless the account is [alwaysShown]. */
@Composable
fun AccountPicker(balances: List<AccountBalance>, selected: Long?, showBalance: Boolean = true, alwaysShown: Long? = null, onSelect: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val visible = balances.filter { !it.deleted }
    val current = balances.firstOrNull { it.id == selected }
    val cents = current?.balanceCents ?: balances.sumOf { it.balanceCents }
    Box {
        // Not a pill: its round ends would clip the corners of the tall name and total.
        TextButton(onClick = { open = true }, shape = MaterialTheme.shapes.medium) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(current?.name ?: "Total", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Icon(Icons.Outlined.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // The default expense account's balance shows even while amounts are hidden; the Total and the other accounts are hidden with them.
                if (showBalance) Amount(cents, MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onSurface, alwaysShown = current != null && current.id == alwaysShown)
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
    val haptics = rememberHaptics()
    Row(verticalAlignment = Alignment.CenterVertically) {
        val stepping = period.kind != PeriodKind.ALL
        IconButton(onClick = { haptics.tick(); onChange(period.shift(-1)) }, enabled = stepping) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Previous") }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            TextButton(onClick = { open = true }) {
                Text(period.label(), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                Icon(Icons.Outlined.ArrowDropDown, null)
            }
            DropdownMenu(open, { open = false }) {
                PeriodKind.entries.forEach { k ->
                    DropdownMenuItem({ Text(k.label) }, {
                        if (k != period.kind) haptics.tick()
                        onChange(Period.of(k))
                        open = false
                    })
                }
            }
        }
        IconButton(onClick = { haptics.tick(); onChange(period.shift(1)) }, enabled = stepping) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Next") }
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
