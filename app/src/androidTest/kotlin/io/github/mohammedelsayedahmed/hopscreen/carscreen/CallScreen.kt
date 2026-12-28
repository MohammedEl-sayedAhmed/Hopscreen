package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarData
import io.github.mohammedelsayedahmed.hopscreen.aa.AaProtobuf
import io.github.mohammedelsayedahmed.hopscreen.aa.AaServiceDiscovery
import io.github.mohammedelsayedahmed.hopscreen.aa.AaStatusLog
import io.github.mohammedelsayedahmed.hopscreen.aa.KeyResult
import io.github.mohammedelsayedahmed.hopscreen.carui.CallButton
import io.github.mohammedelsayedahmed.hopscreen.carui.CallButtons
import io.github.mohammedelsayedahmed.hopscreen.carui.CarCalls
import io.github.mohammedelsayedahmed.hopscreen.carui.stripPlace
import io.github.mohammedelsayedahmed.hopscreen.video.LivingCarScreen
import java.util.concurrent.CopyOnWriteArrayList

/** A call that nobody makes. The numbers are from the range that is kept free for films. */
internal data class MadeUpCall(val state: State, val name: String?, val number: String? = NUMBER, val seconds: Int = 0) {
    /** The numbers of Android Auto's own message. */
    enum class State(val code: Int) { ACTIVE(1), ENDED(3), RINGING(4) }

    private fun message() = AaProtobuf.Writer().int(1, state.code).int(2, seconds).apply {
        number?.let { string(3, it) }
        name?.let { string(4, it) }
        string(5, "Mobile")
    }

    /** Only the state: the report goes into the system log, and that must not have a caller. */
    override fun toString() = "MadeUpCall($state)"

    companion object {
        const val MAMA = "Mama"
        const val MAMA_ARABIC = "ماما"
        const val LONG = "Emergency Maintenance Engineer"
        const val LONG_ARABIC = "مهندس صيانة الطوارئ"
        const val NUMBER = "+44 7700 900123"
        const val OTHER_NUMBER = "+44 7700 900456"

        /** Android Auto's message about all calls of the phone. */
        fun status(vararg calls: MadeUpCall): ByteArray =
            AaProtobuf.Writer().apply { calls.forEach { message(1, it.message().build()) } }.int(2, 0).build()
    }
}

/** Gives [calls] straight to the app's own data. [FakePhone.sendCalls] sends them through a whole session. */
internal fun AaCarData.Session.calls(vararg calls: MadeUpCall) =
    onMessage(AaServiceDiscovery.CHANNEL_PHONE_STATUS, AaStatusLog.MSG_PHONE_STATUS, MadeUpCall.status(*calls))

/** Taps a button of the call card on the wide Home, as the build sheet places it. */
internal fun CarRig.tapOnCard(button: CallButton) {
    val card = home.music
    val part = when (button) {
        CallButton.DECLINE -> 0.25f
        CallButton.ANSWER -> 0.75f
        CallButton.HANG_UP -> 0.5f
    }
    tapUnits(card.x + card.width * part, card.y + 488 + 76)
}

/** A [BarRig] with a made-up source of calls. No session runs, so [keys] has the call keys that would go out. */
internal class CallScreen(bench: Bench, width: Int, height: Int) {
    val screen = BarRig(bench, width, height)
    val rig = screen.rig
    val keys = CopyOnWriteArrayList<Int>()
    val session: AaCarData.Session
    val place = stripPlace(rig.units)
    private val calls = LivingCarScreen::class.java.getDeclaredField("calls").apply { isAccessible = true }.get(rig.display.living) as CarCalls

    init {
        val buttons = CarCalls::class.java.getDeclaredField("buttons").apply { isAccessible = true }.get(calls)
        val sendKey: (Int) -> KeyResult = { keys += it; KeyResult.SENT }
        CallButtons::class.java.getDeclaredField("sendKey").apply { isAccessible = true }.set(buttons, sendKey)
        session = AaCarData.shared.start()
    }

    /** A length of the build sheet, in pixels of this screen. */
    fun px(units: Float) = (units * rig.units.scale).toInt()

    /** The strip: the one Compose part that does not start at the left edge. */
    val strip: View?
        get() = rig.window?.layer?.let { layer ->
            (0 until layer.childCount).map(layer::getChildAt)
                .firstOrNull { it is ComposeView && (it.layoutParams as FrameLayout.LayoutParams).leftMargin > 0 }
        }

    fun stripShows() = strip?.visibility == View.VISIBLE

    /** True when the card of Home has a call, also while Home is hidden. */
    fun cardHasCall() = calls.look.call != null

    /** The name on the card. No line of the checks may have it. */
    fun caller() = calls.look.call?.name

    val middleY get() = px(place.y + 52)

    /** A point of the glass between the name and the time. */
    val glassX get() = px(place.x + 300)

    /** Taps Hang up on the strip of a wide screen. */
    fun tapHangUpOnStrip() = rig.tap(px(place.right - 140), middleY)

    fun end() {
        session.end()
        rig.end()
    }
}
