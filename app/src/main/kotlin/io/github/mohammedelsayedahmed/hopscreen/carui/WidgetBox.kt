package io.github.mohammedelsayedahmed.hopscreen.carui

import androidx.annotation.StringRes
import io.github.mohammedelsayedahmed.hopscreen.R
import kotlin.math.roundToInt

/** What a widget says about its size, in dp. 0 stands for a size that it does not name. */
internal data class WidgetShape(val minWidth: Float, val minHeight: Float, val maxWidth: Float = 0f, val maxHeight: Float = 0f) {
    companion object {
        /**
         * Android gives the sizes in whole px of a display with [density]. A widget names whole dp, so this takes the rounding
         * back. As Android says, a largest size below the smallest one does not count.
         */
        fun ofPixels(density: Float, minWidth: Int, minHeight: Int, maxWidth: Int, maxHeight: Int): WidgetShape {
            fun dp(px: Int) = (px / density).roundToInt().toFloat()
            return WidgetShape(
                dp(minWidth), dp(minHeight),
                if (maxWidth >= minWidth) dp(maxWidth) else 0f, if (maxHeight >= minHeight) dp(maxHeight) else 0f,
            )
        }
    }
}

/**
 * The box of the phone's widget on the clock card, and the widget's own size in it, in units (docs/car-screen.md,
 * "The widget box"). The box stands 20 from the top and from the outer edge of the card. The widget stands in its middle.
 */
internal data class WidgetBox(val width: Float, val height: Float, val flat: Boolean, val widgetWidth: Float, val widgetHeight: Float) {

    /** The size that the widget's app hears, in whole dp. Never more than its place. [unitsPerDp] as in [of]. */
    fun widgetDp(unitsPerDp: Float): Pair<Int, Int> {
        // The small part is for a whole number that the division made a little smaller, such as 94.99999.
        fun dp(size: Float) = (size / unitsPerDp + 0.01f).toInt()
        return dp(widgetWidth) to dp(widgetHeight)
    }

    companion object {
        /** The sheet has a box for 2:1 and one for 3:1. A widget between them gets the nearer one. */
        private const val FLAT = 2.5f

        /** [unitsPerDp] is the size of one dp of the car's display. */
        fun of(units: CarUnits, shape: WidgetShape, unitsPerDp: Float): WidgetBox {
            val width = units.pick(416f, minOf(416f, units.width - 934f))
            val flat = shape.minHeight > 0 && shape.minWidth >= FLAT * shape.minHeight
            val height = if (flat) width / 4 else width / 2
            // A widget is never stretched over the largest size that it names.
            fun fit(box: Float, most: Float) = if (most > 0) minOf(box, most * unitsPerDp) else box
            return WidgetBox(width, height, flat, fit(width, shape.maxWidth), fit(height, shape.maxHeight))
        }
    }
}

/**
 * What the page on the phone knows about the chosen widget. The car shows a box only for a widget that draws something
 * of its own, and never an error text. [sentence] tells the driver on the phone why the car shows none.
 */
internal enum class WidgetState(@StringRes val sentence: Int?) {
    NONE(null),
    CHOSEN(null),

    /** Its app is no longer on the phone, or Android took the widget away from Hopscreen. */
    GONE(R.string.car_widget_gone),

    /** It drew nothing in Hopscreen: its app is stopped, or it draws only in its maker's home screen. */
    SILENT(R.string.car_widget_silent);

    /** The row can name the widget: the phone still has it. */
    val named get() = this == CHOSEN || this == SILENT

    companion object {
        /** [chosen]: a widget is stored. [bound]: Android still has it for Hopscreen. [silent]: the car saw nothing of it. */
        fun of(chosen: Boolean, bound: Boolean, silent: Boolean) = when {
            !chosen -> NONE
            !bound -> GONE
            silent -> SILENT
            else -> CHOSEN
        }
    }
}
