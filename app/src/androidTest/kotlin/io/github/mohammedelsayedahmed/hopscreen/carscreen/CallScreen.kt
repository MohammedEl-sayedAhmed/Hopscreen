package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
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

        /** [NUMBER] in another form, with 17 signs: as wide as a mobile number of China. */
        const val NUMBER_17 = "+44 07700 900 123"

        /** No phone number has more than 15 digits. */
        const val NUMBER_15_DIGITS = "+447700900123000"

        /** Android Auto's message about all calls of the phone. */
        fun status(vararg calls: MadeUpCall): ByteArray =
            AaProtobuf.Writer().apply { calls.forEach { message(1, it.message().build()) } }.int(2, 0).build()
    }
}

/** Gives [calls] straight to the app's own data. [FakePhone.sendCalls] sends them through a whole session. */
internal fun AaCarData.Session.calls(vararg calls: MadeUpCall) =
    onMessage(AaServiceDiscovery.CHANNEL_PHONE_STATUS, AaStatusLog.MSG_PHONE_STATUS, MadeUpCall.status(*calls))

/** Taps a button of the call card on the wide Home, as the build sheet places it. */
internal fun CarRig.tapOnCard(button: CallButton) = onCard(button).let { (x, y) -> tap(x, y) }

/** The middle of that button, in pixels. */
internal fun CarRig.onCard(button: CallButton): Pair<Int, Int> {
    val card = home.music
    val part = when (button) {
        CallButton.DECLINE -> 0.25f
        CallButton.ANSWER -> 0.75f
        CallButton.HANG_UP -> 0.5f
    }
    return ((card.x + card.width * part) * units.scale).toInt() to ((card.y + 488 + 76) * units.scale).toInt()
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
    val strip: View? get() = composePart { it.leftMargin > 0 }

    private fun composePart(which: (FrameLayout.LayoutParams) -> Boolean): View? = rig.window?.layer?.let { layer ->
        (0 until layer.childCount).map(layer::getChildAt)
            .firstOrNull { it is ComposeView && which(it.layoutParams as FrameLayout.LayoutParams) }
    }

    /** The texts of the strip, as they are drawn now. */
    fun textsOnStrip() = texts(checkNotNull(strip) { "no strip" }) { true }

    /** The texts of the card at the place of the music. Home is the one Compose part that fills the screen. */
    fun textsOnCard(): List<TextLayoutResult> {
        val card = rig.home.music
        return texts(checkNotNull(composePart { it.width == ViewGroup.LayoutParams.MATCH_PARENT }) { "no Home" }) { node ->
            val middle = node.boundsInRoot.center / rig.units.scale
            middle.x in card.x..card.right && middle.y in card.y..card.bottom
        }
    }

    /** Compose gives the drawn layout of each text to a screen reader. */
    private fun texts(part: View, counts: (SemanticsNode) -> Boolean): List<TextLayoutResult> {
        val found = mutableListOf<TextLayoutResult>()
        fun look(node: SemanticsNode) {
            if (counts(node)) node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(found)
            node.children.forEach { look(it) }
        }
        rig.onMain { look(((part as ViewGroup).getChildAt(0) as RootForTest).semanticsOwner.unmergedRootSemanticsNode) }
        return found
    }

    fun stripShows() = strip?.visibility == View.VISIBLE

    /** True when the card of Home has a call, also while Home is hidden. */
    fun cardHasCall() = calls.look.call != null

    /** The name on the card. No line of the checks may have it. */
    fun caller() = calls.look.call?.name

    /** How many calls the phone has. */
    fun count() = calls.look.count

    val middleY get() = px(place.y + 52)

    /** A point of the glass between the name and the time. */
    val glassX get() = px(place.x + 300)

    /** The middle of Hang up on the strip of a wide screen, in pixels. */
    val hangUpOnStrip get() = px(place.right - 140) to middleY

    fun tapHangUpOnStrip() = hangUpOnStrip.let { (x, y) -> rig.tap(x, y) }

    fun end() {
        session.end()
        rig.end()
    }
}
