package app.tasca.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasca.domain.Money
import app.tasca.domain.historyMonths
import app.tasca.domain.usualMonths
import app.tasca.ui.AppViewModel
import app.tasca.ui.components.EmptyHint
import app.tasca.ui.components.SectionCard
import app.tasca.ui.components.TxnItem
import app.tasca.ui.theme.LocalMoneyColors

/**
 * One expense category over [historyMonths]: what it cost each month, what a usual month costs, and the transactions
 * of the month picked in the chart. It opens on the month Stats was showing, or on this month when that one is older
 * than the chart goes.
 */
@Composable
fun CategoryScreen(vm: AppViewModel, categoryId: Long, onBack: () -> Unit, onEditTxn: (Long) -> Unit) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    val category = categories.firstOrNull { it.id == categoryId }
    val months = historyMonths()
    val now = months.last()
    val all by vm.statsCategories.collectAsStateWithLifecycle()
    val picked by vm.statsMonth.collectAsStateWithLifecycle()
    val month = picked.takeIf { it in months } ?: now
    val rows by remember(categoryId, month) { vm.categoryTxns(categoryId, month) }.collectAsStateWithLifecycle(emptyList())

    val byMonth = all.filter { it.categoryId == categoryId }.associate { it.month to it.totalCents }
    val usual = usualMonths(months, all)[categoryId]
    val spent = byMonth[month.toString()] ?: 0L
    val color = category?.let { Color(it.color) } ?: MaterialTheme.colorScheme.primary

    SubScreen(category?.name.orEmpty(), onBack) {
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            item {
                SectionCard(title = "Month by month") {
                    MonthBars(months.map { MonthBar(it, listOf((byMonth[it.toString()] ?: 0L) to color)) }, month) { vm.statsMonth.value = it }
                    Spacer(Modifier.height(12.dp))
                    Text(month.format(LONG_MONTH), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(Money.format(spent), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    if (usual != null) {
                        // The month still running is not compared: it is less than usual until its last day.
                        val diff = spent - usual
                        val compared = when {
                            month == now || diff == 0L -> ""
                            diff > 0 -> " · ${Money.format(diff, true)} more"
                            else -> " · ${Money.format(-diff, true)} less"
                        }
                        Text(
                            "A usual month: ${Money.format(usual, true)}$compared",
                            style = MaterialTheme.typography.bodySmall,
                            color = when {
                                compared.isEmpty() -> MaterialTheme.colorScheme.onSurfaceVariant
                                diff > 0 -> LocalMoneyColors.current.expense
                                else -> LocalMoneyColors.current.income
                            },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            if (rows.isEmpty()) item { EmptyHint("Nothing in ${month.format(LONG_MONTH)}.") }
            items(rows, key = { it.id }) { row -> TxnItem(row) { onEditTxn(row.id) } }
        }
    }
}
