package app.tasca.ui

import androidx.compose.ui.Modifier

internal actual val backClosesPages: Boolean = false

/** iOS has no edge gesture to keep off: the left edge's Back does nothing on the recap. */
internal actual fun Modifier.keepEdgeGesturesOff(): Modifier = this
