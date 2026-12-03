package app.tasca

import android.app.Application
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The tab bar floats above the phone's navigation bar, whether that is the gesture handle or three buttons, and clear of
 * the buttons when they sit at the side, as in landscape; Home's add button stays above the tab bar.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class TabBarInsetsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun theBarFloatsAboveTheNavigationBar() {
        compose.waitUntilAtLeastOneExists(hasText("Expenses"), 30_000)
        val dp = compose.density.density
        fun px(dps: Int) = (dps * dp).toInt()
        val bars = listOf(
            "the gesture handle" to Insets.of(0, 0, 0, px(24)),
            "three buttons" to Insets.of(0, 0, 0, px(48)),
            "three buttons at the side" to Insets.of(0, 0, px(48), 0),
        )
        for ((name, bar) in bars) {
            // Robolectric gives the window no navigation bar, so the test hands it one.
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), bar)
                .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
                .build()
            compose.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(compose.activity.window.decorView, insets) }
            compose.waitForIdle()

            val screen = compose.onNode(isRoot()).fetchSemanticsNode().boundsInRoot
            val tabs = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).fetchSemanticsNodes().map { it.boundsInRoot }
            val air = px(8)
            assertTrue("with $name, the tabs reach ${tabs.maxOf { it.bottom }} of ${screen.bottom}", tabs.all { it.bottom <= screen.bottom - bar.bottom - air })
            assertTrue("with $name, the tabs reach ${tabs.maxOf { it.right }} of ${screen.right}", tabs.all { it.right <= screen.right - bar.right - air })
            val add = compose.onNodeWithContentDescription("Add transaction").fetchSemanticsNode().boundsInRoot
            assertTrue("with $name, the add button reaches ${add.bottom}, under the tabs' top", add.bottom <= tabs.minOf { it.top })
            assertTrue("with $name, the add button reaches ${add.right}, into the buttons at the side", add.right <= screen.right - bar.right)
        }
    }
}
