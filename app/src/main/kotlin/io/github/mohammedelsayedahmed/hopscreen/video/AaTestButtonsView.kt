package io.github.mohammedelsayedahmed.hopscreen.video

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridLayout
import io.github.mohammedelsayedahmed.hopscreen.aa.AaBlackBar
import io.github.mohammedelsayedahmed.hopscreen.aa.AaServiceDiscovery
import io.github.mohammedelsayedahmed.hopscreen.aa.AaSessionProbe
import io.github.mohammedelsayedahmed.hopscreen.aa.AaTestButton
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings

/**
 * The test buttons over Android Auto (#239), for Car Preview and the car's screen. They stand at the
 * right edge, because Android Auto's own bar is at the left. While they show, the view also measures
 * that bar once in each session. [video] shows Android Auto's picture.
 */
@SuppressLint("ViewConstructor") // Only built in code, never inflated from XML.
internal class AaTestButtonsView private constructor(context: Context, private val video: SurfaceView) : GridLayout(context) {

    private val logger = DiagnosticLogger(context, "aa-test")
    private val main = Handler(Looper.getMainLooper())
    private var secondsOfPicture = 0

    private val everySecond = object : Runnable {
        override fun run() {
            val session = AaSessionProbe.active
            secondsOfPicture = if (session?.showsPicture == true) secondsOfPicture + 1 else 0
            // A Car Preview in the background has no surface. It must not take the only measure of a car session.
            if (secondsOfPicture >= BAR_AFTER_SECONDS && video.holder.surface.isValid) session?.takeBarMeasure()?.let(::measureBar)
            main.postDelayed(this, 1_000)
        }
    }

    init {
        // A tap between two buttons must not open something in Android Auto.
        isClickable = true
        val buttons = AaTestButton.entries
        val height = maxOf(MIN_HEIGHT_PX, dp(MIN_HEIGHT_DP))
        val gap = dp(GAP_DP)
        // One column hides the least of the picture. A low screen has no room for it.
        columnCount = if (buttons.size * (height + gap) <= resources.displayMetrics.heightPixels - dp(SYSTEM_BARS_DP)) 1 else 2
        val text = Paint().apply { textSize = height * TEXT_PART }
        val width = buttons.maxOf { text.measureText(context.getString(it.label)) }.toInt() + height
        for (button in buttons) {
            val place = GridLayout.LayoutParams(ViewGroup.LayoutParams(width, height))
            place.setMargins(gap / 2, gap / 2, gap / 2, gap / 2)
            addView(button(button, height), place)
        }
    }

    private fun button(button: AaTestButton, height: Int) = Button(context).apply {
        setText(button.label)
        isAllCaps = false
        maxLines = 1
        setTextSize(TypedValue.COMPLEX_UNIT_PX, height * TEXT_PART)
        setPadding(0, 0, 0, 0)
        stateListAnimator = null
        // Dark with a white edge, so it stands out on a light map and on a dark one. A press swaps the colours.
        val pressed = intArrayOf(android.R.attr.state_pressed)
        setTextColor(ColorStateList(arrayOf(pressed, intArrayOf()), intArrayOf(CarStatusView.PANEL, Color.WHITE)))
        background = StateListDrawable().apply {
            addState(pressed, shape(Color.WHITE, height))
            addState(intArrayOf(), shape(CarStatusView.PANEL, height))
        }
        setOnClickListener { // tap logged by the line that pressTestButton returns
            logger.log(AaSessionProbe.pressTestButton(button))
        }
    }

    private fun shape(fill: Int, height: Int) = GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(2), Color.WHITE)
        cornerRadius = height / 5f
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        everySecond.run()
    }

    override fun onDetachedFromWindow() {
        main.removeCallbacks(everySecond)
        super.onDetachedFromWindow()
    }

    /** Copies the left half of Android Auto's picture into memory, logs the width of its bar, and drops the copy. */
    private fun measureBar(config: AaServiceDiscovery.Config) {
        // The margins are black too, so only the part that Android Auto draws in counts.
        val left = config.widthMargin / 2
        val top = config.heightMargin / 2
        val copy = runCatching { Bitmap.createBitmap(config.touchWidth / 2, config.touchHeight, Bitmap.Config.ARGB_8888) }.getOrElse {
            logger.log("Android Auto's own bar: no picture to measure ($it)")
            return
        }
        runCatching {
            PixelCopy.request(video, Rect(left, top, left + copy.width, top + copy.height), copy, { result ->
                if (result == PixelCopy.SUCCESS) {
                    val rows = List(BAR_ROWS) { i ->
                        IntArray(copy.width).also { copy.getPixels(it, 0, copy.width, 0, (2 * i + 1) * copy.height / (2 * BAR_ROWS), copy.width, 1) }
                    }
                    logger.log(AaBlackBar.line(rows, config.touchWidth, config.density))
                } else {
                    logger.log("Android Auto's own bar: no picture to measure (error $result)")
                }
                copy.recycle()
            }, main)
        }.onFailure {
            logger.log("Android Auto's own bar: no picture to measure ($it)")
            copy.recycle()
        }
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    companion object {
        /** The least height of a button: px for a finger on the car's screen, dp for the phone. */
        private const val MIN_HEIGHT_PX = 84
        private const val MIN_HEIGHT_DP = 48
        private const val GAP_DP = 6
        private const val EDGE_DP = 12
        private const val SYSTEM_BARS_DP = 60
        private const val TEXT_PART = 0.32f

        /** Android Auto shows a start page first, so the measure waits for its real page. */
        private const val BAR_AFTER_SECONDS = 8
        private const val BAR_ROWS = 40

        /** Adds the buttons over [video] when the switch in the developer tools is on. */
        @SuppressLint("RtlHardcoded") // Android Auto's bar is at the left in every language.
        fun attach(context: Context, root: FrameLayout, video: SurfaceView) {
            if (!AppSettings.aaTestButtons(context)) return
            val place = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.RIGHT or Gravity.CENTER_VERTICAL)
            val view = AaTestButtonsView(context, video)
            root.addView(view, place.apply { rightMargin = view.dp(EDGE_DP) })
        }
    }
}
