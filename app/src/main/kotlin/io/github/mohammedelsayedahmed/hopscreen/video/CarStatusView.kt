package io.github.mohammedelsayedahmed.hopscreen.video

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.DarkHop

/**
 * One car status page, drawn in the Hopscreen mono look: a ring, the title, one short line, and
 * either the menu path to tap or the "Open Android Auto" button. It is drawn from views because
 * a car display has no activity to host a Compose tree.
 *
 * The ring is solid white when the driver must act, a white arc while Android Auto starts, and a
 * thin outline when it is closed. The chip to tap is solid white, as the main action is on the phone.
 *
 * It picks the wide or the stacked layout from its own size (see [CarStatusLayout]) and
 * builds again if that size changes. Sizes are in dp and ignore the phone's font size.
 */
// Only built in code, never inflated from XML, so it needs no XML constructor.
@SuppressLint("ViewConstructor")
class CarStatusView(
    context: Context,
    private val screen: CarScreen,
    private val onOpenAa: () -> Unit,
) : FrameLayout(context) {

    private var built: CarStatusLayout? = null
    private val density = context.resources.displayMetrics.density
    private val rtl = context.resources.configuration.layoutDirection == LAYOUT_DIRECTION_RTL

    init {
        setBackgroundColor(DarkHop.background.toArgb())
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val layout = CarStatusLayout.of(w / density, h / density)
        if (layout != built) build(layout)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun build(layout: CarStatusLayout) {
        built = layout
        removeAllViews()
        val s = Sizes(layout.portrait, layout.scale, density)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(s.px(s.sidePad), 0, s.px(s.sidePad), s.px(s.bottomPad))
        }
        column.addView(ring(s), linear(top = 0))

        val title = when (screen) {
            CarScreen.WAITING -> R.string.car_waiting_title
            CarScreen.STARTING -> R.string.car_starting
            CarScreen.NOT_RESPONDING -> R.string.car_not_responding_title
            CarScreen.CLOSED -> R.string.car_closed_title
        }
        column.addView(label(title, s.title, s.titleLine, DarkHop.text.toArgb()), linear(top = s.px(s.titleGap)))

        when (screen) {
            CarScreen.WAITING -> {
                column.addView(label(R.string.car_lead, s.lead, s.leadLine, DarkHop.secondary.toArgb()), linear(top = s.px(10f)))
                column.addView(path(s, R.string.menu_start_server), linear(top = s.px(s.pathGap)))
            }
            CarScreen.NOT_RESPONDING -> {
                column.addView(label(R.string.car_lead, s.lead, s.leadLine, DarkHop.secondary.toArgb()), linear(top = s.px(10f)))
                column.addView(path(s, R.string.menu_stop_server, R.string.menu_start_server), linear(top = s.px(s.pathGap)))
            }
            CarScreen.STARTING -> Unit
            CarScreen.CLOSED -> column.addView(
                openButton(s),
                LinearLayout.LayoutParams(
                    if (layout.portrait) LayoutParams.MATCH_PARENT else LayoutParams.WRAP_CONTENT,
                    s.px(s.buttonHeight),
                ).apply { topMargin = s.px(s.buttonGap) },
            )
        }
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(wordmark(s), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = s.px(s.wordmarkBottom)
        })
    }

    /** The sizes of one layout, in dp, before the scale. */
    private class Sizes(val portrait: Boolean, val scale: Float, val density: Float) {
        val sidePad = if (portrait) 44f else 72f
        val bottomPad = if (portrait) 74f else 56f
        val title = if (portrait) 46f else 54f
        val titleLine = if (portrait) 54f else 62f
        val titleGap = 22f
        val lead = if (portrait) 27f else 30f
        val leadLine = if (portrait) 34f else 38f
        val pathGap = if (portrait) 16f else 22f
        val pathSpace = if (portrait) 4f else 16f
        val chip = if (portrait) 28f else 30f
        val chipPadV = if (portrait) 14f else 17f
        val chipPadH = 26f
        val arrow = if (portrait) 26f else 30f
        val buttonHeight = if (portrait) 112f else 104f
        val buttonPadH = if (portrait) 24f else 80f
        val buttonText = if (portrait) 36f else 38f
        val buttonGap = if (portrait) 34f else 30f
        val wordmarkBottom = if (portrait) 34f else 30f
        val ring = if (portrait) 112f else 136f

        fun px(dp: Float) = (dp * scale * density + 0.5f).toInt()
    }

    private fun linear(top: Int) = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = top }

    private fun medium() = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private fun label(res: Int, size: Float, line: Float, color: Int) = TextView(context).apply {
        setText(res)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, textPx(size))
        lineHeight = textPx(line).toInt()
        setTextColor(color)
        gravity = Gravity.CENTER
        typeface = medium()
    }

    // A size in dp times the scale, in px, for text. Text ignores the phone's font size.
    private fun textPx(dp: Float) = dp * (built?.scale ?: 1f) * density

    private fun ring(s: Sizes): View {
        val kind = when (screen) {
            CarScreen.WAITING, CarScreen.NOT_RESPONDING -> Ring.ACT
            CarScreen.STARTING -> Ring.BUSY
            CarScreen.CLOSED -> Ring.IDLE
        }
        val size = s.px(s.ring)
        return FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(size, size)
            addView(RingView(context, kind, s.scale * density), LayoutParams(size, size))
            val (icon, tint, share) = when (screen) {
                CarScreen.WAITING -> Triple(R.drawable.ic_car_tap, DarkHop.background, 0.44f)
                CarScreen.NOT_RESPONDING -> Triple(R.drawable.ic_car_refresh, DarkHop.background, 0.44f)
                CarScreen.STARTING -> Triple(R.drawable.ic_hop_mark, DarkHop.text, 0.42f)
                CarScreen.CLOSED -> Triple(R.drawable.ic_car_power, DarkHop.secondary, 0.44f)
            }
            val inner = (size * share).toInt()
            addView(
                ImageView(context).apply {
                    setImageResource(icon)
                    imageTintList = ColorStateList.valueOf(tint.toArgb())
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LayoutParams(inner, inner, Gravity.CENTER),
            )
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }

    /** The ⋮ button, then each menu item to tap. Only the items to tap are solid white. */
    private fun path(s: Sizes, vararg items: Int) = LinearLayout(context).apply {
        orientation = if (s.portrait) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity = if (s.portrait) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
        val gap = s.px(s.pathSpace)
        fun add(child: View, first: Boolean) = addView(
            child,
            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                if (!first) { if (s.portrait) topMargin = gap else marginStart = gap }
            },
        )
        add(chip(s, "⋮", go = false), first = true)
        for (item in items) {
            add(arrow(s), first = false)
            add(chip(s, context.getString(item), go = true), first = false)
        }
    }

    private fun chip(s: Sizes, text: String, go: Boolean) = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_PX, textPx(s.chip))
        typeface = medium()
        includeFontPadding = false
        setTextColor((if (go) DarkHop.background else DarkHop.text).toArgb())
        // Menu names are English on Android Auto's own menu, so they read left to right in any language.
        textDirection = TEXT_DIRECTION_LTR
        gravity = Gravity.CENTER
        setSingleLine()
        setPadding(s.px(s.chipPadH), s.px(s.chipPadV), s.px(s.chipPadH), s.px(s.chipPadV))
        background = GradientDrawable().apply {
            setColor((if (go) DarkHop.text else DarkHop.raised).toArgb())
            cornerRadius = s.px(12f).toFloat()
        }
    }

    private fun arrow(s: Sizes) = TextView(context).apply {
        text = if (s.portrait) "↓" else if (rtl) "←" else "→"
        setTextSize(TypedValue.COMPLEX_UNIT_PX, textPx(s.arrow))
        includeFontPadding = false
        setTextColor(DarkHop.muted.toArgb())
        textDirection = TEXT_DIRECTION_LTR
    }

    private fun openButton(s: Sizes) = TextView(context).apply {
        setText(R.string.car_open_aa)
        val full = textPx(s.buttonText).toInt()
        if (s.portrait) {
            // The button is as wide as the screen allows, so the text is never cut: it shrinks,
            // down to 60 percent, to fit. The wide button wraps its text instead and needs no shrink.
            setAutoSizeTextTypeUniformWithConfiguration(full * 6 / 10, full, 1, TypedValue.COMPLEX_UNIT_PX)
        } else {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, full.toFloat())
        }
        typeface = medium()
        setTextColor(DarkHop.background.toArgb())
        gravity = Gravity.CENTER
        setSingleLine()
        setPadding(s.px(s.buttonPadH), 0, s.px(s.buttonPadH), 0)
        background = GradientDrawable().apply {
            setColor(DarkHop.text.toArgb())
            cornerRadius = s.px(s.buttonHeight) / 2f
        }
        isClickable = true
        // A tap on the car screen, not on the phone.
        setOnClickListener { ActivityLog.tap("car.open_android_auto"); onOpenAa() }
    }

    private fun wordmark(s: Sizes) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = LAYOUT_DIRECTION_LTR
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        val mark = s.px(30f)
        addView(
            ImageView(context).apply {
                setImageResource(R.drawable.ic_hop_mark)
                imageTintList = ColorStateList.valueOf(DarkHop.muted.toArgb())
            },
            LinearLayout.LayoutParams(mark, mark),
        )
        addView(
            TextView(context).apply {
                setText(R.string.app_name)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, textPx(24f))
                typeface = medium()
                includeFontPadding = false
                setTextColor(DarkHop.muted.toArgb())
            },
            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = s.px(10f) },
        )
    }

    private enum class Ring { ACT, BUSY, IDLE }

    /** The ring: a solid disc, a track with a turning arc, or a thin outline. */
    private class RingView(context: Context, private val kind: Ring, private val unit: Float) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var turn = 0f
        private val spin = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 1100
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { turn = it.animatedValue as Float; invalidate() }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (kind == Ring.BUSY) spin.start()
        }

        override fun onDetachedFromWindow() {
            spin.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            val c = width / 2f
            when (kind) {
                Ring.ACT -> {
                    paint.style = Paint.Style.FILL
                    paint.color = DarkHop.text.toArgb()
                    canvas.drawCircle(c, c, c - 2f * unit, paint)
                }
                Ring.IDLE -> {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 4f * unit
                    paint.color = DarkHop.dim.toArgb()
                    canvas.drawCircle(c, c, c - 4f * unit, paint)
                }
                Ring.BUSY -> {
                    val r = c - 5f * unit
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 8f * unit
                    paint.color = DarkHop.track.toArgb()
                    canvas.drawCircle(c, c, r, paint)
                    paint.color = DarkHop.text.toArgb()
                    paint.strokeCap = Paint.Cap.ROUND
                    canvas.drawArc(c - r, c - r, c + r, c + r, turn - 90f, 360f * ARC, false, paint)
                    paint.strokeCap = Paint.Cap.BUTT
                }
            }
        }

        private companion object {
            const val ARC = 0.26f
        }
    }
}
