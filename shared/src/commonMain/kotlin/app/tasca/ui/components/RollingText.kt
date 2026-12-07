package app.tasca.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import app.tasca.ui.LocalReduceMotion
import app.tasca.ui.MASK
import app.tasca.ui.motion

/**
 * Lets the digits of an amount roll when it changes: each character that differs slides out and its replacement slides
 * in, upward when the amount grew and downward when it shrank, while the others stay still. Characters are matched
 * from the right, cents to cents.
 *
 * Only the drawing changes, and only for [ROLL_MILLIS]: the text keeps its node, its size, its automatic shrinking and
 * what a screen reader hears, which is the new amount from the first frame. Nothing rolls when the text is first
 * shown, when either amount is hidden, when the two were laid out at different sizes or over more than one line, or
 * while the phone reduces motion.
 */
internal class Roll {
    private var text: String? = null
    private var value = 0L
    private var layout: TextLayoutResult? = null
    private var old: TextLayoutResult? = null
    private var up = true
    /** A change was seen and its roll has not started counting yet: it is drawn at its start. */
    private var pending = false
    private val progress = Animatable(1f)

    /** Called after each composition with what the text now shows. */
    fun show(newText: String, newValue: Long) {
        if (text != null && newText != text) {
            old = layout
            up = newValue > value
            pending = true
        }
        text = newText
        value = newValue
    }

    fun laidOut(result: TextLayoutResult) {
        layout = result
    }

    suspend fun run(spec: AnimationSpec<Float>) {
        if (!pending) return
        progress.snapTo(0f)
        pending = false
        progress.animateTo(1f, spec)
        old = null
    }

    fun ContentDrawScope.draw(still: Boolean) {
        // Read even while pending, so that the roll's first step redraws the text.
        val running = progress.value
        val p = if (pending) 0f else running
        val from = old
        val to = layout
        if (still || p >= 1f || from == null || to == null || !rolls(from, to)) return drawContent()
        val a = from.layoutInput.text.text
        val b = to.layoutInput.text.text
        val height = size.height
        val direction = if (up) 1f else -1f
        for (i in b.indices) {
            val j = a.length - (b.length - i)
            val box = to.getBoundingBox(i)
            clipRect(box.left, 0f, box.right, height) {
                if (j >= 0 && a[j] == b[i]) drawText(to)
                else {
                    translate(top = direction * height * (1f - p)) { drawText(to) }
                    if (j >= 0) translate(left = box.left - from.getBoundingBox(j).left, top = -direction * height * p) { drawText(from) }
                }
            }
        }
    }

    private fun rolls(from: TextLayoutResult, to: TextLayoutResult): Boolean {
        val a = from.layoutInput.text.text
        val b = to.layoutInput.text.text
        return MASK !in a && MASK !in b && from.lineCount == 1 && to.lineCount == 1 && from.size.height == to.size.height &&
            // The text on screen is the one this layout is of: a change not laid out yet draws as it is.
            b == text && a != b
    }
}

/** How long a changed digit takes to roll. */
internal const val ROLL_MILLIS = 250

/**
 * The state behind [rolling] for a text that shows [text], worth [value]: give its [Roll.laidOut] to the Text's
 * onTextLayout.
 */
@Composable
internal fun rememberRoll(text: String, value: Long): Roll {
    val roll = remember { Roll() }
    SideEffect { roll.show(text, value) }
    val spec = motion<Float>(ROLL_MILLIS)
    LaunchedEffect(text) { roll.run(spec) }
    return roll
}

/** Draws the text through [roll], which see. */
@Composable
internal fun Modifier.rolling(roll: Roll): Modifier {
    val still = LocalReduceMotion.current
    return drawWithContent { with(roll) { draw(still) } }
}
