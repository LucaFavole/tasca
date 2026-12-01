package app.tasca.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tasca.data.Holding
import app.tasca.domain.Countries
import app.tasca.domain.SliceDetail
import app.tasca.ui.DonutPart
import app.tasca.ui.PartColor
import kotlinx.coroutines.launch

/**
 * What one legend line of a donut is made of: a region's countries, then the holdings that bring it, with values as
 * the dashboard's switch shows them, of the stock part. The holdings behind Other or No data open their edit screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SliceSheet(
    part: DonutPart,
    detail: SliceDetail,
    values: Values,
    holdings: List<Holding>,
    onEdit: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val noData = part.color == PartColor.NoData
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            Text(part.label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Caption("${values.of(part)} of your stocks")
            if (detail.countries.isNotEmpty()) {
                Heading("Countries")
                val rows = detail.countries.size
                detail.countries.filter { shown(it.pct, rows) }.forEach { SheetLine(Countries.name(it.key!!), values.of(it.pct, it.cents)) }
            }
            Heading("Held through")
            if (noData) Caption("Tap one to open it.")
            for (c in detail.holdings) {
                val id = holdings.firstOrNull { it.symbol == c.symbol }?.id
                val open: (() -> Unit)? = if (noData && id != null) {
                    { scope.launch { state.hide() }.invokeOnCompletion { onDismiss(); onEdit(id) } }
                } else null
                SheetLine(c.name, values.of(c.pct, c.cents), open)
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, Modifier.padding(top = 20.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun SheetLine(name: String, value: String, onClick: (() -> Unit)? = null) {
    val row = Modifier.fillMaxWidth()
    Row(
        if (onClick == null) row.padding(vertical = 8.dp)
        else row.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Edit", onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = if (onClick == null) Color.Unspecified else MaterialTheme.colorScheme.primary,
        )
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
