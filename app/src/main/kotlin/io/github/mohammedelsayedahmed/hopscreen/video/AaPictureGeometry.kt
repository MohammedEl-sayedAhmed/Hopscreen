package io.github.mohammedelsayedahmed.hopscreen.video

/**
 * Where the Android Auto video goes on the car screen, and which video pixel a touch hits. The view is
 * centered on the screen and holds the whole video. The margins hang over the edges and are cut off there.
 */
internal class AaPictureGeometry(
    private val videoWidth: Int,
    private val videoHeight: Int,
    private val widthMargin: Int,
    private val heightMargin: Int,
) {
    /** The part of the video that Android Auto draws in. */
    private val contentWidth = (videoWidth - widthMargin).coerceAtLeast(1)
    private val contentHeight = (videoHeight - heightMargin).coerceAtLeast(1)

    /** Screen pixels for one video pixel. [fill] covers the whole screen and cuts the content; without it all of the content shows. */
    fun scale(screenWidth: Int, screenHeight: Int, fill: Boolean): Float {
        val x = screenWidth.toFloat() / contentWidth
        val y = screenHeight.toFloat() / contentHeight
        return if (fill) maxOf(x, y) else minOf(x, y)
    }

    /** The size of the view that shows the whole video, margins included. */
    fun viewSize(screenWidth: Int, screenHeight: Int, fill: Boolean): Pair<Int, Int> {
        val scale = scale(screenWidth, screenHeight, fill)
        return (videoWidth * scale).toInt() to (videoHeight * scale).toInt()
    }

    /** The content pixel under the point [x], [y] of a view of [viewWidth] x [viewHeight]. A point on a margin gives the nearest content pixel. */
    fun contentPixel(x: Float, y: Float, viewWidth: Int, viewHeight: Int): Pair<Int, Int> {
        // Multiply before the division: x / 1920 * 1920 can come out just under x and lose a pixel.
        val fullX = (x * videoWidth / viewWidth).toInt()
        val fullY = (y * videoHeight / viewHeight).toInt()
        return (fullX - widthMargin / 2).coerceIn(0, contentWidth - 1) to
            (fullY - heightMargin / 2).coerceIn(0, contentHeight - 1)
    }
}
