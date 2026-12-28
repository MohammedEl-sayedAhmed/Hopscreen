package io.github.mohammedelsayedahmed.hopscreen.video

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import android.view.MotionEvent
import android.view.Surface
import android.view.WindowManager

/**
 * Owns what the car sees. One private virtual display (never seen by DeX)
 * renders into the encoder's surface and shows Android Auto or a status screen.
 * All work happens on the main thread.
 */
class CarDisplay(
    private val context: Context,
    private val onOpenAa: () -> Unit,
) {
    enum class Mode { STATUS, AA }

    private val main = Handler(Looper.getMainLooper())
    private val logger = DiagnosticLogger(context, "car-display")
    private var carDisplay: VirtualDisplay? = null
    private var presentation: Presentation? = null
    @Volatile var mode = Mode.STATUS
        private set
    /** Last status screen shown; stays put while Android Auto is on screen. */
    @Volatile var screen = CarScreen.STARTING
        private set
    private var touchDownAt = 0L

    /** The new car screen (#241), or null while its switch is off. Read once, so a car link keeps one way to its end. */
    internal val living = if (AppSettings.newCarScreen(context)) LivingCarScreen(context, logger, onOpenAa, ::showCurrent) else null

    /** Point the car display at a (new) encoder surface of [w]x[h]. */
    fun attach(surface: Surface, w: Int, h: Int) = main.post {
        val dpi = densityDpi(w, h)
        val existing = carDisplay
        if (existing == null) {
            val dm = context.getSystemService(DisplayManager::class.java)
            carDisplay = dm.createVirtualDisplay("Hopscreen", w, h, dpi, surface, 0)
            if (carDisplay == null) logger.log("createVirtualDisplay returned null -- the car gets no picture")
        } else {
            existing.resize(w, h, dpi)
            existing.surface = surface
        }
        // The size or the density can be new, so a page from before does not stay.
        presentation?.dismiss()
        showCurrent()
    }

    fun showStatus(screen: CarScreen) = main.post {
        this.screen = screen
        mode = Mode.STATUS
        showCurrent()
    }

    /**
     * Shows a live Android Auto session at [videoWidth]x[videoHeight] (the
     * resolution actually negotiated with the phone -- see
     * AaServiceDiscovery.configFromSettings()). [area] is for the new car
     * screen only. [onSurface]/[onTouch] wire
     * the decoder and touch forwarding; the caller (CarSession) owns the
     * actual AaSessionProbe/AaVideoDecoder/AaAudioPlayer.
     */
    fun showAa(
        videoWidth: Int,
        videoHeight: Int,
        widthMargin: Int = 0,
        heightMargin: Int = 0,
        area: AaArea? = null,
        onSurface: (Surface?) -> Unit,
        onTouch: (pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) -> Unit,
    ) = main.post {
        aaVideoSize = videoWidth to videoHeight
        aaMargin = widthMargin to heightMargin
        aaOnSurface = onSurface
        aaOnTouch = onTouch
        living?.video = AaVideo(videoWidth, videoHeight, widthMargin, heightMargin, area, onSurface, onTouch)
        mode = Mode.AA
        showCurrent()
    }

    /**
     * The driver tapped Android Auto's exit icon. Opens Home over Android Auto, which goes on below it. Returns false
     * when there is no Home: the switch is off, or the screen has a size without a layout. Any thread.
     */
    fun openHome(): Boolean {
        val living = living?.takeIf { it.hasHome && mode == Mode.AA } ?: return false
        main.post { living.openHome() }
        return true
    }

    private var aaVideoSize: Pair<Int, Int>? = null
    private var aaMargin: Pair<Int, Int> = 0 to 0
    private var aaOnSurface: ((Surface?) -> Unit)? = null
    private var aaOnTouch: ((pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) -> Unit)? = null

    private fun showCurrent() {
        val display = carDisplay?.display ?: return
        living?.let { it.show(display, mode, screen); return }
        val page = presentation as? CarStatusPresentation
        if (mode == Mode.STATUS && page != null && page.isShowing && page.languages == context.resources.configuration.locales) {
            page.change(screen)
            return
        }
        presentation?.dismiss()
        presentation = try {
            when {
                mode == Mode.AA && aaVideoSize != null -> aaPresentation(display)
                else -> {
                    mode = Mode.STATUS
                    CarStatusPresentation(context, display, screen, onOpenAa)
                }
            }.also { it.show() }
        } catch (e: WindowManager.InvalidDisplayException) {
            logger.log("presentation failed: $e")
            null
        }
    }

    private fun aaPresentation(display: Display): Presentation {
        val (w, h) = aaVideoSize!!
        val (wm, hm) = aaMargin
        return AaCarPresentation(
            context, display, w, h, wm, hm,
            onSurface = { s -> aaOnSurface?.invoke(s) },
            onTouch = { pointers, actionIndex, action -> aaOnTouch?.invoke(pointers, actionIndex, action) },
        )
    }

    /** Car touch in car-display pixels, delivered to whatever is on screen. */
    /** Sends one car touch, with every finger that is down, into the car screen's views. */
    fun touch(action: Int, points: List<io.github.mohammedelsayedahmed.hopscreen.link.TouchPoint>) = main.post {
        living?.let { it.touch(action, points); return@post }
        val view = presentation?.window?.decorView ?: return@post
        if (points.isEmpty()) return@post
        val now = SystemClock.uptimeMillis()
        if (action and MotionEvent.ACTION_MASK == MotionEvent.ACTION_DOWN) touchDownAt = now
        val props = Array(points.size) { i ->
            MotionEvent.PointerProperties().apply {
                id = points[i].id
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(points.size) { i ->
            MotionEvent.PointerCoords().apply { x = points[i].x; y = points[i].y; pressure = 1f; size = 1f }
        }
        // QdTouch.parse already drops events Android would refuse; this keeps one bad car message
        // from crashing the app on the main thread if something still gets through.
        val ev = try {
            MotionEvent.obtain(
                touchDownAt, now, action, points.size, props, coords,
                0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
        } catch (e: IllegalArgumentException) {
            logger.log("touch dropped: action=$action fingers=${points.size} $e")
            return@post
        }
        try {
            view.dispatchTouchEvent(ev)
        } finally {
            ev.recycle()
        }
    }

    /** Draws the current screen again, so a still picture still gives the encoder a fresh frame. */
    fun redraw() = main.post {
        presentation?.window?.decorView?.invalidate()
        living?.redraw()
    }

    fun release() = main.post {
        living?.release()
        presentation?.dismiss()
        presentation = null
        carDisplay?.release()
        carDisplay = null
    }

    companion object {
        /** The density of a car screen of [w] x [h] px. The short side is then about 541 dp on almost every car screen. */
        fun densityDpi(w: Int, h: Int): Int = (minOf(w, h) / 720f * 213).toInt().coerceIn(120, 320)
    }
}
