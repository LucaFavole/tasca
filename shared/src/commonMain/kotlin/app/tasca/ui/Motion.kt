package app.tasca.ui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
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
