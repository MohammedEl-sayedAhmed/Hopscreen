package io.github.mohammedelsayedahmed.hopscreen.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.view.View
import android.widget.FrameLayout

/**
 * One of our own screens on the layer, such as a bar. [make] builds its view, from Android views or as a `ComposeView`.
 * The view's layout params say where it stands; without them it covers the screen. [make] runs again when the
 * car display gets a new size, so it must not keep the view. The part must not move or grow by an animation of its view
 * (translation, scale): Android shows it over the video only where the last layout put it.
 */
internal class CarPart(val make: (Context) -> View)

/**
 * The layer for our own screens, above Android Auto's video in the same window (#241). It has no background, so it is
 * transparent where no part shows, and with no part Android has nothing extra to draw.
 */
@SuppressLint("ViewConstructor")
internal class CarLayer(context: Context) : FrameLayout(context) {
    private val area = Rect()

    /**
     * True when a part shows at this point. The whole rectangle of a part counts, also where the part is see-through,
     * unless the part is a [TouchShape]. A part with alpha 0 is only drawn once for later and takes no touch.
     */
    fun covers(x: Float, y: Float): Boolean = (0 until childCount).any { i ->
        val part = getChildAt(i)
        part.getHitRect(area)
        part.visibility == VISIBLE && part.alpha > 0f && area.contains(x.toInt(), y.toInt()) &&
            (part !is TouchShape || part.takes(x - area.left, y - area.top))
    }
}
