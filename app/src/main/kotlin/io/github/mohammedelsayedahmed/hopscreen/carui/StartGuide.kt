package io.github.mohammedelsayedahmed.hopscreen.carui

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen
import io.github.mohammedelsayedahmed.hopscreen.video.CarStartLine

/** What the start guide shows for a state. The texts are the ones of today's page. */
internal class GuideContent(
    @StringRes val title: Int,
    /** The names to tap in Android Auto's menu, from top to bottom. Empty: no drawing of the phone. */
    val menu: List<Int> = emptyList(),
    val movingLine: Boolean = false,
    val button: Boolean = false,
) {
    companion object {
        fun of(screen: CarScreen) = when (screen) {
            CarScreen.WAITING -> GuideContent(R.string.car_waiting_title, menu = listOf(R.string.menu_start_server))
            CarScreen.STARTING -> GuideContent(R.string.car_starting, movingLine = true)
            CarScreen.NOT_RESPONDING ->
                GuideContent(R.string.car_not_responding_title, menu = listOf(R.string.menu_stop_server, R.string.menu_start_server))
            CarScreen.CLOSED -> GuideContent(R.string.car_closed_title, button = true)
        }
    }
}

/** The card that says what to do before Android Auto runs. It has the place of the music card. */
@Composable
internal fun StartGuide(screen: CarScreen, onOpenAa: () -> Unit, modifier: Modifier) {
    val content = GuideContent.of(screen)
    val units = CarUi.units
    val colors = CarUi.colors
    val drawing = content.menu.isNotEmpty()
    Box(modifier.card()) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 24.dp).padding(top = if (drawing) 44.dp else 0.dp),
            // With the drawing, the text stands at the top. Else it is alone, in the middle as in "nothing plays".
            verticalArrangement = if (drawing) Arrangement.Top else Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CarText(stringResource(content.title), CarType.title(units.pick(56f, 42f)), colors.text, maxLines = 2, align = TextAlign.Center)
            if (drawing) {
                Spacer(Modifier.height(16.dp))
                CarText(stringResource(R.string.car_lead), CarType.text(units.pick(32f, 28f)), colors.text2, maxLines = 2, align = TextAlign.Center)
            }
            if (content.movingLine) {
                Spacer(Modifier.height(44.dp))
                MovingLine(Modifier.size(units.pick(360, 280).dp, 8.dp))
            }
            if (content.button) {
                Spacer(Modifier.height(44.dp))
                OpenButton(onOpenAa)
            }
        }
        if (drawing) PhoneDrawing(content.menu, Modifier.align(Alignment.TopCenter).offset(y = 300.dp).size(units.pick(540, 392).dp, 380.dp))
    }
}

@Composable
private fun MovingLine(modifier: Modifier) {
    val colors = CarUi.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // The line takes its colours when it is made, so the change between day and night makes a new one.
    key(colors) {
        AndroidView({ CarStartLine(it, colors.ink.toArgb(), rtl, colors.track.toArgb()) }, modifier)
    }
}

@Composable
private fun OpenButton(onOpenAa: () -> Unit) {
    val units = CarUi.units
    val colors = CarUi.colors
    val touches = remember { MutableInteractionSource() }
    Box(
        Modifier
            .height(units.pick(120, 104).dp)
            .clip(RoundedCornerShape(CARD_CORNER.dp))
            .background(pressedColor(colors.ink, colors.onInk, touches))
            .clickable(touches, indication = null, role = Role.Button) {
                ActivityLog.tap("car.open_android_auto")
                onOpenAa()
            }
            .padding(horizontal = units.pick(56, 32).dp),
        contentAlignment = Alignment.Center,
    ) {
        CarText(stringResource(R.string.car_open_aa), CarType.label(units.pick(40f, 34f)), colors.onInk)
    }
}

/**
 * The top of the phone with Android Auto's menu: the three dots in a ring, and the names to tap as marked rows. The
 * card cuts its lower edge. The menu is English on every phone, so the drawing does not mirror.
 */
@Composable
private fun PhoneDrawing(menu: List<Int>, modifier: Modifier) {
    val colors = CarUi.colors
    val units = CarUi.units
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(modifier.drawBehind { phoneOutline(colors.text2) }) {
            val width = units.pick(540, 392)
            val menuStart = units.pick(97, 24)
            Line(47, 69, width * 34 / 100)
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = (-35).dp, y = 33.dp).size(76.dp).border(4.dp, colors.text, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Image(painterResource(R.drawable.ic_more_vert), contentDescription = null, Modifier.size(58.dp), colorFilter = ColorFilter.tint(colors.text))
            }
            val top = 127
            Box(
                Modifier.offset((3 + menuStart).dp, top.dp).size((width - 6 - menuStart - 32).dp, (380 - top).dp)
                    .background(colors.raised, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)),
            )
            // One marked row stands between two other rows. Two of them need the place of the first one.
            var y = if (menu.size == 1) 197 else 143
            if (menu.size == 1) Line(35 + menuStart, 159, width * 30 / 100)
            for (name in menu) {
                Box(
                    Modifier.offset((19 + menuStart).dp, y.dp).size((width - 6 - menuStart - 64).dp, ROW.dp)
                        .background(colors.ink, RoundedCornerShape(18.dp)).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CarText(stringResource(name), CarType.menu(units.pick(32f, 28f)), colors.onInk)
                }
                y += ROW + 12
            }
            Line(35 + menuStart, y + 24, width * 38 / 100)
        }
    }
}

private const val ROW = 84

/** A grey line in place of a text that does not matter. */
@Composable
private fun Line(x: Int, y: Int, width: Int) =
    Spacer(Modifier.offset(x.dp, y.dp).size(width.dp, 14.dp).background(CarUi.colors.track, RoundedCornerShape(7.dp)))

/** The phone has no lower edge: it goes on below the card. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.phoneOutline(color: Color) {
    val line = 3.dp.toPx()
    val corner = 52.dp.toPx() - line / 2
    drawRoundRect(
        color, Offset(line / 2, line / 2), Size(size.width - line, size.height + 2 * corner), CornerRadius(corner), Stroke(line),
    )
}
