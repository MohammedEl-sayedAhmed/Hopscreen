package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.SystemClock
import android.view.Surface
import io.github.mohammedelsayedahmed.hopscreen.video.AaPictureGeometry
import java.util.concurrent.CopyOnWriteArrayList

/** The car's side: it takes every picture that the app draws, as the encoder does, and reads what the picture shows. */
internal class FakeCar(val width: Int, val height: Int, thread: Handler) {
    /** One picture at the car: the number of its video picture, and if [TestParts.home] covers the video. */
    class Seen(val number: Int?, val home: Boolean)

    private val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 4)
    private val scale = AaPictureGeometry(
        VideoPicture.VIDEO_WIDTH, VideoPicture.VIDEO_HEIGHT,
        VideoPicture.VIDEO_WIDTH - VideoPicture.WIDTH, VideoPicture.VIDEO_HEIGHT - VideoPicture.HEIGHT,
    ).scale(width, height, false)
    private var last: Image? = null
    private var closed = false

    /** Runs for each picture that comes. [watched] counts the pictures for which it was true. */
    @Volatile var watch: (() -> Boolean)? = null
    @Volatile var watched = 0
        private set

    val surface: Surface get() = reader.surface
    val seen = CopyOnWriteArrayList<Seen>()
    val pictures: Int get() = seen.size

    /** The number of the video picture that shows now, or null when none shows. */
    val number: Int? get() = seen.lastOrNull()?.number
    val showsHome: Boolean get() = seen.lastOrNull()?.home == true

    init {
        reader.setOnImageAvailableListener({ take() }, thread)
    }

    private fun take() {
        synchronized(this) {
            if (closed) return
            val image = reader.acquireNextImage() ?: return
            last?.close()
            last = image
            val home = pixel(width / 2, height / 2 + 50) == TestParts.HOME_COLOUR
            if (watch?.invoke() == true) watched++
            seen += Seen(if (home) null else VideoPicture.number(::content), home)
        }
    }

    private fun pixel(x: Int, y: Int): Int {
        val plane = last!!.planes[0]
        val at = y * plane.rowStride + x * plane.pixelStride
        fun part(i: Int) = plane.buffer.get(at + i).toInt() and 255
        return Color.rgb(part(0), part(1), part(2))
    }

    /** The colour at a point of the picture that shows now. */
    fun colour(x: Int, y: Int): Int = synchronized(this) { if (last == null) Color.TRANSPARENT else pixel(x.coerceIn(0, width - 1), y.coerceIn(0, height - 1)) }

    /** The colour at a point of Android Auto's 1760 x 720, wherever that is on this screen. */
    private fun content(x: Int, y: Int) = pixel(
        (width / 2f + (x - VideoPicture.WIDTH / 2) * scale).toInt().coerceIn(0, width - 1),
        (height / 2f + (y - VideoPicture.HEIGHT / 2) * scale).toInt().coerceIn(0, height - 1),
    )

    fun videoFits(): Boolean = synchronized(this) { last != null && VideoPicture.fits(::content) }

    /** The picture that shows now. */
    fun bitmap(): Bitmap = synchronized(this) {
        val plane = checkNotNull(last) { "the car got no picture" }.planes[0]
        plane.buffer.rewind()
        val full = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, height, Bitmap.Config.ARGB_8888)
        full.copyPixelsFromBuffer(plane.buffer)
        plane.buffer.rewind()
        Bitmap.createBitmap(full, 0, 0, width, height)
    }

    /** The picture that stays: no new one comes for [quietMs]. */
    fun still(quietMs: Long = 1200): Bitmap {
        checkNotNull(waitUntil { pictures > 0 }) { "the car got no picture" }
        val stopped = waitUntil(30_000) {
            val before = pictures
            SystemClock.sleep(quietMs)
            pictures == before
        }
        checkNotNull(stopped) { "the picture did not stand still" }
        return bitmap()
    }

    /** The picture that stays after [change]. */
    fun after(change: () -> Unit): Bitmap {
        val before = pictures
        change()
        checkNotNull(waitUntil { pictures > before }) { "the change gave no new picture" }
        return still()
    }

    fun close() {
        synchronized(this) {
            closed = true
            reader.close()
        }
    }
}
