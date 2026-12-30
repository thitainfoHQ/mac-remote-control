package dev.macremote.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

/** Maps between the Mac's screen and the part of it shown on the phone. */
class Viewport {
    var zoom by mutableFloatStateOf(1f); private set
    private var pan by mutableStateOf(Offset.Zero)
    var view by mutableStateOf(Size.Zero)
    var mac by mutableStateOf(Size(1f, 1f))

    val scale get() = minOf(view.width / mac.width, view.height / mac.height) * zoom
    val origin: Offset get() = clamp(pan)

    fun toMac(p: Offset): Offset = (p - origin) / scale.coerceAtLeast(1e-4f)

    fun zoomBy(factor: Float, around: Offset, move: Offset) {
        val anchor = toMac(around)
        zoom = (zoom * factor).coerceIn(1f, 10f)
        pan = clamp(around + move - anchor * scale)
    }

    fun panBy(move: Offset) { pan = clamp(origin + move) }

    fun reset() { zoom = 1f; pan = Offset.Zero }

    /** Pans just enough to keep the pointer in sight while the trackpad moves it. */
    fun follow(x: Float, y: Float) {
        val at = origin + Offset(x, y) * scale
        val mx = view.width * .15f; val my = view.height * .15f
        panBy(Offset(at.x.coerceIn(mx, view.width - mx) - at.x, at.y.coerceIn(my, view.height - my) - at.y))
    }

    private fun clamp(o: Offset) = Offset(axis(o.x, mac.width * scale, view.width), axis(o.y, mac.height * scale, view.height))

    private fun axis(at: Float, content: Float, space: Float) =
        if (content <= space) (space - content) / 2 else at.coerceIn(space - content, 0f)
}
