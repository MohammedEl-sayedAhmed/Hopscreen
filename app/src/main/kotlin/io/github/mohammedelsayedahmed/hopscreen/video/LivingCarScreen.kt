package io.github.mohammedelsayedahmed.hopscreen.video

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import android.os.SystemClock
import android.view.Display
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarData
import io.github.mohammedelsayedahmed.hopscreen.aa.AaSessionProbe
import io.github.mohammedelsayedahmed.hopscreen.aa.CarCall
import io.github.mohammedelsayedahmed.hopscreen.carui.BarButton
import io.github.mohammedelsayedahmed.hopscreen.carui.CallButtons
import io.github.mohammedelsayedahmed.hopscreen.carui.CallLook
import io.github.mohammedelsayedahmed.hopscreen.carui.CarBar
import io.github.mohammedelsayedahmed.hopscreen.carui.CarCalls
import io.github.mohammedelsayedahmed.hopscreen.carui.CarHome
import io.github.mohammedelsayedahmed.hopscreen.carui.CarStrip
import io.github.mohammedelsayedahmed.hopscreen.carui.CarUnits
import io.github.mohammedelsayedahmed.hopscreen.carui.HomeDoor
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.drive.Drive
import io.github.mohammedelsayedahmed.hopscreen.link.TouchPoint
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * What [CarDisplay] shows while the switch "New car screen" is on (#241, AgDR-0028): one [CarWindow] that stays for the
 * whole car link. A page change only adds, shows or hides something in it, so Android Auto's video keeps its surface.
 * All work happens on the main thread. [onStale] asks the owner to call [show] again.
 *
 * Home (#250) takes the place of today's page where it has a layout. While Android Auto runs, it waits hidden. The bar
 * (#253) stands above both, unless the driver wants Android Auto's own bar. A running call (#257) shows on Home, on the
 * bar, and as a strip over Android Auto. Settings (#263) is a page in the place of Home.
 */
internal class LivingCarScreen(
    private val context: Context,
    private val logger: DiagnosticLogger,
    private val onOpenAa: () -> Unit,
    private val onStale: () -> Unit,
) {
    /** Android Auto's current session. A new object is a new session, and it gets a new surface. */
    var video: AaVideo? = null

    /** Null before the first picture, and when Android refused the window. */
    var window: CarWindow? = null
        private set
    private var windows = 0
    private val router = CarTouchRouter()
    private val downAt = mutableMapOf<CarTouchRouter.Target, Long>()

    /** A view in the window, with the phone's languages when it was made. Its texts stay in that language. */
    private class Made<V : View>(val view: V, val languages: LocaleList)

    private var page: Made<CarStatusView>? = null
    private var pageScreen: CarScreen? = null

    /** The parts that were shown, in their order from the bottom up, and whether each one shows now. */
    private val parts = LinkedHashMap<CarPart, Boolean>()
    private val partViews = mutableMapOf<CarPart, Made<View>>()

    /** The ground around Android Auto's picture (#253). It shows only beside our own bar. */
    private val frame = CarPart { viewContext -> window!!.shape.let { CarFrameView(viewContext, it.width, it.height) } }

    private val calls = CarCalls(CallButtons(AaSessionProbe::sendCallKey, log = { logger.log("new car screen: $it") }))

    /** Asks for the calls while a window shows. Asking is what makes the app read them (#242). */
    private var callWatch: Job? = null

    private val home = CarHome(context, calls, onOpenAa, onAllApps = ::closeHome, onSettings = ::openSettings, onDrawn = ::homeDrawn)
    private val bar = CarBar(::press)
    private val strip = CarStrip(calls)
    private val door = HomeDoor(
        openPage = { AaSessionProbe.openPage(context, it) },
        // The end of the wheel's path (#141).
        askAssistant = { AaSessionProbe.requestAssistant(context, "car bar") },
        log = { logger.log("new car screen: $it") },
    )

    /** The view that already drew the look that Home has over Android Auto. */
    private var drawnHome: View? = null

    /** True when the window has a size that Home has a layout for. Any thread. */
    @Volatile var hasHome = false
        private set

    /** Brings the window to this page. It makes a new window only when the old one cannot stay. */
    fun show(display: Display, mode: CarDisplay.Mode, screen: CarScreen) {
        val shape = CarWindowShape.of(display)
        val old = window
        if (old != null && old.shape.canStay(old.isShowing, shape)) {
            fill(old, mode, screen)
            return
        }
        release()
        try {
            // Only the window of now may ask. One that Android refused still hears of each change.
            val new = CarWindow(context, display, shape) { if (it === window) onStale() }
            new.create()
            window = new
            callWatch = CoroutineScope(Dispatchers.Main.immediate).launch { AaCarData.shared.calls.collect(::callsChanged) }
            fill(new, mode, screen)
            new.show()
            logger.log("new car screen: window ${++windows} for ${shape.width}x${shape.height} dpi=${shape.dpi}")
            // A second new size while this window was made: nobody listened to the display then.
            if (CarWindowShape.of(display) != shape) onStale()
        } catch (e: WindowManager.InvalidDisplayException) {
            logger.log("presentation failed: $e")
            release()
        }
    }

    private fun fill(window: CarWindow, mode: CarDisplay.Mode, screen: CarScreen) {
        val session = video.takeIf { mode == CarDisplay.Mode.AA }
        val units = CarUnits(window.shape.width, window.shape.height)
        hasHome = units.designed
        // Only Home shows the speed and the trip, so a screen without it reads no GPS (#261).
        Drive.of(context).homeOnScreen(hasHome)
        if (hasHome) {
            home.units = units
            home.guide = if (session == null) screen else null
            if (session == null) door.withoutAndroidAuto(screen) else door.withAndroidAuto(session)
            val ownBar = if (session != null) session.area == null else AppSettings.aaOwnBar(context)
            door.hasBar = !ownBar
            home.settingsCard = !ownBar
            // The first parts, so that every other one stands above them. Home covers the frame.
            viewOf(frame, window).visibility = if (session?.area != null) View.VISIBLE else View.GONE
            bar.units = units
            // Before the strip is placed: a call that runs through a new size gets its view at once.
            strip.units = units
            placeHome(window)
            viewOf(bar.part, window).visibility = if (ownBar) View.GONE else View.VISIBLE
        } else {
            door.noLayout()
            placeCall(window)
        }
        for ((part, visible) in parts) viewOf(part, window).visibility = if (visible) View.VISIBLE else View.GONE
        if (mode == CarDisplay.Mode.AA) {
            val video = video ?: return
            if (window.videoView?.video !== video) {
                window.videoView = AaVideoView(viewContext(window), video, logger).apply { onPicture = { pictureShows(video) } }
            }
            removePage(window)
        } else {
            if (hasHome) removePage(window) else showPage(window, screen)
            window.videoView = null
        }
    }

    private fun removePage(window: CarWindow) {
        page?.let { window.layer.removeView(it.view) }
        page = null
    }

    /** Home or Settings, the bar and the call strip as the door says. */
    private fun placeHome(window: CarWindow) {
        val view = viewOf(home.part, window)
        val open = door.open
        home.settings = door.settings
        // Android Auto comes to the front. Home still draws once, see-through, because the first drawing is slow and the
        // driver must not wait for it later. Then [homeDrawn] hides it.
        view.alpha = if (open || view === drawnHome) 1f else 0f
        view.visibility = if (open || view !== drawnHome) View.VISIBLE else View.GONE
        placeCall(window)
    }

    /** The call on the bar, and the strip over Android Auto. The strip gets its view with the first call that it shows. */
    private fun placeCall(window: CarWindow) {
        bar.look = door.bar
        val call = door.strip.takeIf { hasHome }
        strip.call = call
        if (call != null) viewOf(strip.part, window).visibility = View.VISIBLE else partViews[strip.part]?.view?.visibility = View.GONE
    }

    /** A call came, changed or ended. The page in front stays as it is. */
    private fun callsChanged(now: List<CarCall>) {
        val look = CallLook.of(now)
        calls.show(look)
        door.calls = look
        window?.let(::placeCall)
    }

    private fun homeDrawn(view: View) {
        if (view === drawnHome || view !== partViews[home.part]?.view) return
        drawnHome = view
        // Not during the drawing that runs now.
        view.post { window?.let(::placeHome) }
    }

    private fun pictureShows(video: AaVideo) {
        door.pictureShows(video)
        window?.let(::placeCall)
    }

    /** A tap on our bar. */
    private fun press(button: BarButton) {
        door.press(button)
        window?.takeIf { hasHome }?.let(::placeHome)
    }

    /** The driver tapped Android Auto's exit icon. The video keeps its surface and goes on below Home. */
    fun openHome() {
        val window = window?.takeIf { hasHome } ?: return
        door.exitIcon()
        placeHome(window)
    }

    /** All apps: Android Auto is in front again. */
    private fun closeHome() {
        door.allApps()
        window?.let(::placeHome)
    }

    /** The Settings card on Home. */
    private fun openSettings() {
        door.openSettings()
        window?.let(::placeHome)
    }

    private fun showPage(window: CarWindow, screen: CarScreen) {
        val old = page
        if (old != null && old.languages == languages()) {
            if (screen != pageScreen) old.view.show(screen)
            pageScreen = screen
            return
        }
        followDirection(window)
        val new = Made(CarStatusView(viewContext(window), screen, onOpenAa), languages())
        // Below the parts, as Android Auto's video is.
        window.layer.addView(new.view, 0)
        old?.let { window.layer.removeView(it.view) }
        page = new
        pageScreen = screen
    }

    /** Shows [part]. A new part comes above the others, and one that comes back keeps its place. Android Auto's video goes on below. */
    fun show(part: CarPart) {
        parts[part] = true
        window?.let { viewOf(part, it).visibility = View.VISIBLE }
    }

    /**
     * Hides [part]. It keeps its view, so the next [show] is fast. GONE and never INVISIBLE: Android cuts our window
     * out over the video, and it works out that hole again only in a layout. After INVISIBLE, the part would come back
     * behind the video.
     */
    fun hide(part: CarPart) {
        if (part in parts) parts[part] = false
        partViews[part]?.view?.visibility = View.GONE
    }

    private fun viewOf(part: CarPart, window: CarWindow): View {
        val old = partViews[part]
        if (old != null && old.languages == languages()) return old.view
        followDirection(window)
        val new = part.make(viewContext(window))
        val at = old?.let { window.layer.indexOfChild(it.view) } ?: -1
        window.layer.addView(new, at)
        old?.let { window.layer.removeView(it.view) }
        partViews[part] = Made(new, languages())
        return new
    }

    /** Arabic mirrors the layer, and Compose reads the direction from it. */
    private fun followDirection(window: CarWindow) {
        window.layer.layoutDirection = context.resources.configuration.layoutDirection
    }

    private fun languages(): LocaleList = context.resources.configuration.locales

    /**
     * The context for a view in the window. The window's own one is not always right: from Android 12 on, it has the
     * phone's language, also when the driver chose another one for this app only. On Android 10 and 11, it can have the
     * size and the density from before a new size.
     */
    private fun viewContext(window: CarWindow): Context {
        val resources = window.context.resources
        val shape = window.shape
        if (resources.configuration.locales == languages() && CarWindowShape.of(resources.displayMetrics) == shape) return window.context
        return window.context.createConfigurationContext(Configuration().apply {
            setLocales(languages())
            densityDpi = shape.dpi
            screenWidthDp = shape.widthDp
            screenHeightDp = shape.heightDp
            smallestScreenWidthDp = minOf(shape.widthDp, shape.heightDp)
            orientation = if (shape.width > shape.height) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        })
    }

    /** Sends one car touch, in car-display pixels, to the layer and to the video, each with its own fingers. */
    fun touch(action: Int, points: List<TouchPoint>) {
        val window = window ?: return
        for (part in router.route(action, points.map(window.shape::inside)) { window.layer.covers(it.x, it.y) }) {
            val view = if (part.target == CarTouchRouter.Target.LAYER) window.layer else window.videoView
            val now = SystemClock.uptimeMillis()
            if (part.action == MotionEvent.ACTION_DOWN) downAt[part.target] = now
            val event = motionEvent(part, downAt[part.target] ?: now, now) ?: continue
            try {
                view?.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
    }

    private fun motionEvent(touch: CarTouchRouter.Routed, downAt: Long, now: Long): MotionEvent? {
        val fingers = touch.points
        val props = Array(fingers.size) { i ->
            MotionEvent.PointerProperties().apply { id = fingers[i].id; toolType = MotionEvent.TOOL_TYPE_FINGER }
        }
        val coords = Array(fingers.size) { i ->
            MotionEvent.PointerCoords().apply { x = fingers[i].x; y = fingers[i].y; pressure = 1f; size = 1f }
        }
        return try {
            MotionEvent.obtain(downAt, now, touch.action, fingers.size, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        } catch (e: IllegalArgumentException) {
            // One bad car message must not close the app.
            logger.log("touch dropped: action=${touch.action} fingers=${fingers.size} $e")
            null
        }
    }

    /** Draws the window again, so a still picture still gives the encoder a fresh frame. */
    fun redraw() {
        window?.window?.decorView?.invalidate()
    }

    fun release() {
        callWatch?.cancel()
        callWatch = null
        window?.dismiss()
        window = null
        page = null
        partViews.clear()
        drawnHome = null
        hasHome = false
        router.forget()
    }
}
