package app.tasca.ui

import androidx.compose.runtime.Composable

/** The desktop has no such setting; a test sets this to see the app with motion reduced. */
var reduceMotionForTests = false

@Composable
internal actual fun systemReducesMotion(): Boolean = reduceMotionForTests
