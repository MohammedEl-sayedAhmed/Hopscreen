package io.github.mohammedelsayedahmed.hopscreen.video

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.view.View
import android.view.animation.LinearInterpolator

// The parts of the car status page that it draws itself. Only built in code, never inflated from XML.

/**
 * The large time. The view is as wide as the ink of the digits, so the first digit starts exactly on
 * the page's edge, whichever digit it is.
 */
@SuppressLint("ViewConstructor")
internal class CarClockView(context: Context, color: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        letterSpacing = -0.02f
        // Digits with their own widths. With equal widths, a large 1 stands in a hole.
        fontFeatureSettings = "'pnum'"
    }
    private val ink = Rect()

    /** Empty px around the ink, for the soft edge of the digits. */
    val spare = 2

    var text = ""
        set(value) {
            if (field == value) return
            field = value
            contentDescription = value
            requestLayout()
            invalidate()
        }

    /** Gives the digits the size [size], or a smaller one if they are wider than [room]. In px. */
    fun fit(size: Float, room: Float) {
        paint.textSize = size
        paint.getTextBounds(text, 0, text.length, ink)
        if (ink.width() > room) {
            paint.textSize = size * room / ink.width()
            paint.getTextBounds(text, 0, text.length, ink)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(ink.width() + 2 * spare, ink.height() + 2 * spare)

    override fun getBaseline() = spare - ink.top

    override fun onDraw(canvas: Canvas) =
        canvas.drawText(text, (spare - ink.left).toFloat(), (spare - ink.top).toFloat(), paint)
}

/**
 * The line of the state "Starting": a white part crosses the track in 2.4 s, again and again. It is
 * the only motion on the page. When the phone's animations are off, the white part stands still.
 */
@SuppressLint("ViewConstructor")
internal class CarStartLine(
    context: Context,
    private val color: Int,
    private val rtl: Boolean,
    private val track: Int = CarStatusView.TRACK,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val run = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2400
        interpolator = LinearInterpolator()
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { invalidate() }
        // The animations can go off during a run. The line then needs one more drawing, the still one.
        addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) = invalidate()
        })
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) run.cancel() else if (ValueAnimator.areAnimatorsEnabled()) run.start()
    }

    override fun onDetachedFromWindow() {
        run.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paint.color = track
        canvas.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, paint)
        val part = w * PART
        val from = if (run.isRunning) -part + run.animatedValue as Float * (w + part) else w * STILL_AT
        // It comes in at the start edge and goes out at the end edge.
        val x = if (rtl) w - from - part else from
        val left = x.coerceAtLeast(0f)
        val right = (x + part).coerceAtMost(w)
        paint.color = color
        if (right > left) canvas.drawRoundRect(left, 0f, right, h, h / 2, h / 2, paint)
    }

    private companion object {
        const val PART = 0.3f
        const val STILL_AT = 0.22f
    }
}

/**
 * A drawing of the top of the phone with Android Auto's menu: the ⋮ button, then the menu with
 * [items], the names to tap from top to bottom. One name stands on the second line, under a bar for
 * the rest of the menu. The names are English in Android Auto, so they read left to right in Arabic too.
 */
@SuppressLint("ViewConstructor")
internal class CarMenuDrawing(context: Context, private val color: Int, private val rtl: Boolean) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val names = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        this.color = this@CarMenuDrawing.color
    }
    private val outline = Path()

    var items: List<String> = emptyList()
        set(value) {
            field = value
            contentDescription = (listOf("⋮") + value).joinToString(", ")
            invalidate()
        }

    /** One dp of the drawing, in px. */
    var unit = 1f

    override fun onDraw(canvas: Canvas) {
        canvas.scale(unit, unit)
        val w = width / unit
        val h = height / unit

        // The phone has no bottom edge: the page cuts it flat.
        val edge = CarStatusView.STROKE / 2
        outline.rewind()
        outline.moveTo(edge, h)
        outline.lineTo(edge, CORNER)
        outline.arcTo(edge, edge, 2 * CORNER - edge, 2 * CORNER - edge, 180f, 90f, false)
        outline.lineTo(w - CORNER, edge)
        outline.arcTo(w - 2 * CORNER + edge, edge, w - edge, 2 * CORNER - edge, 270f, 90f, false)
        outline.lineTo(w - edge, h)
        stroke(CarStatusView.PHONE_OUTLINE)
        canvas.drawPath(outline, paint)

        bar(canvas, w, INSET, 35.3f, 84f, CarStatusView.TRACK)

        val dotsX = if (rtl) w - DOTS_X else DOTS_X
        stroke(color)
        canvas.drawCircle(dotsX, DOTS_Y, 16.5f, paint)
        fill(color)
        for (y in listOf(DOTS_Y - 6.8f, DOTS_Y, DOTS_Y + 6.8f)) canvas.drawCircle(dotsX, y, 2f, paint)

        fill(CarStatusView.PANEL)
        canvas.drawRoundRect(INSET, 66f, w - INSET, 144f, 9f, 9f, paint)
        val textX = INSET + MENU_PAD
        if (items.size == 1) bar(canvas, w, textX, 85f, 105f, CarStatusView.MENU_BAR)

        val room = w - 2 * textX
        names.textSize = NAME_SIZE
        val widest = items.maxOfOrNull { names.measureText(it) } ?: 0f
        if (widest > room) names.textSize = NAME_SIZE * room / widest
        names.textAlign = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        items.forEachIndexed { i, item ->
            val baseline = SECOND_LINE - (items.lastIndex - i) * LINE
            canvas.drawText(item, if (rtl) w - textX else textX, baseline, names)
        }
    }

    private fun bar(canvas: Canvas, w: Float, start: Float, top: Float, length: Float, color: Int) {
        val x = if (rtl) w - start - length else start
        fill(color)
        canvas.drawRoundRect(x, top, x + length, top + BAR, BAR / 2, BAR / 2, paint)
    }

    private fun fill(color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
    }

    private fun stroke(color: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = CarStatusView.STROKE
        paint.color = color
    }

    private companion object {
        const val CORNER = 30f
        const val INSET = 21f
        const val MENU_PAD = 18f
        const val BAR = 7.5f
        const val DOTS_X = 255.4f
        const val DOTS_Y = 39f
        const val NAME_SIZE = 21f
        const val SECOND_LINE = 129.2f
        const val LINE = 33f
    }
}
