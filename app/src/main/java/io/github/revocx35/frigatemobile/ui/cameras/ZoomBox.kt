package io.github.revocx35.frigatemobile.ui.cameras

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.toOffset

/** How far a [ZoomBox] is zoomed in, and where its content's center sits relative to the center of the box (px). */
internal data class Zoom(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    /** The zoom after a gesture at [at]: the point under the fingers stays there, and the content covers the box. */
    fun by(change: Float, at: Offset, pan: Offset, size: IntSize): Zoom {
        val next = (scale * change).coerceIn(1f, MAX_ZOOM)
        val fromCenter = at - size.center.toOffset()
        val moved = fromCenter - (fromCenter - offset) * (next / scale) + pan
        val maxX = (next - 1) * size.width / 2
        val maxY = (next - 1) * size.height / 2
        return Zoom(next, Offset(moved.x.coerceIn(-maxX, maxX), moved.y.coerceIn(-maxY, maxY)))
    }
}

/** Pinch to zoom, drag to look around, double tap to zoom in and back out. */
@Composable
fun ZoomBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var zoom by remember { mutableStateOf(Zoom()) }
    Box(
        modifier
            .pointerInput(Unit) { detectTransformGestures { at, pan, change, _ -> zoom = zoom.by(change, at, pan, size) } }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { at ->
                    zoom = if (zoom.scale > 1f) Zoom() else zoom.by(DOUBLE_TAP_ZOOM, at, Offset.Zero, size)
                })
            },
    ) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom.scale
                scaleY = zoom.scale
                translationX = zoom.offset.x
                translationY = zoom.offset.y
            },
        ) { content() }
    }
}

private const val MAX_ZOOM = 8f
private const val DOUBLE_TAP_ZOOM = 2.5f
