package app.tasca.ui

import androidx.compose.ui.Modifier

internal actual val backClosesPages: Boolean = true

/** The desktop, which only runs the tests, has no edge gestures. */
internal actual fun Modifier.keepEdgeGesturesOff(): Modifier = this
