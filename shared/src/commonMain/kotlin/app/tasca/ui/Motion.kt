package app.tasca.ui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.EaseIn
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

/** Whether the phone asks apps to drop their animations: "Remove animations" on Android, Reduce Motion on iPhone. */
@Composable
internal expect fun systemReducesMotion(): Boolean

/** [systemReducesMotion] for the screens: [TascaUi] provides it and reads it again each time the app comes back. */
val LocalReduceMotion = staticCompositionLocalOf { false }

/**
 * How anything in the app moves: over [millis], or at once while the phone reduces motion. Every animation takes its
 * spec from here, so none depends on what each platform's Compose does with that setting by itself.
 */
@Composable @ReadOnlyComposable
internal fun <T> motion(millis: Int): FiniteAnimationSpec<T> = if (LocalReduceMotion.current) snap() else tween(millis)

/** [motion] for something that springs back to where it rests with a small bounce, in about 150 ms. */
@Composable @ReadOnlyComposable
internal fun <T> motionSpring(): FiniteAnimationSpec<T> =
    if (LocalReduceMotion.current) snap() else spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)

/**
 * [motion] for something that falls from a height of 1 to its place at 0, faster and faster, and bounces once where it
 * lands, all in 600 ms.
 */
@Composable @ReadOnlyComposable
internal fun motionDrop(): FiniteAnimationSpec<Float> = if (LocalReduceMotion.current) snap() else keyframes {
    durationMillis = 600
    1f at 0 using EaseIn
    0f at 380 using EaseOut
    0.08f at 490 using EaseIn
}
