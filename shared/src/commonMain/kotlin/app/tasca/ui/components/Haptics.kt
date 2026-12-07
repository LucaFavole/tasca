package app.tasca.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/** Whether Settings › Vibration is on. [app.tasca.ui.TascaUi] provides it. */
val LocalVibration = staticCompositionLocalOf { true }

/**
 * What the app lets you feel, one vibration per meaning, the same on every screen. Nothing vibrates while Settings ›
 * Vibration is off, and the phone's own switch for touch feedback silences it too.
 */
class Haptics internal constructor(private val feedback: HapticFeedback, private val on: Boolean) {
    /** A key of the keypad. */
    fun keyTap() = perform(HapticFeedbackType.KeyboardTap)

    /** Something was saved. */
    fun confirm() = perform(HapticFeedbackType.Confirm)

    /** Save did nothing, because something is missing. */
    fun reject() = perform(HapticFeedbackType.Reject)

    /** One choice of a row of choices replaced another. */
    fun tick() = perform(HapticFeedbackType.SegmentTick)

    /** A swipe passed the point where letting go acts. */
    fun threshold() = perform(HapticFeedbackType.GestureThresholdActivate)

    private fun perform(type: HapticFeedbackType) {
        if (on) feedback.performHapticFeedback(type)
    }
}

@Composable
fun rememberHaptics(): Haptics {
    val feedback = LocalHapticFeedback.current
    val on = LocalVibration.current
    return remember(feedback, on) { Haptics(feedback, on) }
}
