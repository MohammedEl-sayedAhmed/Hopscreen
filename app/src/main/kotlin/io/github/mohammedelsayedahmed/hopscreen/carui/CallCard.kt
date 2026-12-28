package io.github.mohammedelsayedahmed.hopscreen.carui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarData
import io.github.mohammedelsayedahmed.hopscreen.aa.CarCall
import io.github.mohammedelsayedahmed.hopscreen.aa.KeyResult
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import kotlinx.coroutines.delay

/**
 * The calls for the parts of the car screen (#257): what shows, and what the buttons do. Main thread.
 *
 * Personal data: the name and the number stay in memory. Nothing here writes them, and no text form shows them.
 */
internal class CarCalls(private val buttons: CallButtons) {
    var look by mutableStateOf(CallLook.NONE)
        private set

    /**
     * Counts the locks of the buttons. The card and the strip are new ones after each lock, so a finger that is down on a
     * button loses its press, also when it lifts after the lock is over.
     */
    var locks by mutableIntStateOf(0)
        private set

    /** The calls have changed. The buttons hear it too: for one second, they take no press that was meant for the look of before. */
    fun show(look: CallLook) {
        if (buttons.show(look)) locks++
        this.look = look
    }

    /** The card comes to a place where something else stood. */
    fun lock() {
        buttons.lock()
        locks++
    }

    fun press(button: CallButton) {
        ActivityLog.tap("car.call_${button.log.replace(' ', '_')}")
        buttons.press(button)
    }

    companion object {
        /** For a page that never has a call, such as the preview on the phone. */
        fun none() = CarCalls(CallButtons(sendKey = { KeyResult.NO_SESSION }, log = {}))
    }
}

/** The card at the place of the music: the call while one rings or runs, else the music. */
@Composable
internal fun CallOrMusicCard(calls: CarCalls, keys: MusicKeys, modifier: Modifier) {
    val look = calls.look
    if (look.call == null) {
        MusicCard(modifier, keys)
    } else {
        key(calls.locks) { CallCard(look.call, look.phone == PhoneCall.RINGS, calls::press, modifier) }
    }
}

/** The call card of the build sheet. With [rings]: "Calling you", Decline and Answer. Else the call time and Hang up. */
@Composable
internal fun CallCard(call: CarCall, rings: Boolean, onPress: (CallButton) -> Unit, modifier: Modifier) {
    val units = CarUi.units
    val colors = CarUi.colors
    val side = units.pick(40, 32).dp
    Box(modifier.card()) {
        Column(
            Modifier.fillMaxWidth().padding(start = side, top = units.pick(52, 40).dp, end = side),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(units.pick(184, 160).dp).clip(CircleShape).background(colors.raised), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.ic_person), null, Modifier.size(units.pick(106, 92).dp), colorFilter = ColorFilter.tint(colors.text))
            }
            Spacer(Modifier.height(units.pick(24, 20).dp))
            val size = units.pick(76f, 56f)
            Caller(call, CallerSizes(size, size * 0.7f, size, FontWeight.Bold, size), colors.text, TextAlign.Center, Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            val second = CarType.text(units.pick(44f, 36f))
            if (rings) {
                CarText(stringResource(R.string.car_call_calling), second, colors.text2, Modifier.fillMaxWidth(), align = TextAlign.Center)
            } else {
                CallTime(call, second, colors.text2, Modifier.fillMaxWidth(), TextAlign.Center)
            }
        }
        val shape = RoundedCornerShape(CARD_CORNER.dp)
        val high = units.pick(152, 104).dp
        val text = units.pick(40f, 36f)
        val icon = units.pick(58, 48)
        val full = Modifier.padding(horizontal = side).fillMaxWidth().height(high)
        when {
            !rings -> CallAction(CallButton.HANG_UP, onPress, Modifier.padding(top = units.pick(488, 544).dp).then(full), shape, icon, text)
            units.wide -> Row(Modifier.padding(start = side, top = 488.dp, end = side).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                CallAction(CallButton.DECLINE, onPress, Modifier.weight(1f).height(high), shape, icon, text)
                CallAction(CallButton.ANSWER, onPress, Modifier.weight(1f).height(high), shape, icon, text)
            }
            else -> {
                CallAction(CallButton.ANSWER, onPress, Modifier.padding(top = 424.dp).then(full), shape, icon, text)
                CallAction(CallButton.DECLINE, onPress, Modifier.padding(top = 544.dp).then(full), shape, icon, text)
            }
        }
    }
}

