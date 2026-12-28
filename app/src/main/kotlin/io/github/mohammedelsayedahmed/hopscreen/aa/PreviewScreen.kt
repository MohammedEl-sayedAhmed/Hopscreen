package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.link.TouchPoint
import io.github.mohammedelsayedahmed.hopscreen.video.PixelBox
import kotlin.math.roundToInt

/** A car screen that Car Preview shows on the phone (#259), in px. */
data class PreviewScreen(val width: Int, val height: Int) {

    /** Where the picture stands on the phone: as large as it can be between the four edges, in the middle, with its own shape. */
    fun placeIn(left: Int, top: Int, right: Int, bottom: Int): PixelBox {
        val scale = minOf((right - left).toFloat() / width, (bottom - top).toFloat() / height).coerceAtLeast(0f)
        val w = (width * scale).roundToInt()
        val h = (height * scale).roundToInt()
        val x = left + (right - left - w) / 2
        val y = top + (bottom - top - h) / 2
        return PixelBox(x, y, x + w, y + h)
    }

    /** A finger on the picture, which is [shownWidth] x [shownHeight] on the phone, as the car would report it. */
    fun finger(id: Int, x: Float, y: Float, shownWidth: Int, shownHeight: Int) =
        TouchPoint(id, x * width / shownWidth, y * height / shownHeight)

    companion object {
        /** The screen of the build sheet (docs/car-screen.md). */
        val CAR = PreviewScreen(1760, 720)
    }
}
