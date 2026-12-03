package app.tasca.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * A modal bottom sheet, opened fully, whose [content] scrolls; a [sheetState] passed in should skip the half-open
 * position too. It stops below the status bar.
 *
 * Material pads a sheet's content by the part of the status bar the sheet covers, so a sheet that reaches it changes
 * height while it is dragged and keeps snapping to a new resting point. A drag started in the content doesn't hold
 * the sheet still for that, and content taller than the screen by less than the status bar made the sheet shake
 * instead of closing. Kept below the status bar, with no top padding of its own, its height never changes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScrollingSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        // Read in the sheet's own window, unlike a WindowInsets built here, which would come from the screen behind it.
        modifier = Modifier.statusBarsPadding(),
        sheetState = sheetState,
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom) },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp), content = content)
    }
}
