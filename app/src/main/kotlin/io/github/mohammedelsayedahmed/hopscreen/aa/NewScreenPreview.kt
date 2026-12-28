package io.github.mohammedelsayedahmed.hopscreen.aa

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.ui.isCarConnected
import io.github.mohammedelsayedahmed.hopscreen.video.CarDisplay
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * Car Preview while the switch "New car screen" is on (#259): the whole picture that a car of [PreviewScreen.CAR] would
 * get. [CarDisplay] draws it as for a car, but on this view and not into the video encoder. The picture keeps its
 * shape, and the rest of the phone's screen is black.
 *
 * Its session lives as long as the surface of the view. A car always comes first: then a text shows, and the preview
 * stays off until its surface comes back, for example when somebody opens it again.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class NewScreenPreview(context: Context) : FrameLayout(context) {
    private val screen = PreviewScreen.CAR
    // Not the activity: the car display ends a moment after it.
    private val app = context.applicationContext
    private val logger = DiagnosticLogger(app, "car-preview")
    private val main = Handler(Looper.getMainLooper())
    private val picture = SurfaceView(context)
    private var bars = Insets.NONE

    /** The start guide, Home, the bar and Android Auto. Null while a car has Android Auto, and without a surface. */
    @Volatile private var link: Link? = null
    private var carText: TextView? = null

    /** Any thread. A car link says that it is there before it opens Android Auto, so the session is gone by then. */
    private val onCar = { car: ConnectionSnapshot ->
        if (car.phase.isCarConnected()) link?.let { leaveToCar(it) }
    }

    init {
        setBackgroundColor(Color.BLACK)
        keepScreenOn = true
        // Takes each finger that goes down beside the picture. Without it, Android gives such a finger to the picture
        // when another finger is on that already.
        addView(View(context).apply { setOnTouchListener { _, _ -> true } }, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        picture.holder.setFixedSize(screen.width, screen.height)
        picture.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = open(holder.surface)
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) = close()
        })
        picture.setOnTouchListener { view, event -> link?.touch(view, event); true }
        addView(picture, LayoutParams(1, 1))
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            // The camera hole stays free too: turned to the left, it would lie on the bar's middle button.
            bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            place(width, height)
            WindowInsetsCompat.CONSUMED
        }
        addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ -> place(r - l, b - t) }
    }

    @SuppressLint("RtlHardcoded") // The place is in pixels of the phone, the same in every language.
    private fun place(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val box = screen.placeIn(bars.left, bars.top, width - bars.right, height - bars.bottom)
        val old = picture.layoutParams as LayoutParams
        if (old.width == box.width && old.height == box.height && old.leftMargin == box.left && old.topMargin == box.top) return
        val new = LayoutParams(box.width, box.height, Gravity.LEFT or Gravity.TOP).apply { leftMargin = box.left; topMargin = box.top }
        // Not during the layout that is running now, or Android drops the request.
        picture.post { picture.layoutParams = new }
    }

    private fun open(surface: Surface) {
        carText?.let(::removeView)
        // Before anything of the preview starts: a car display of its own changes the day or night look of the car's.
        if (carHasAndroidAuto()) return showCarText()
        val new = Link(surface)
        link = new
        ConnectionStateHolder.addListener(onCar)
        new.begin()
    }

    private fun close() {
        ConnectionStateHolder.removeListener(onCar)
        link?.end()
        link = null
    }

    private fun leaveToCar(link: Link) {
        link.end()
        main.post {
            // The page can be closed, or opened again, by now.
            if (this.link !== link) return@post
            close()
            showCarText()
        }
    }

    private fun showCarText() {
        logger.log("a car has Android Auto -- the preview stays off")
        carText = TextView(context).apply {
            setText(R.string.preview_car_connected)
            setBackgroundColor(Color.BLACK)
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }.also { addView(it, LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
    }

    private fun carHasAndroidAuto() =
        PreviewFlow.carHasAndroidAuto(ConnectionStateHolder.snapshot, sessionRuns = AaSessionProbe.active != null)

    /** What a car link is for a car: the display, the session and the way between them. */
    private inner class Link(private val surface: Surface) : PreviewFlow.Stage {
        private val taps = Semaphore(0)
        private val display = CarDisplay(app, onOpenAa = { taps.release() })
        /** The session starts under this lock, so none can start after [end]. */
        private val lock = Any()
        private var ended = false
        private var probe: AaSessionProbe? = null
        @Volatile private var decoder: AaVideoDecoder? = null
        private val thread = Thread({
            try {
                PreviewFlow(this).run()
                leaveToCar(this)
            } catch (_: InterruptedException) {
                // The preview closed.
            }
        }, "car-preview")

        fun begin() = synchronized(lock) {
            // A car can connect just before this, and [end] was the call for it.
            if (ended) return
            display.attach(surface, screen.width, screen.height)
            thread.start()
        }

        /** Ends the session and the display. Any thread, and more than once. */
        fun end() {
            synchronized(lock) {
                if (ended) return
                ended = true
                probe?.stop()
            }
            thread.interrupt()
            main.post(::stopDecoder)
            display.release()
        }

        fun touch(view: View, event: MotionEvent) {
            if (view.width <= 0 || view.height <= 0) return
            display.touch(event.action, List(event.pointerCount) {
                screen.finger(event.getPointerId(it), event.getX(it), event.getY(it), view.width, view.height)
            })
        }

        override fun now() = SystemClock.elapsedRealtime()
        override fun pause(ms: Long) = taps.tryAcquire(ms, TimeUnit.MILLISECONDS)
        override fun serverRuns() = AndroidAutoServer.isRunning()

        override fun show(screen: CarScreen) {
            logger.log("page ${screen.name}")
            // A second tap on the page before must not count for this one.
            taps.drainPermits()
            display.showStatus(screen)
        }

        override fun start(): PreviewFlow.Session? {
            val newScreen = display.living != null
            val session = synchronized(lock) {
                if (ended || carHasAndroidAuto()) return null
                Running(AaSessionProbe(app, AaSessionProbe.Config(preview = true, newScreen = newScreen, previewScreen = screen)))
                    .also { probe = it.probe; it.probe.start() }
            }
            val config = AaServiceDiscovery.configFromSettings(app, preview = true, newScreen = newScreen, previewScreen = screen, size = session.probe.size)
            logger.log("Android Auto config: ${AaServiceDiscovery.settingsLine(app, config, screen.width, screen.height, session.probe.size)}")
            show(session.probe, config)
            return session
        }

        private fun show(probe: AaSessionProbe, config: AaServiceDiscovery.Config) {
            probe.onExit = display::openHome
            display.showAa(
                config.resolution.width, config.resolution.height, config.widthMargin, config.heightMargin, config.area,
                onSurface = { surface ->
                    stopDecoder()
                    if (surface != null) {
                        decoder = AaVideoDecoder(config.resolution.width, config.resolution.height).also { it.start(surface) }
                        probe.attachVideoSink { ts, nal -> decoder?.feed(ts, nal) }
                    }
                },
                onTouch = probe::sendTouch,
            )
        }

        /** Main thread, as each start of a decoder. */
        private fun stopDecoder() {
            decoder?.stop()
            decoder = null
        }
    }

    private class Running(val probe: AaSessionProbe) : PreviewFlow.Session {
        @Volatile override var gaveUp: Boolean? = null
        init {
            probe.onGaveUp = { silent -> gaveUp = silent }
        }
        override val ended get() = AaSessionProbe.active !== probe
        override val connected get() = probe.isConnectionActive
        override val hadVideo get() = probe.hasReceivedVideo
        override val quietMs get() = System.currentTimeMillis() - probe.lastVideoFrameAt
        override fun stop() = probe.stop()
    }
}
