package app.tasca

import android.app.Application
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.tasca.ui.components.ScrollingSheet
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * A sheet whose list is taller than the screen by less than the status bar, as a donut's large sheet can be, follows a
 * finger that drags it down from inside the list. Material's sheet shook there, jumping back up on every frame.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class ScrollingSheetTest {
    @get:Rule val compose = createComposeRule()

    @OptIn(ExperimentalMaterial3Api::class)
    @Test fun followsADragThatStartsInItsList() {
        // A phone's 30 dp status bar. The sheet shook within Material's 56 dp of its open position, where the jumps don't
        // carry it past the point at which it would close instead.
        val statusBar = 90
        val overflow = statusBar / 2
        var listHeight by mutableIntStateOf(0)
        compose.setContent {
            ScrollingSheet(onDismissRequest = {}) {
                Spacer(Modifier.height(with(LocalDensity.current) { listHeight.toDp() }))
            }
        }
        compose.waitForIdle()
        // Robolectric gives the sheet's window no status bar, so the test hands it one.
        val window = ShadowDialog.getLatestDialog().window!!
        val bars = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, statusBar, 0, 0))
            .setVisible(WindowInsetsCompat.Type.statusBars(), true)
            .build()
        // Material's drag handle is a 4 dp bar with 22 dp above and below it; the sheet's content keeps 24 dp at its foot.
        val aboveAndBelowList = with(compose.density) { (48.dp + 24.dp).roundToPx() }
        compose.runOnUiThread {
            ViewCompat.dispatchApplyWindowInsets(window.decorView, bars)
            listHeight = window.decorView.height - statusBar - aboveAndBelowList + overflow
        }
        compose.waitForIdle()
        val list = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        fun range() = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        val scrollable = range().maxValue()
        assertTrue("the list must overflow by less than the status bar, not by $scrollable px", scrollable in 1f..(statusBar - 1f))

        // As on the phone: scroll down a little first, then drag down with the finger inside the list.
        list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, scrollable) }
        compose.waitForIdle()
        assertTrue("the list didn't scroll to its end", range().value() == scrollable)
        // Material names the sheet's surface, whose top edge is what shook, by this pane title.
        val sheet = compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Bottom Sheet"))
        fun top() = sheet.fetchSemanticsNode().boundsInRoot.top
        val steps = 20
        val step = 25f
        list.performTouchInput { down(center) }
        val tops = mutableListOf(top())
        repeat(steps) {
            list.performTouchInput { moveBy(Offset(0f, step)) }
            compose.waitForIdle()
            tops += top()
        }
        list.performTouchInput { up() }

        val shown = tops.map { it.toInt() }
        assertTrue("the sheet jumped up while dragged down: $shown", tops.zipWithNext().none { (a, b) -> b < a - 1f })
        // In this test the sheet moves on every other step, exactly as it does when dragged by its handle, which closes it
        // cleanly on the phone. While it shook, it never got further than one step.
        assertTrue("the sheet didn't follow the finger: $shown", tops.last() - tops.first() > steps * step / 4)
    }
}
