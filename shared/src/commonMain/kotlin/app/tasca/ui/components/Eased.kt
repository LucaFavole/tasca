package app.tasca.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import app.tasca.ui.LocalReduceMotion
import app.tasca.ui.motion

/**
 * What a chart draws while it moves from the values it showed to new ones. [value] is meant to be read while drawing,
 * so a frame of the move redraws the chart and nothing else. A change that arrives mid-move starts from what is drawn.
 */
internal class Eased<T>(initial: T, private val mix: (from: T, to: T, t: Float) -> T) {
    private var from = initial
    private var to by mutableStateOf(initial)
    private val t = Animatable(1f)

    val value: T get() = if (t.value >= 1f) to else mix(from, to, t.value)

    suspend fun moveTo(target: T, spec: AnimationSpec<Float>) {
        if (target != to) {
            from = value
            to = target
            t.snapTo(0f)
        }
        // Also when the target is the one already headed for: a move that was cut short goes on to its end.
        if (t.value < 1f) t.animateTo(1f, spec)
    }
}

/**
 * [target] as a chart should draw it now: it is [target] when first shown, and after a change it eases there in about
 * 400 ms through [mix]. While the phone reduces motion it is always [target].
 */
@Composable
internal fun <T> eased(target: T, mix: (from: T, to: T, t: Float) -> T): () -> T {
    val eased = remember { Eased(target, mix) }
    val spec = motion<Float>(CHART_MILLIS)
    LaunchedEffect(target) { eased.moveTo(target, spec) }
    val latest by rememberUpdatedState(target)
    val still = LocalReduceMotion.current
    return { if (still) latest else eased.value }
}

/** [eased] for one number, such as how much of a bar is filled. */
@Composable
internal fun eased(target: Float): () -> Float = eased(target) { from, to, t -> from + (to - from) * t }

/** How long a chart takes to reach new values. */
internal const val CHART_MILLIS = 400
