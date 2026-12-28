package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/**
 * The made-up picture that takes the place of Android Auto's video: green, with a red square in each corner and its
 * own number as 14 black or white squares. The number tells which picture the car shows.
 *
 * The video has 1920 x 1080 pixels. Android Auto draws only in the 1760 x 720 in its middle, as on a wide car screen.
 */
internal object VideoPicture {
    const val VIDEO_WIDTH = 1920
    const val VIDEO_HEIGHT = 1080
    const val WIDTH = 1760
    const val HEIGHT = 720
    private const val BITS = 14
    private const val BIT = 60
    private const val BITS_LEFT = 400
    private const val BITS_TOP = 300
    private const val CORNER = 20

    fun draw(canvas: Canvas, number: Int) {
        val paint = Paint()
        canvas.drawColor(Color.rgb(0, 120 + number % 100, 40))
        canvas.translate((VIDEO_WIDTH - WIDTH) / 2f, (VIDEO_HEIGHT - HEIGHT) / 2f)
        paint.color = Color.RED
        for (x in listOf(0, WIDTH - CORNER)) for (y in listOf(0, HEIGHT - CORNER)) {
            canvas.drawRect(x.toFloat(), y.toFloat(), (x + CORNER).toFloat(), (y + CORNER).toFloat(), paint)
        }
        for (bit in 0 until BITS) {
            paint.color = if (number shr bit and 1 == 1) Color.WHITE else Color.BLACK
            val left = (BITS_LEFT + bit * BIT).toFloat()
            canvas.drawRect(left, BITS_TOP.toFloat(), left + BIT, (BITS_TOP + BIT).toFloat(), paint)
        }
    }

    /** The number of the picture, or null when no video shows. [colour] gives the colour at a point of the 1760 x 720. */
    fun number(colour: (x: Int, y: Int) -> Int): Int? {
        val middle = BITS_TOP + BIT / 2
        val ground = colour(300, middle)
        if (Color.green(ground) < 100 || Color.red(ground) > 60) return null
        return (0 until BITS).sumOf { if (Color.red(colour(BITS_LEFT + it * BIT + BIT / 2, middle)) > 128) 1 shl it else 0 }
    }

    /** True when the red squares are in the corners, so the video has the right size and place. */
    fun fits(colour: (x: Int, y: Int) -> Int): Boolean =
        listOf(10, WIDTH - 11).all { x -> listOf(10, HEIGHT - 11).all { y -> colour(x, y).let { Color.red(it) > 200 && Color.green(it) < 80 } } }
}
