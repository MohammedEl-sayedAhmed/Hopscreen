package io.github.mohammedelsayedahmed.hopscreen.carui

import android.annotation.SuppressLint
import android.view.Gravity
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mohammedelsayedahmed.hopscreen.aa.CarCall
import io.github.mohammedelsayedahmed.hopscreen.aa.NightMode
import io.github.mohammedelsayedahmed.hopscreen.video.CarPart
import kotlin.math.roundToInt

/**
 * The call strip as a part on the layer of the new car screen (#257, docs/car-screen.md): a running call over Android
 * Auto, with the caller, the call time and Hang up. Its place is fixed and never mirrors. The layer keeps every touch
 * on the rectangle of a part away from Android Auto, so a finger between the texts never reaches the map.
 * Set [units] before the part is made.
 */
internal class CarStrip(private val calls: CarCalls) {
    var units by mutableStateOf(CarUnits(0, 0))

    /** The call that shows. While it is null, the part is hidden. */
    var call by mutableStateOf<CarCall?>(null)

    @SuppressLint("RtlHardcoded")
    val part = CarPart { context ->
        ComposeView(context).apply {
            val place = stripPlace(units)
            fun px(value: Float) = (value * units.scale).roundToInt()
            layoutParams = FrameLayout.LayoutParams(px(place.right) - px(place.x), px(place.bottom) - px(place.y), Gravity.LEFT or Gravity.TOP).apply {
                leftMargin = px(place.x)
                topMargin = px(place.y)
            }
            setContent {
                val night by NightMode.night.collectAsState()
                CarUi(units, night) { call?.let { key(calls.locks) { Strip(it, calls::press) } } }
            }
        }
    }
}

/**
 * Where the strip stands. It ends 40 from the right edge and is 704 wide, but it never starts before x 640: the search
 * field of Google Maps ends at about x 618.
 */
internal fun stripPlace(units: CarUnits): Place {
    val x = maxOf(STRIP_FIRST_X, units.width - STRIP_EDGE - STRIP_WIDTH)
    return Place(x, STRIP_EDGE, units.width - STRIP_EDGE - x, 104f)
}

private const val STRIP_FIRST_X = 640f
private const val STRIP_EDGE = 40f
private const val STRIP_WIDTH = 704f

/** The token glass: #111214 at 66%. White on it has 6:1, also over a pure white map. */
internal val StripGlass = Color(0xA8111214)

@Composable
private fun Strip(call: CarCall, onPress: (CallButton) -> Unit) {
    val units = CarUi.units
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            Modifier.fillMaxSize().clip(RoundedCornerShape(52.dp)).background(StripGlass).absolutePadding(left = 40.dp, right = units.pick(10, 1).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Caller(call, CallerSizes(42f, 34f, units.pick(34f, 30f), FontWeight.SemiBold, 34f), Color.White, TextAlign.Left, Modifier.weight(1f))
            Spacer(Modifier.width(24.dp))
            // Narrow: a time of one hour or more would take the room of the number, and a number must not be cut.
            CallTime(call, CarType.latin(38f, FontWeight.Medium), Color.White, hourSize = units.pick(38, 30).sp)
            Spacer(Modifier.width(32.dp))
            CallAction(
                CallButton.HANG_UP, onPress, Modifier.size(units.pick(260, 120).dp, units.pick(84, 102).dp), CircleShape,
                icon = 44, text = if (units.wide) 34f else null,
            )
        }
    }
}
