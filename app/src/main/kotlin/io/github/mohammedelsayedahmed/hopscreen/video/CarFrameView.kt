package io.github.mohammedelsayedahmed.hopscreen.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.graphics.toArgb
import io.github.mohammedelsayedahmed.hopscreen.aa.NightMode
import io.github.mohammedelsayedahmed.hopscreen.carui.CARD_CORNER
import io.github.mohammedelsayedahmed.hopscreen.carui.CarColors
import io.github.mohammedelsayedahmed.hopscreen.carui.CarUnits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.ceil

/** A part of [CarLayer] that does not take the touches of its whole rectangle. */
internal interface TouchShape {
    /** [x] and [y] count from the top left corner of the part. */
    fun takes(x: Float, y: Float): Boolean
}

/**
 * The ground around Android Auto's picture (#253): it covers Android Auto's own bar and the empty margins of the video,
 * and it gives the picture its round corners. It takes the touches outside the picture and none inside, also not in
 * the four corners.
 *
 * It is eight small views and not one: Android gives the whole rectangle of a view that draws to our window, and the
 * video under it would then cost more on each frame.
 */
@SuppressLint("ViewConstructor") // Only built in code, never inflated from XML.
internal class CarFrameView(context: Context, screenWidth: Int, screenHeight: Int) : FrameLayout(context), TouchShape {
    private val picture = AaArea.visibleOn(screenWidth, screenHeight)
    private val corner = ceil(CARD_CORNER * CarUnits(screenWidth, screenHeight).scale).toInt()
    private val ground = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edges = listOf(
        PixelBox(0, 0, picture.left, screenHeight),
        PixelBox(picture.right, 0, screenWidth, screenHeight),
        PixelBox(picture.left, 0, picture.right, picture.top),
        PixelBox(picture.left, picture.bottom, picture.right, screenHeight),
    ).map { place(View(context), it) }
    private val corners = listOf(false, true).flatMap { right -> listOf(false, true).map { bottom -> corner(right, bottom) } }
    private var colours: Job? = null

    override fun takes(x: Float, y: Float) = !picture.contains(x, y)

    /** Night without a location, as on Home. */
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        paint(NightMode.night.value)
        colours = CoroutineScope(Dispatchers.Main.immediate).launch { NightMode.night.collect(::paint) }
    }

    override fun onDetachedFromWindow() {
        colours?.cancel()
        super.onDetachedFromWindow()
    }

    private fun paint(night: Boolean?) {
        val color = CarColors.of(night).ground.toArgb()
        ground.color = color
        edges.forEach { it.setBackgroundColor(color) }
        corners.forEach(View::invalidate)
    }

    private fun corner(right: Boolean, bottom: Boolean): View {
        val left = if (right) picture.right - corner else picture.left
        val top = if (bottom) picture.bottom - corner else picture.top
        val size = corner.toFloat()
        // The square without the quarter of the circle that lies in it. The circle's other parts are outside the view.
        val outside = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(0f, 0f, size, size, Path.Direction.CW)
            addCircle(if (right) 0f else size, if (bottom) 0f else size, size, Path.Direction.CW)
        }
        val view = object : View(context) {
            override fun onDraw(canvas: Canvas) {
                canvas.clipRect(0f, 0f, size, size)
                canvas.drawPath(outside, ground)
            }
        }
        return place(view, PixelBox(left, top, left + corner, top + corner))
    }

    @SuppressLint("RtlHardcoded") // Android Auto's own bar is at the left in every language, and so is ours.
    private fun place(view: View, box: PixelBox): View {
        addView(view, LayoutParams(box.width, box.height, Gravity.LEFT or Gravity.TOP).apply { leftMargin = box.left; topMargin = box.top })
        return view
    }
}
