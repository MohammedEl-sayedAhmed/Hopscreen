package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.Surface
import android.view.View
import androidx.compose.ui.platform.ComposeView
import io.github.mohammedelsayedahmed.hopscreen.aa.AaPage
import io.github.mohammedelsayedahmed.hopscreen.aa.AaServiceDiscovery
import io.github.mohammedelsayedahmed.hopscreen.carui.BarButton
import io.github.mohammedelsayedahmed.hopscreen.carui.HomeDoor
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.PerfStats
import io.github.mohammedelsayedahmed.hopscreen.link.CarScreenInfo
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A car screen with our bar, and with a made-up Android Auto that gets the settings of a real session. Its picture is
 * blocks for a map and a black bar of 80 dp at its left. The empty margins of the video are pink, so that a picture shows
 * any mistake. The picture stands still until [paint] draws it again.
 *
 * Without [session], the buttons of the bar only write into [asked]. With it, they send keys to a [FakePhone].
 */
internal class BarRig(private val bench: Bench, width: Int, height: Int, session: Boolean = false) {
    val rig: CarRig
    val config: AaServiceDiscovery.Config
    private val unit = height / 720f

    @Volatile private var surface: Surface? = null

    /** White squares, at points of Android Auto's area. */
    @Volatile private var marks = emptyList<Pair<Int, Int>>()

    /** A plain colour in place of the map. */
    @Volatile var ground: Int? = null

    /** How many video surfaces the app gave, and how many it took away. */
    @Volatile var surfaces = 0
        private set
    @Volatile var lostSurfaces = 0
        private set

    /** How many pictures a video surface took. */
    @Volatile var painted = 0
        private set

    /** What the bar asked Android Auto for. */
    val asked = CopyOnWriteArrayList<String>()

    init {
        // Before the car screen: it reads the switch once.
        rig = bench.rig(true, width, height)
        CarScreenInfo.update(width, height)
        config = AaServiceDiscovery.configFromSettings(bench.app)
        if (!session) {
            // Nothing would take a key.
            val openPage: (AaPage) -> Boolean = { asked += it.log; true }
            val askAssistant: () -> Unit = { asked += "assistant" }
            HomeDoor::class.java.getDeclaredField("openPage").apply { isAccessible = true }.set(rig.door, openPage)
            HomeDoor::class.java.getDeclaredField("askAssistant").apply { isAccessible = true }.set(rig.door, askAssistant)
        }
    }

    fun openAndroidAuto() = rig.display.showAa(
        config.resolution.width, config.resolution.height, config.widthMargin, config.heightMargin, config.area,
        onSurface = {
            surface = it
            if (it != null) surfaces++ else lostSurfaces++
            paint()
        },
        onTouch = { fingers, finger, action ->
            rig.touches += "$action/$finger " + fingers.joinToString(" ") { (x, y, id) -> "$id:$x,$y" }
        },
    )

    fun startVideo() {
        openAndroidAuto()
        checkNotNull(waitUntil { surface != null }) { "no surface for the video" }
        // The view counts only pictures that are decoded after it was made.
        val before = rig.car.pictures
        paint()
        if (waitUntil(10_000) { rig.car.pictures > before } == null) {
            // Seen once, right after the phone turned. The reason is not known, so a person must see this line.
            bench.say("WARN no new picture at the car in 10 s, with $before pictures before. The video is painted again.")
            rig.car.after(::paint)
        }
        checkNotNull(waitUntil { rig.inFront.androidAuto }) { "the first picture was not seen" }
        rig.car.still()
    }

    /** Draws the picture again. The number of decoded pictures goes up, as in the decoder. */
    @Synchronized
    fun paint(marks: List<Pair<Int, Int>> = this.marks) {
        this.marks = marks
        val target = surface ?: return
        val canvas = target.lockHardwareCanvas()
        draw(canvas)
        target.unlockCanvasAndPost(canvas)
        painted++
        PerfStats.recordAaDecodedAt()
    }

    private fun draw(canvas: Canvas) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun box(colour: Int, left: Float, top: Float, right: Float, bottom: Float) {
            paint.color = colour
            canvas.drawRect(left, top, right, bottom, paint)
        }
        canvas.drawColor(PINK)
        canvas.translate(config.widthMargin / 2f, config.heightMargin / 2f)
        val width = config.touchWidth.toFloat()
        val height = config.touchHeight.toFloat()
        val bar = config.density / 2f
        box(Color.rgb(226, 232, 222), 0f, 0f, width, height)
        box(Color.rgb(168, 206, 226), width * 0.62f, 0f, width, height * 0.3f)
        for (i in 0..5) box(Color.rgb(206, 214, 200), bar + width * 0.16f * i, height * 0.1f, bar + width * (0.16f * i + 0.1f), height * 0.42f)
        for (i in 0..5) box(Color.rgb(214, 208, 196), bar + width * 0.16f * i, height * 0.56f, bar + width * (0.16f * i + 0.1f), height * 0.9f)
        box(Color.rgb(250, 214, 110), 0f, height * 0.47f, width, height * 0.51f)
        // The first and the last pixels of the map: red at the left, green at the right, blue at the top, orange at the bottom.
        box(Color.RED, 0f, 0f, bar + EDGE, height)
        box(Color.GREEN, width - EDGE, 0f, width, height)
        box(Color.BLUE, bar + EDGE, 0f, width - EDGE, EDGE)
        box(Color.rgb(255, 128, 0), bar + EDGE, height - EDGE, width - EDGE, height)
        box(Color.BLACK, 0f, 0f, bar, height)
        ground?.let { box(it, bar, 0f, width, height) }
        for ((x, y) in marks) box(Color.WHITE, x - 2f, y - 2f, x + 3f, y + 3f)
    }

    /** Our bar: the one Compose part with a width of its own. */
    val bar: View?
        get() = rig.window?.layer?.let { layer ->
            (0 until layer.childCount).map(layer::getChildAt).firstOrNull { it is ComposeView && it.layoutParams.width > 0 }
        }

    /** Taps the middle of a button, as the build sheet places it. */
    fun tap(button: BarButton) = rig.tap((MIDDLE_X * unit).toInt(), middle(button))

    /** Opens Home with the button of the bar. */
    fun openHome() {
        tap(BarButton.HOME)
        checkNotNull(waitUntil { rig.homeShows() }) { "Home does not show" }
    }

    fun middle(button: BarButton): Int {
        val top = when (button) {
            BarButton.HOME -> 124
            BarButton.MAPS -> 230
            BarButton.MUSIC -> 336
            BarButton.PHONE -> 442
            BarButton.VOICE -> 608
        }
        return ((top + 46) * unit).toInt()
    }

    companion object {
        const val PINK = 0xFFFF00FF.toInt()
        const val MIDDLE_X = 60

        /** The width of the coloured edges. Android Auto's area can be one pixel larger than what shows. */
        const val EDGE = 6f
    }
}
