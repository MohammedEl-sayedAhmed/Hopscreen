package io.github.mohammedelsayedahmed.hopscreen.video

import io.github.mohammedelsayedahmed.hopscreen.carui.CarUnits
import io.github.mohammedelsayedahmed.hopscreen.carui.HomeLayout
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** A rectangle in whole pixels of the car's screen. [right] and [bottom] are the first pixels outside. */
data class PixelBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top

    fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom
}

/**
 * Where Android Auto draws while our own bar stands beside it (#253, AgDR-0031).
 *
 * Android Auto keeps a bar of its own at the left of its area, and nobody can turn that off. So it gets an area that is
 * wider than the part that shows, and this bar lies behind ours. The margins of the video cut the area out: one pixel
 * of the video stays one pixel of the screen, and only a video that is too small for the screen is scaled up.
 */
data class AaArea(
    val screenWidth: Int,
    val screenHeight: Int,
    val videoWidth: Int,
    val videoHeight: Int,
    /** The pixels of the video that Android Auto leaves empty, both sides together. Always even. */
    val widthMargin: Int,
    val heightMargin: Int,
    /** The density to ask Android Auto for, for the pixels of the video. */
    val density: Int,
    /** The same density for the pixels of the screen: the size or the number in Settings. */
    val screenDensity: Int,
    /** Screen pixels for one pixel of the video. */
    val scale: Float,
) {
    /** The width of Android Auto's own bar, in pixels of the video. It is black and at the left in every language. */
    val ownBar get() = ownBar(density)

    /** The part of the car's screen that shows Android Auto. */
    val visible get() = visibleOn(screenWidth, screenHeight)

    /**
     * Where the whole video goes on a screen of this size, margins included. The parts outside [visibleOn] are covered or
     * hang over the edges. A size that came after the start of the session scales the picture, because a running session
     * keeps its area.
     */
    fun videoOn(width: Int, height: Int): PixelBox {
        val now = visibleOn(width, height)
        val fit = minOf(now.width.toFloat() / visible.width, now.height.toFloat() / visible.height)
        val zoom = if (now == visible) scale else scale * fit
        val left = floor(now.left - (widthMargin / 2 + ownBar) * zoom).toInt()
        val top = floor(now.top - heightMargin / 2 * zoom).toInt()
        return PixelBox(left, top, left + (videoWidth * zoom).roundToInt(), top + (videoHeight * zoom).roundToInt())
    }

    companion object {
        /** Android Auto's own bar, measured with the real one (#239). */
        private const val OWN_BAR_DP = 80

        /** Android Auto is reported to change the density by itself in a lower area (AgDR-0027). Not measured. */
        private const val LOWEST_AREA_DP = 450

        private fun ownBar(density: Int) = ceil(OWN_BAR_DP * density / 160f).toInt()

        /** The build sheet's place of the picture, on whole pixels. */
        fun visibleOn(width: Int, height: Int): PixelBox {
            val units = CarUnits(width, height)
            val picture = HomeLayout.androidAuto(units)
            return PixelBox(
                (picture.x * units.scale).roundToInt(), (picture.y * units.scale).roundToInt(),
                width - ((units.width - picture.right) * units.scale).roundToInt(),
                height - ((CarUnits.HEIGHT - picture.bottom) * units.scale).roundToInt(),
            )
        }

        /**
         * [density] of the whole screen, or a lower one when the area beside our bar would get less than
         * [LOWEST_AREA_DP] of height. Its own bar would then have another width than the one we hide.
         */
        fun tallEnough(density: Int, screenWidth: Int, screenHeight: Int): Int {
            val highest = visibleOn(screenWidth, screenHeight).height * 160 / LOWEST_AREA_DP
            return minOf(density, highest.coerceAtLeast(AppSettings.DPI_RANGE.first))
        }

        /**
         * The area on a screen of [screenWidth] x [screenHeight] in a video of this size. [density] is the one for the
         * pixels of the screen (see [tallEnough]). Null when the screen has no layout.
         */
        fun beside(screenWidth: Int, screenHeight: Int, videoWidth: Int, videoHeight: Int, density: Int): AaArea? {
            if (!CarUnits(screenWidth, screenHeight).designed) return null
            val visible = visibleOn(screenWidth, screenHeight)
            val width = visible.width + ownBar(density)
            val fits = width <= videoWidth && visible.height <= videoHeight
            // Two pixels less than the video has: the bar and the area are rounded up below.
            val scale = if (fits) 1f else maxOf(width / (videoWidth - 2f), visible.height.toFloat() / videoHeight, 1f)
            val asked = if (fits) density else (density / scale).toInt()
            fun margin(video: Int, content: Float) = (video - ceil(content).toInt()).coerceAtLeast(0) and 1.inv()
            return AaArea(
                screenWidth, screenHeight, videoWidth, videoHeight,
                // Rounded down to even, so the area can be one pixel larger. That pixel is at the right or at the bottom.
                widthMargin = margin(videoWidth, visible.width / scale + ownBar(asked)),
                heightMargin = margin(videoHeight, visible.height / scale),
                density = asked, screenDensity = density, scale = scale,
            )
        }
    }
}
