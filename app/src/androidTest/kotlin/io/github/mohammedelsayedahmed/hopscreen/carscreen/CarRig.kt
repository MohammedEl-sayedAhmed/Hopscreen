package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.os.SystemClock
import android.view.MotionEvent
import android.view.Surface
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.PerfStats
import io.github.mohammedelsayedahmed.hopscreen.link.TouchPoint
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.video.CarDisplay
import io.github.mohammedelsayedahmed.hopscreen.video.CarPart
import io.github.mohammedelsayedahmed.hopscreen.video.LivingCarScreen
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The app's own [CarDisplay] between a made-up car and a made-up Android Auto. The made-up Android Auto draws 30
 * numbered pictures each second on whatever surface the app gives it. Open one with [Bench.rig].
 */
internal class CarRig(private val bench: Bench, private val on: Boolean, width: Int, height: Int) {
    /** How many video surfaces the app gave, and how many it took away. */
    @Volatile var surfaces = 0
        private set
    @Volatile var lostSurfaces = 0
        private set
    @Volatile private var surface: Surface? = null
    val hasSurface get() = surface != null

    /** Each touch that reached Android Auto, as "action/finger id:x,y ...". */
    val touches = CopyOnWriteArrayList<String>()

    /** How many times the driver asked for Android Auto with the button of the Closed page. */
    @Volatile var openRequests = 0
        private set

    /** The number of the newest video picture. */
    @Volatile var drawn = 0
        private set
    @Volatile var paused = false
    @Volatile private var ended = false

    var car = FakeCar(width, height, bench.carThread)
        private set
    val display: CarDisplay
    private val painter: Thread

    init {
        AppSettings.sharedPreferences(bench.app).edit().putBoolean(AppSettings.KEY_NEW_CAR_SCREEN, on).commit()
        display = CarDisplay(bench.app) { openRequests++ }
        check((display.living != null) == on) { "the switch \"New car screen\" does not work" }
        painter = Thread(::paint, "made-up video").also { it.start() }
        display.attach(car.surface, width, height)
    }

    private fun paint() {
        var next = SystemClock.uptimeMillis()
        while (!ended) {
            next += 33
            SystemClock.sleep((next - SystemClock.uptimeMillis()).coerceAtLeast(0))
            val target = surface
            if (paused || target == null) continue
            // The surface can go away at any moment, as for the real decoder.
            runCatching {
                val canvas = target.lockHardwareCanvas()
                VideoPicture.draw(canvas, drawn + 1)
                target.unlockCanvasAndPost(canvas)
                PerfStats.recordAaDecodedAt()
                drawn++
            }
        }
    }

    /** Gives the display to a new encoder surface, as after a new start of the encoder. The caller closes the old car. */
    fun changeCar(width: Int, height: Int): FakeCar {
        val old = car
        car = FakeCar(width, height, bench.carThread)
        display.attach(car.surface, width, height)
        return old
    }

    /** Starts an Android Auto session and does not wait for its video. */
    fun openAndroidAuto() = display.showAa(
        VideoPicture.VIDEO_WIDTH, VideoPicture.VIDEO_HEIGHT,
        VideoPicture.VIDEO_WIDTH - VideoPicture.WIDTH, VideoPicture.VIDEO_HEIGHT - VideoPicture.HEIGHT,
        onSurface = {
            surface = it
            if (it != null) surfaces++ else lostSurfaces++
        },
        onTouch = { fingers, finger, action ->
            touches += "$action/$finger " + fingers.joinToString(" ") { (x, y, id) -> "$id:$x,$y" }
        },
    )

    fun startVideo() {
        // The car can still show the last picture of the session before, and that is not a start.
        val before = drawn
        openAndroidAuto()
        val ms = checkNotNull(waitUntil { (car.number ?: 0) > before }) { "no video on the car: surfaces=$surfaces drawn=$drawn pictures=${car.pictures}" }
        if (ms > 3000) bench.say("INFO slow start of the video: $ms ms")
    }

    fun waitForVideo(): Long? = waitUntil { car.number != null }

    val window get() = display.living?.window

    /** How many windows this car link made so far. */
    fun windows(): Int = LivingCarScreen::class.java.getDeclaredField("windows").apply { isAccessible = true }.getInt(display.living)

    fun show(part: CarPart) = onMain { display.living!!.show(part) }
    fun hide(part: CarPart) = onMain { display.living!!.hide(part) }
    fun onMain(block: () -> Unit) = bench.program.runOnMainSync(block)

    /** Sends one touch message of the car, with all fingers that are down, and waits until the app has handled it. */
    fun send(action: Int, vararg fingers: TouchPoint) {
        display.touch(action, fingers.toList())
        bench.program.waitForIdleSync()
    }

    fun tap(x: Int, y: Int) {
        send(MotionEvent.ACTION_DOWN, finger(0, x, y))
        send(MotionEvent.ACTION_UP, finger(0, x, y))
    }

    fun end() {
        if (ended) return
        ended = true
        painter.join()
        display.release()
        bench.program.waitForIdleSync()
        SystemClock.sleep(300)
        car.close()
    }
}

internal fun finger(id: Int, x: Int, y: Int) = TouchPoint(id, x.toFloat(), y.toFloat())
