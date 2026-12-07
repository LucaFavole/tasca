package app.tasca.ui

import androidx.compose.runtime.Composable
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled

// To verify on an iPhone: with Reduce Motion on, nothing slides, rolls or shakes.
@Composable
internal actual fun systemReducesMotion(): Boolean = UIAccessibilityIsReduceMotionEnabled()
