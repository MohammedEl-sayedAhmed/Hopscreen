package io.github.mohammedelsayedahmed.hopscreen.carui

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarData
import io.github.mohammedelsayedahmed.hopscreen.aa.NightMode
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import io.github.mohammedelsayedahmed.hopscreen.video.CarPart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlin.math.roundToInt

/**
 * Our bar as a part on the layer of the new car screen (#253, docs/car-screen.md). It covers Android Auto's own bar, so
 * it stays at the left in every language. Set [units] before the part is made.
 */
internal class CarBar(private val onPress: (BarButton) -> Unit) {
    var units by mutableStateOf(CarUnits(0, 0))
    var look by mutableStateOf(BarLook(BarButton.HOME, onHome = true, androidAuto = false))

    @SuppressLint("RtlHardcoded")
    val part = CarPart { context ->
        ComposeView(context).apply {
            layoutParams = FrameLayout.LayoutParams((HomeLayout.BAR * units.scale).roundToInt(), MATCH_PARENT, Gravity.LEFT)
            setContent {
                val night by NightMode.night.collectAsState()
                CarUi(units, night) { Bar(look, onPress) }
            }
        }
    }
}

@Composable
private fun Bar(look: BarLook, onPress: (BarButton) -> Unit) {
    val cover = rememberCover(look.coverMayShow && rememberShown().value)
    Box(Modifier.fillMaxSize().background(CarUi.colors.ground), contentAlignment = AbsoluteAlignment.TopLeft) {
        TopSlot(look)
        for (button in BarButton.entries) Button(button, look, cover.takeIf { button == BarButton.MUSIC }) { onPress(button) }
    }
}

/** The time while no clock of ours shows, and the Hopscreen mark on Home. */
@Composable
private fun TopSlot(look: BarLook) {
    Box(Modifier.absoluteOffset(0.dp, 20.dp).size(HomeLayout.BAR.dp, 76.dp), contentAlignment = Alignment.Center) {
        if (look.timeShows) {
            CarText(rememberCarClock("d").time, CarType.barTime(36f), CarUi.colors.text, align = TextAlign.Center)
        } else {
            // The mark is 44 x 48 inside the empty edge of its picture.
            Image(painterResource(R.drawable.ic_hop_mark), null, Modifier.size(50.dp), colorFilter = ColorFilter.tint(CarUi.colors.text))
        }
    }
}

/** Where a button stands, and its icon. [filled] is the icon of a selected button. */
private class ButtonLook(val y: Int, @param:StringRes val name: Int, @param:DrawableRes val icon: Int, @param:DrawableRes val filled: Int = icon)

private fun lookOf(button: BarButton) = when (button) {
    BarButton.HOME -> ButtonLook(124, R.string.car_bar_home, R.drawable.ic_home, R.drawable.ic_home_filled)
    BarButton.MAPS -> ButtonLook(230, R.string.car_bar_maps, R.drawable.ic_location_on, R.drawable.ic_location_on_filled)
    BarButton.MUSIC -> ButtonLook(336, R.string.car_bar_music, R.drawable.ic_music_note)
    BarButton.PHONE -> ButtonLook(442, R.string.car_bar_phone, R.drawable.ic_call, R.drawable.ic_call_filled)
    BarButton.VOICE -> ButtonLook(608, R.string.car_bar_voice, R.drawable.ic_mic)
}

@Composable
private fun Button(button: BarButton, look: BarLook, cover: ImageBitmap?, onTap: () -> Unit) {
    val units = CarUi.units
    val colors = CarUi.colors
    val place = lookOf(button)
    val chosen = look.chosen == button
    val works = look.works(button)
    // A call shows on the Phone button on every page, also while another button is selected.
    val call = look.call.takeIf { button == BarButton.PHONE && works && it != PhoneCall.NONE }
    val name = stringResource(
        when (call) {
            PhoneCall.RINGS -> R.string.car_bar_phone_rings
            PhoneCall.RUNS -> R.string.car_bar_phone_call
            else -> place.name
        },
    )
    val color = if (!works) colors.off else if (call != null) Color.White else if (chosen) colors.onInk else colors.text
    val surface = if (call != null) colors.yes else if (chosen) colors.ink else if (button == BarButton.VOICE) colors.card else colors.ground
    val timed = look.timedCall.takeIf { call != null }
    val touches = remember { MutableInteractionSource() }
    Box(
        Modifier
            .absoluteOffset(units.pick(14, 9).dp, units.pick(place.y, place.y - 5).dp)
            .size(units.pick(92, 102).dp)
            .then(if (call == PhoneCall.RINGS) Modifier.ring(colors.yes) else Modifier)
            .clip(if (button == BarButton.VOICE) CircleShape else RoundedCornerShape(30.dp))
            .background(pressedColor(surface, color, touches))
            .clickable(touches, indication = null, enabled = works, role = Role.Tab) {
                ActivityLog.tap("car.bar.${button.log}")
                onTap()
            }
            .semantics {
                contentDescription = name
                selected = chosen
            },
        contentAlignment = Alignment.Center,
    ) {
        if (cover != null) {
            Image(cover, null, Modifier.size(68.dp).clip(RoundedCornerShape(20.dp)), contentScale = ContentScale.Crop)
        } else if (timed != null) {
            // The page in front shows neither the call card nor the strip.
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(place.filled), null, Modifier.size(44.dp), colorFilter = ColorFilter.tint(color))
                CallTime(timed, CarType.barTime(28f), color)
            }
        } else if (call != null) {
            Image(painterResource(place.filled), null, Modifier.size(52.dp), colorFilter = ColorFilter.tint(color))
        } else {
            Image(painterResource(if (chosen) place.filled else place.icon), null, Modifier.size(52.dp), colorFilter = ColorFilter.tint(color))
        }
    }
}

/** The ring around the Phone button while the phone rings: 4 thick, and 5 away from the button. */
private fun Modifier.ring(color: Color) = drawBehind {
    val out = 7.dp.toPx()
    drawRoundRect(
        color, Offset(-out, -out), Size(size.width + 2 * out, size.height + 2 * out), CornerRadius(37.dp.toPx()), Stroke(4.dp.toPx()),
    )
}

/**
 * The cover of the song that plays, or null. Watching the song is what makes the app read it (#242), so nobody watches
 * unless [watch] is true.
 */
@Composable
private fun rememberCover(watch: Boolean): ImageBitmap? {
    var cover by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(watch) {
        cover = null
        if (watch) AaCarData.shared.song.songCards().flowOn(Dispatchers.Default).collect { card -> cover = card?.takeIf { it.playing }?.cover }
    }
    return cover.takeIf { watch }
}