/** The sizes of the three texts that can stand for a caller. A name gets smaller down to [smallestName], then its end is cut. */
internal class CallerSizes(val name: Float, val smallestName: Float, val number: Float, val numberWeight: FontWeight, val unknown: Float)

/**
 * Who calls, on one line: the name, else the number, else "Unknown number". A name follows the direction of its first
 * letter, as a song title does. A number is always left to right, also one that comes as the name. A cut number would
 * read as another number, so it gets smaller instead, down to [NUMBER_SMALLEST].
 */
@Composable
internal fun Caller(call: CarCall, sizes: CallerSizes, color: Color, align: TextAlign, modifier: Modifier = Modifier) {
    val caller = call.callerText()
    when {
        caller == null -> CarText(stringResource(R.string.car_call_unknown), CarType.title(sizes.unknown), color, modifier, align = align)
        caller.isNumber -> CarText(
            caller.text, CarType.latin(sizes.number, sizes.numberWeight).copy(textDirection = TextDirection.Ltr), color, modifier, align = align,
            smallest = minOf(NUMBER_SMALLEST, sizes.number) / sizes.number,
        )
        else -> CarText(
            caller.text, CarType.title(sizes.name).forSongText(caller.text, arabicLine = 1.45f, latinLine = 1.12f, latinSpacing = -0.015f), color, modifier,
            align = align, smallest = sizes.smallestName / sizes.name,
        )
    }
}

/**
 * The sheet says 28. On the strip, a long number beside a call time of one hour or more needs less, and it must not be
 * cut.
 */
private const val NUMBER_SMALLEST = 20f

/**
 * The time of a running call. It counts only while its page shows, so a hidden page gives no new picture. Without a
 * known start it shows nothing and keeps its place, so nothing jumps when the start comes later. From one hour on, it has
 * the size [hourSize].
 */
@Composable
internal fun CallTime(
    call: CarCall, style: TextStyle, color: Color, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start,
    hourSize: TextUnit = style.fontSize,
) {
    val shown = rememberShown().value
    var time by remember(call.startedAtMs) { mutableStateOf(call.timeAt(AaCarData.nowMs())) }
    LaunchedEffect(call.startedAtMs, shown) {
        while (shown && call.startedAtMs != null) {
            val now = AaCarData.nowMs()
            time = call.timeAt(now)
            delay(call.msToNextSecond(now))
        }
    }
    val size = if (time.orEmpty().count { it == ':' } == 2) hourSize else style.fontSize
    // The place holder is not a time: a screen reader must not say it.
    CarText(
        time ?: "0:00", style.copy(fontSize = size, textDirection = TextDirection.Ltr), if (time == null) Color.Transparent else color,
        if (time == null) modifier.clearAndSetSemantics {} else modifier, align = align,
    )
}

/** How a call button looks. The words are the ones of the test buttons (#239), with names of the car screen. */
private class ActionLook(@param:DrawableRes val icon: Int, @param:StringRes val label: Int, val accepts: Boolean)

private fun lookOf(button: CallButton) = when (button) {
    CallButton.ANSWER -> ActionLook(R.drawable.ic_call_filled, R.string.car_call_answer, accepts = true)
    CallButton.DECLINE -> ActionLook(R.drawable.ic_call_end, R.string.car_call_decline, accepts = false)
    CallButton.HANG_UP -> ActionLook(R.drawable.ic_call_end, R.string.car_call_hang_up, accepts = false)
}

/** One button of a call: white on yes or no. With [text] = null it shows the icon only, and a screen reader still says its word. */
@Composable
internal fun CallAction(button: CallButton, onPress: (CallButton) -> Unit, modifier: Modifier, shape: Shape, icon: Int, text: Float?) {
    val look = lookOf(button)
    val label = stringResource(look.label)
    val touches = remember { MutableInteractionSource() }
    Row(
        modifier
            .clip(shape)
            .background(pressedColor(if (look.accepts) CarUi.colors.yes else CarUi.colors.no, Color.White, touches))
            .clickable(touches, indication = null, role = Role.Button) { onPress(button) } // tap logged by CarCalls
            .padding(horizontal = if (text == null) 0.dp else 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(look.icon), label.takeIf { text == null }, Modifier.size(icon.dp), colorFilter = ColorFilter.tint(Color.White))
        if (text != null) {
            Spacer(Modifier.width(14.dp))
            CarText(label, CarType.label(text), Color.White, Modifier.weight(1f, fill = false))
        }
    }
}
