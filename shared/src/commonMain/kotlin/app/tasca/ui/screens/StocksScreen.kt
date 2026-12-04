package app.tasca.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasca.Features
import app.tasca.data.Holding
import app.tasca.data.Portfolio
import app.tasca.io.LedgerSheets
import app.tasca.io.SymbolHit
import app.tasca.ui.AppViewModel
import app.tasca.ui.HideAmountsButton
import app.tasca.ui.MoneyText
import app.tasca.ui.amountsSpoken
import app.tasca.ui.money
import app.tasca.ui.signedMoney
import app.tasca.ui.components.Amount
import app.tasca.ui.components.SideBySideOrStacked
import app.tasca.ui.formatDate
import app.tasca.ui.quantity
import app.tasca.ui.formatTwoDecimals
import app.tasca.ui.percent
import app.tasca.ui.theme.LocalMoneyColors
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

@Composable
private fun gainColor(cents: Long) = when {
    cents > 0 -> LocalMoneyColors.current.income
    cents < 0 -> LocalMoneyColors.current.expense
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun pct(p: Double?) = p?.let { (if (it > 0) "+" else "") + percent(it, 2) } ?: ""

private enum class InvestmentsView { HOLDINGS, BREAKDOWN }

/**
 * The Investments tab: what the holdings are worth now, then the holdings by account or, on Breakdown, the dashboard.
 * A tapped breakdown widget opens it on Breakdown.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StocksScreen(vm: AppViewModel, contentPadding: PaddingValues, onSettings: () -> Unit, onEdit: (Long?) -> Unit) {
    val holdings by vm.holdings.collectAsStateWithLifecycle()
    val quotes by vm.quotes.collectAsStateWithLifecycle()
    val balances by vm.balances.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    var fetched by rememberSaveable { mutableStateOf(false) }
    var view by rememberSaveable { mutableStateOf(InvestmentsView.HOLDINGS) }
    LaunchedEffect(Unit) { if (!fetched) { fetched = true; vm.refreshQuotes() } }
    val breakdownAsked by vm.breakdownAsked.collectAsStateWithLifecycle()
    LaunchedEffect(breakdownAsked) {
        if (!breakdownAsked) return@LaunchedEffect
        view = InvestmentsView.BREAKDOWN
        vm.breakdownAsked.value = false
    }

    val bySymbol = quotes.associateBy { it.symbol }
    val all = Portfolio.of(holdings, bySymbol)
    val updated = holdings.mapNotNull { bySymbol[it.symbol]?.fetchedAt }.minOrNull()
    val add = @Composable { FilledTonalButton(onClick = { onEdit(null) }) { Icon(Icons.Outlined.Add, null); Text("Add stock or ETF") } }

    Column {
        TopAppBar(
            // With three buttons beside it, the title shrinks at large text instead of breaking in the middle of the word.
            title = {
                Text(
                    "Investments", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                    autoSize = TextAutoSize.StepBased(maxFontSize = MaterialTheme.typography.titleLarge.fontSize),
                )
            },
            actions = {
                if (refreshing) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
                else IconButton(onClick = vm::refreshQuotes) { Icon(Icons.Outlined.Refresh, "Refresh prices") }
                HideAmountsButton(vm)
                IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = contentPadding.calculateBottomPadding())) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Value now", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Amount(all.valueCents, MaterialTheme.typography.displaySmall)
                    val gain = "${signedMoney(all.gainCents)}  ${pct(all.gainPct)}"
                    Text(
                        gain, Modifier.amountsSpoken(gain),
                        color = gainColor(all.gainCents), fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    val invested = "Invested ${money(all.investedCents)}"
                    Text(
                        invested, Modifier.amountsSpoken(invested),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        updated?.let { "Prices from Yahoo Finance, " + formatDate(Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.currentSystemDefault()), "d MMM HH:mm") } ?: "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (holdings.isEmpty()) item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "Add what you own in each account: search by ISIN, ticker or name, then enter how many shares and what you paid in total.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    add()
                }
            } else {
                if (Features.investmentBreakdown) item {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        listOf(InvestmentsView.HOLDINGS to "Holdings", InvestmentsView.BREAKDOWN to "Breakdown").forEachIndexed { i, (v, label) ->
                            SegmentedButton(view == v, { view = v }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
                        }
                    }
                }
                if (view == InvestmentsView.BREAKDOWN && Features.investmentBreakdown) item { InvestmentDashboard(vm, onEdit) }
                else holdings.groupBy { it.accountId }.forEach { (accountId, list) ->
                    val p = Portfolio.of(list, bySymbol)
                    item(key = "a$accountId") {
                        val account = balances.firstOrNull { it.id == accountId }
                        val cashCents = (account?.balanceCents ?: 0) - p.investedCents
                        val color = if (cashCents < 0) LocalMoneyColors.current.expense else MaterialTheme.colorScheme.onSurface
                        val style = MaterialTheme.typography.labelLarge
                        SideBySideOrStacked(
                            lead = { Text(account?.name.orEmpty(), Modifier.padding(end = 8.dp), style = style, color = MaterialTheme.colorScheme.primary) },
                            first = {
                                val cash = "cash ${money(cashCents)}"
                                Text(cash, Modifier.amountsSpoken(cash), style = style, color = color)
                            },
                            separator = { Text(" · ", style = style, color = color) },
                            second = { MoneyText(p.valueCents, style = style, color = color) },
                            stackedAlignment = Alignment.End,
                            // One stop for a screen reader, as the line was before it could stack.
                            modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp).semantics(mergeDescendants = true) {},
                        )
                    }
                    items(list, key = { it.id }) { h -> HoldingRow(h, bySymbol[h.symbol]) { onEdit(h.id) } }
                }
                if (view == InvestmentsView.HOLDINGS || !Features.investmentBreakdown) item {
                    Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) { add() }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun HoldingRow(h: Holding, q: app.tasca.data.Quote?, onClick: () -> Unit) {
    val value = q?.valueCents(h.quantity)
    val gain = value?.minus(h.investedCents)
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(h.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val day = q?.previousClose?.takeIf { it > 0 }?.let { (q.price - it) * 100 / it }
            val detail = listOfNotNull(
                "${quantity(h.quantity)} × " + (q?.let { formatTwoDecimals(it.price) + " " + it.currency } ?: "…"),
                day?.let { "today ${pct(it)}" },
            ).joinToString(" · ")
            Text(
                detail, Modifier.amountsSpoken(detail),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            MoneyText(value ?: h.investedCents, fontWeight = FontWeight.SemiBold)
            if (gain != null) {
                val change = "${signedMoney(gain)} ${pct(if (h.investedCents > 0) gain * 100.0 / h.investedCents else null)}"
                Text(
                    change, Modifier.amountsSpoken(change),
                    style = MaterialTheme.typography.bodySmall, color = gainColor(gain),
                )
            }
        }
    }
}
