package app.tasca.ui

import androidx.compose.ui.Modifier

/**
 * Whether Back closes a full-screen page such as the month recap. On iPhone Back is the swipe from the left edge,
 * which a page swiped sideways would set off by accident, so there the recap closes only by its X, a swipe down or Done.
 */
internal expect val backClosesPages: Boolean

/** Keeps the phone's edge gestures, such as Android's Back, off a band across the middle of this, so a sideways swipe there stays a swipe. */
internal expect fun Modifier.keepEdgeGesturesOff(): Modifier
