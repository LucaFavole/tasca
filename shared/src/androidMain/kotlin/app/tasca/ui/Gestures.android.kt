package app.tasca.ui

import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

internal actual val backClosesPages: Boolean = true

/** Android leaves an app at most 200 dp of each edge's height, so the band is that tall, in the middle. */
internal actual fun Modifier.keepEdgeGesturesOff(): Modifier = composed {
    val most = with(LocalDensity.current) { 200.dp.toPx() }
    systemGestureExclusion { box ->
        val band = minOf(box.size.height.toFloat(), most)
        val top = (box.size.height - band) / 2
        Rect(0f, top, box.size.width.toFloat(), top + band)
    }
}
