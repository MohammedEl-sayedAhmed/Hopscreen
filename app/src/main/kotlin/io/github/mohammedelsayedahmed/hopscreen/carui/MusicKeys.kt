package io.github.mohammedelsayedahmed.hopscreen.carui

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import kotlin.math.roundToInt

/** One event of a music key. Both events of a press have the same [downAt], the time of the press. [at] is the time of the event. */
internal data class MusicKeyEvent(val keyCode: Int, val down: Boolean, val downAt: Long, val at: Long)

/**
 * The three music buttons as key presses on the phone. Android gives the keys to the app that played last, as with the
 * buttons of a headset. [send] gets two events for each press: down, then up. [now] is the phone's uptime in ms.
 */
internal class MusicKeys(private val now: () -> Long, private val send: (MusicKeyEvent) -> Unit) {
    fun previous() = press(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    fun playOrPause() = press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    fun next() = press(KeyEvent.KEYCODE_MEDIA_NEXT)

    private fun press(keyCode: Int) {
        // Both events carry the time of the press. Else Android sees no pair, and the music app gets only the release.
        val downAt = now()
        send(MusicKeyEvent(keyCode, down = true, downAt, at = downAt))
        send(MusicKeyEvent(keyCode, down = false, downAt, at = now()))
    }

    companion object {
        /** The phone's own music keys. They need no permission. */
        fun of(context: Context): MusicKeys {
            val audio = context.getSystemService(AudioManager::class.java)
            return MusicKeys(SystemClock::uptimeMillis) {
                val action = if (it.down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
                audio.dispatchMediaKeyEvent(KeyEvent(it.downAt, it.at, action, it.keyCode, 0))
            }
        }
    }
}

/**
 * Previous, play or pause, next. [play] and [side] are the sizes of the round buttons and [gap] is the space between
 * them, in units. [playColor] is on [playSurface], [sideColor] is on the card below. They do not mirror in Arabic.
 */
@Composable
internal fun MusicButtons(
    keys: MusicKeys,
    @DrawableRes playIcon: Int,
    play: Int,
    playIconSize: Int,
    side: Int,
    gap: Int,
    modifier: Modifier = Modifier,
    surface: Color = CarUi.colors.card,
    sideColor: Color = CarUi.colors.text,
    playSurface: Color = CarUi.colors.ink,
    playColor: Color = CarUi.colors.onInk,
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(gap.dp), verticalAlignment = Alignment.CenterVertically) {
            val sideIcon = (side * SIDE_ICON).roundToInt()
            RoundButton(R.drawable.ic_skip_previous, R.string.music_previous, side, sideIcon, surface, sideColor) {
                ActivityLog.tap("car.music_previous")
                keys.previous()
            }
            RoundButton(playIcon, R.string.music_play_pause, play, playIconSize, playSurface, playColor) {
                ActivityLog.tap("car.music_play_pause")
                keys.playOrPause()
            }
            RoundButton(R.drawable.ic_skip_next, R.string.music_next, side, sideIcon, surface, sideColor) {
                ActivityLog.tap("car.music_next")
                keys.next()
            }
        }
    }
}

@Composable
private fun RoundButton(
    @DrawableRes icon: Int, @StringRes name: Int, size: Int, iconSize: Int, surface: Color, color: Color, onTap: () -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(pressedColor(surface, color, touches))
            .clickable(touches, indication = null, role = Role.Button, onClick = onTap), // tap logged by MusicButtons
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(icon), stringResource(name), Modifier.size(iconSize.dp), colorFilter = ColorFilter.tint(color))
    }
}

/** The icon of previous and next, in parts of the button. */
private const val SIDE_ICON = 0.62f
