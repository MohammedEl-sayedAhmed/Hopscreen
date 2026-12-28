package io.github.mohammedelsayedahmed.hopscreen.carui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.em
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarData
import io.github.mohammedelsayedahmed.hopscreen.aa.AaStatusLog
import io.github.mohammedelsayedahmed.hopscreen.aa.CarSong
import java.text.Bidi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * What the music card shows for one song (#251). A text or a cover that is not known is null.
 *
 * Personal data: the texts go to the screen only. No logger gets a card, and [toString] shows no text.
 */
internal data class SongCard(
    val title: String?,
    val artist: String?,
    val cover: ImageBitmap?,
    /** True: the button shows "pause". It stays true in a short gap between two songs. */
    val playing: Boolean,
    /** Null for a length that is not known, as live radio has it. The card then shows no line and no times. */
    val durationMs: Long?,
    private val positionMs: Long,
    /** When the song was at [positionMs], a time of [AaCarData.nowMs]. */
    private val positionAtMs: Long,
    /** True while the position runs with the clock. */
    private val moving: Boolean,
) {
    /** Where the song is at [nowMs], a time of [AaCarData.nowMs]. Between two messages of the phone, it runs by itself. */
    fun positionAt(nowMs: Long): Long {
        val position = if (moving) positionMs + (nowMs - positionAtMs) else positionMs
        return position.coerceIn(0, durationMs ?: Long.MAX_VALUE)
    }

    /** The played part at [nowMs], from 0 to 1; null when the length is not known. */
    fun progressAt(nowMs: Long): Float? = durationMs?.let { positionAt(nowMs).toFloat() / it }

    /** Only the button: the song must not reach a log. */
    override fun toString() = "SongCard(playing=$playing)"
}

/**
 * Makes the [SongCard] of each [CarSong], and bridges the gap between two songs.
 *
 * In a gap, the phone sends the old song as stopped at 0, and the next song a moment later. In recorded drives, most
 * gaps took up to 1.6 s. A card that followed each message would show "stopped" for that time. So a stop after a
 * playing song keeps the playing look for [holdMs]. A pause shows at once: the driver asked for it.
 *
 * One thread at a time. It has no `toString()` of its own, so it prints no text.
 */
internal class SongCardState(private val holdMs: Long = HOLD_MS) {
    private var shown: SongCard? = null
    private var gapEndsAtMs: Long? = null

    /** When [show] must be called again with the same song, because a gap ends then; null outside a gap. */
    val askAgainAtMs: Long? get() = gapEndsAtMs

    /** The card for [song] at [nowMs], a time of [AaCarData.nowMs]; null when nothing plays. */
    fun show(song: CarSong?, nowMs: Long): SongCard? {
        val card = song?.let(::cardOf)
        val before = shown
        val gapEnd = gapEndsAtMs ?: (nowMs + holdMs)
        val stopsAfterPlaying = song?.state == AaStatusLog.Music.STOPPED && before?.playing == true
        val held = when {
            card == null || before == null || !stopsAfterPlaying || nowMs >= gapEnd -> null
            // The old song, stopped at 0: the card stays as it is, and its line does not fall back.
            card.isSongOf(before) -> before
            // The next song is already known. It shows at once, and the button does not change twice.
            else -> card.copy(playing = true)
        }
        gapEndsAtMs = gapEnd.takeIf { held != null }
        return (held ?: card).also { shown = it }
    }

    private fun cardOf(song: CarSong): SongCard? {
        val title = song.title?.takeIf { it.isNotBlank() }
        val artist = song.artist?.takeIf { it.isNotBlank() }
        if (title == null && artist == null && song.cover == null) return null
        val playing = song.state == AaStatusLog.Music.PLAYING
        return SongCard(
            title, artist, song.cover, playing, song.durationMs?.takeIf { it > 0 },
            positionMs = song.positionMs ?: 0, positionAtMs = song.positionAtMs, moving = playing && song.positionMs != null,
        )
    }

    private fun SongCard.isSongOf(other: SongCard) =
        title == other.title && artist == other.artist && cover === other.cover && durationMs == other.durationMs

    companion object {
        /** In recorded drives, 11 of 327 gaps after a longer run took more than 2 s. Those show as stopped. */
        const val HOLD_MS = 2_000L
    }
}

/** The cards for these songs. A gap that ends without a new message also gives a new card. */
internal fun Flow<CarSong?>.songCards(holdMs: Long = SongCardState.HOLD_MS, now: () -> Long = AaCarData::nowMs): Flow<SongCard?> =
    channelFlow {
        val state = SongCardState(holdMs)
        collectLatest { song ->
            send(state.show(song, now()))
            while (true) {
                val gapEnd = state.askAgainAtMs ?: break
                delay((gapEnd - now()).coerceAtLeast(1))
                send(state.show(song, now()))
            }
        }
    }.distinctUntilChanged()

/** [ms] as "1:24", or "1:02:03" from one hour. The digits are Latin in every language (build sheet, "Shared rules"). */
internal fun songTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1_000
    fun two(value: Long) = if (value < 10) "0$value" else "$value"
    val hours = seconds / 3_600
    val minutes = seconds / 60 % 60
    return if (hours > 0) "$hours:${two(minutes)}:${two(seconds % 60)}" else "$minutes:${two(seconds % 60)}"
}

/** True for a text that a reader starts at the right, as Arabic: its first letter decides, not a digit or a sign. */
internal fun startsRightToLeft(text: String): Boolean = !Bidi(text, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight()

/**
 * This style for [text] itself: a song can be Arabic on an English page, and English on an Arabic one. The text gets
 * the side, the line and the direction of its own first letter. Without the direction, a mixed title would take the
 * direction of the page, and a part such as "(Live)" or "?" would stand at the wrong end.
 */
internal fun TextStyle.forSongText(text: String, arabicLine: Float, latinLine: Float, latinSpacing: Float = 0f): TextStyle {
    val rtl = startsRightToLeft(text)
    return copy(
        // The first letter decides, as in [startsRightToLeft]; a text without a letter runs from the left.
        textDirection = TextDirection.ContentOrLtr,
        // Arabic letters need a higher line and no letter spacing.
        lineHeight = (if (rtl) arabicLine else latinLine).em,
        letterSpacing = (if (rtl) 0f else latinSpacing).em,
    )
}
