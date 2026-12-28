package io.github.mohammedelsayedahmed.hopscreen.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.aa.AaTouchAction
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.PerfStats
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings

/** The video of one Android Auto session: its size, the margins that Android Auto leaves black, and where its surface and its touches go. */
internal class AaVideo(
    val width: Int,
    val height: Int,
    val widthMargin: Int,
    val heightMargin: Int,
    /** Where the picture stands beside our own bar (#253), or null when it has the whole screen. */
    val area: AaArea?,
    val onSurface: (Surface?) -> Unit,
    val onTouch: (pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) -> Unit,
)

/**
 * Android Auto's picture on the new car screen (#241), with the same look and the same touch as
 * [AaCarPresentation], but as a view, so that one window can hold it below our own layer.
 *
 * Never hide it: a hidden SurfaceView loses its surface, and the decoder then waits for a key frame.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class AaVideoView(context: Context, val video: AaVideo, private val logger: DiagnosticLogger) : FrameLayout(context) {
    private val picture = AaPictureGeometry(video.width, video.height, video.widthMargin, video.heightMargin)

    // A SurfaceView, not a TextureView (#41): it hands every frame to the compositor, and a TextureView keeps only the newest.
    private val surfaceView = SurfaceView(context)

    // The handshake can take a while; say so until the first frame lands instead of showing black.
    private val starting = TextView(context).apply {
        setText(R.string.car_starting)
        textSize = 24f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
    }

    /** Everything of ours over the picture. Beside our own bar, it is as large as the part of the picture that shows. */
    private val front = FrameLayout(context)

    /** Runs when the first picture of this session shows. */
    var onPicture: (() -> Unit)? = null

    private var decodedBefore = 0L

    // A SurfaceView has no per-frame callback. Hide the text when the first new frame is decoded.
    private val watchFirstFrame = object : Runnable {
        override fun run() {
            if (PerfStats.aaDecodedTotal() > decodedBefore) {
                starting.visibility = View.GONE
                onPicture?.invoke()
            } else {
                postDelayed(this, 100)
            }
        }
    }
    private var lastMoveAt = 0L
    private val fingers = AaOpenFingers()

    init {
        setBackgroundColor(Color.BLACK)
        surfaceView.holder.setFixedSize(video.width, video.height)
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                logger.log("new car screen: video surface created")
                video.onSurface(holder.surface)
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                logger.log("new car screen: video surface lost")
                video.onSurface(null)
            }
        })
        surfaceView.setOnTouchListener { v, ev -> onVideoTouch(v, ev); true }
        addView(surfaceView, LayoutParams(0, 0, Gravity.CENTER))
        addView(front)
        front.addView(starting)
        AaTestButtonsView.attach(context, front, surfaceView)
        PerfStats.attachHud(context, front)
        addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ -> fitVideo(r - l, b - t) }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Read only now: the view of the session before has left, so none of its frames can count as the first one.
        decodedBefore = PerfStats.aaDecodedTotal()
        watchFirstFrame.run()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(watchFirstFrame)
        super.onDetachedFromWindow()
    }

    /**
     * Scales the video so that the part with content fills the screen. The black margins hang over the edges and are cut
     * off. Beside our own bar, the area says where the video goes, and [CarFrameView] covers what must not show.
     */
    private fun fitVideo(screenWidth: Int, screenHeight: Int) {
        if (screenWidth <= 0 || screenHeight <= 0) return
        if (video.area != null) {
            place(surfaceView, video.area.videoOn(screenWidth, screenHeight))
            place(front, AaArea.visibleOn(screenWidth, screenHeight))
            return
        }
        val fill = AppSettings.aaFillMode(context) == AppSettings.AaFillMode.FILL
        val (w, h) = picture.viewSize(screenWidth, screenHeight, fill)
        val place = surfaceView.layoutParams
        if (place.width == w && place.height == h) return
        place.width = w
        place.height = h
        // Not during the layout that is running now, or Android drops the request.
        surfaceView.post { surfaceView.layoutParams = place }
    }

    @SuppressLint("RtlHardcoded") // Our bar, and Android Auto's own one below it, are at the left in every language.
    private fun place(view: View, box: PixelBox) {
        val old = view.layoutParams as LayoutParams
        if (old.width == box.width && old.height == box.height && old.leftMargin == box.left && old.topMargin == box.top) return
        val new = LayoutParams(box.width, box.height, Gravity.LEFT or Gravity.TOP).apply { leftMargin = box.left; topMargin = box.top }
        // Not during the layout that is running now, or Android drops the request.
        view.post { view.layoutParams = new }
    }

    /** Every finger that is down goes in one message, in pixels of the content region: without this, a touch lands half a margin off. */
    private fun onVideoTouch(view: View, ev: MotionEvent) {
        if (ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            fingers.liftAll().forEach(::send)
            return
        }
        val action = AaTouchAction.of(ev.actionMasked) ?: return
        if (action == AaTouchAction.MOVED) {
            val now = SystemClock.uptimeMillis()
            if (now - lastMoveAt < MOVE_GAP_MS) return
            lastMoveAt = now
        }
        val pointers = (0 until ev.pointerCount).map { i ->
            val (x, y) = picture.contentPixel(ev.getX(i), ev.getY(i), view.width, view.height)
            Triple(x, y, ev.getPointerId(i))
        }
        send(AaTouch(pointers, ev.actionIndex, action).also(fingers::sent))
    }

    private fun send(touch: AaTouch) {
        if (touch.action != AaTouchAction.MOVED) {
            logger.log("video touch ${AaTouchAction.name(touch.action)} index=${touch.actionIndex} on ${surfaceView.width}x${surfaceView.height} -> " +
                touch.pointers.joinToString(" ") { (x, y, id) -> "id=$id x=$x y=$y" })
        }
        video.onTouch(touch.pointers, touch.actionIndex, touch.action)
    }

    private companion object {
        /** At most one move in this time. */
        const val MOVE_GAP_MS = 30
    }
}
