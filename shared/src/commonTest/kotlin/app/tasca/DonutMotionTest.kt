package app.tasca

import androidx.compose.ui.graphics.Color
import app.tasca.ui.components.DonutShare
import app.tasca.ui.components.Slice
import app.tasca.ui.components.donutArcs
import app.tasca.ui.components.donutShares
import app.tasca.ui.components.mixShares
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** How a donut gets from one set of slices to another. */
class DonutMotionTest {
    private val before = donutShares(listOf(Slice(60, Color.Red, "rent"), Slice(40, Color.Blue, "food")))
    private val after = donutShares(listOf(Slice(50, Color.Green, "travel"), Slice(30, Color.Blue, "food"), Slice(0, Color.Gray, "none")))

    @Test fun sharesAddUpToOneAndLeaveOutWhatIsNotAboveZero() {
        assertEquals(listOf(DonutShare("rent", 0.6f, Color.Red), DonutShare("food", 0.4f, Color.Blue)), before)
        assertEquals(listOf("travel", "food"), after.map { it.key })
        assertEquals(emptyList(), donutShares(listOf(Slice(0, Color.Red), Slice(-5, Color.Blue))))
        assertEquals(listOf(0, 1), donutShares(listOf(Slice(1, Color.Red), Slice(1, Color.Blue))).map { it.key }, "without a key a slice is its place")
    }

    @Test fun theMoveStartsOnTheOldSlicesAndEndsOnTheNew() {
        val start = mixShares(before, after, 0f)
        assertEquals(before.associate { it.key to it.share }, start.filter { it.share > 0f }.associate { it.key to it.share })
        val end = mixShares(before, after, 1f)
        assertEquals(after, end.filter { it.share > 0f })
    }

    @Test fun halfwayAStayingSliceIsBetweenItsSharesANewOneHalfGrownAndAGoneOneHalfShrunk() {
        val half = mixShares(before, after, 0.5f).associateBy { it.key }
        assertEquals(setOf<Any>("travel", "food", "rent"), half.keys)
        assertTrue(abs(half.getValue("food").share - (0.4f + 0.375f) / 2) < 1e-6f)
        assertTrue(abs(half.getValue("travel").share - 0.625f / 2) < 1e-6f)
        assertTrue(abs(half.getValue("rent").share - 0.3f) < 1e-6f)
        // The ring stays closed all the way.
        for (t in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            val arcs = donutArcs(mixShares(before, after, t).map { it.share })
            val gaps = 2f * arcs.count { it.sweep > 0f }
            assertTrue(abs(arcs.sumOf { it.sweep.toDouble() } + gaps - 360.0) < 0.01, "at $t")
        }
    }
}
