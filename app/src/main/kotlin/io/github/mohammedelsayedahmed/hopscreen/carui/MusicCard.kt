package io.github.mohammedelsayedahmed.hopscreen.carui

import android.graphics.Bitmap
import android.view.ViewTreeObserver
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.State
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarData
import io.github.mohammedelsayedahmed.hopscreen.aa.CarSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn

/**
 * The music card of Home: the song that Android Auto plays, in colours from its cover (#251). While nothing plays, it
 * shows a hint and the three buttons.
 *
 * Watching the song is what makes the app read it (#242). So the card watches only while its view shows. Behind
 * Android Auto, Home is hidden: the card then asks for nothing, runs no timer and keeps its last look.
 */
@Composable
internal fun MusicCard(modifier: Modifier, keys: MusicKeys) {
    val shown = rememberShown()
    val heard by remember { songLooks(AaCarData.shared.song, snapshotFlow { shown.value }, ::coverPixels) }.collectAsState(null)
    val card = modifier.clip(RoundedCornerShape(CARD_CORNER.dp))
    val now = heard
    when {
        // Not heard yet whether a song plays: an empty card says nothing wrong.
        now == null -> Box(card.background(CarUi.colors.card))
        now.song == null -> NothingPlays(card, keys)
        else -> SongOnCard(now.song, card, keys, moves = shown.value)
    }
}

/** True while the view of this page shows. A part of the car layer that hides is GONE, and Android then lays out again. */
@Composable
private fun rememberShown(): State<Boolean> {
    val view = LocalView.current
    val shown = remember(view) { mutableStateOf(view.isShown) }
    DisposableEffect(view) {
        val listener = ViewTreeObserver.OnGlobalLayoutListener { shown.value = view.isShown }
        val observer = view.viewTreeObserver
        observer.addOnGlobalLayoutListener(listener)
        shown.value = view.isShown
        onDispose { if (observer.isAlive) observer.removeOnGlobalLayoutListener(listener) else view.viewTreeObserver.removeOnGlobalLayoutListener(listener) }
    }
    return shown
}

/** A card with the colours of its cover. They come together, so a new song never shows in the colours of the old one. */
internal class SongLook(val card: SongCard, val colors: CoverLooks?)

/** What the card heard last: a [song], or null when nothing plays. */
internal class Heard(val song: SongLook?)

/**
 * The cards for [songs], each with the colours of its cover. The colours are worked out away from the main thread.
 * [pixels] gives a few thousand pixels of a cover, or null for a cover that cannot be read.
 *
 * [songs] is watched only while [shown] is true. A card that shows again first hears "no song", because nothing was
 * read while nobody watched. That value waits for [firstWaitMs], so the song that follows takes its place unseen.
 */
internal fun songLooks(
    songs: Flow<CarSong?>, shown: Flow<Boolean>, pixels: (ImageBitmap) -> IntArray?, firstWaitMs: Long = FIRST_WAIT_MS,
): Flow<Heard> = channelFlow {
    val cache = CoverLooksCache(pixels)
    shown.distinctUntilChanged().collectLatest { visible ->
        if (!visible) return@collectLatest
        var first = true
        songs.songCards().collectLatest { card ->
            val waits = first && card == null
            first = false
            if (waits) delay(firstWaitMs)
            // No song is left: the covers go, too.
            if (card == null) cache.clear()
            send(Heard(card?.let { SongLook(it, it.cover?.let(cache::get)) }))
        }
    }
}.flowOn(Dispatchers.Default)

/** The cover as [COLOR_SIDE] x [COLOR_SIDE] pixels: enough for its colours. Null if Android cannot read it. */
private fun coverPixels(cover: ImageBitmap): IntArray? = runCatching {
    val full = cover.asAndroidBitmap()
    val small = Bitmap.createScaledBitmap(full, COLOR_SIDE, COLOR_SIDE, true)
    IntArray(COLOR_SIDE * COLOR_SIDE).also {
        small.getPixels(it, 0, COLOR_SIDE, 0, 0, COLOR_SIDE, COLOR_SIDE)
        if (small !== full) small.recycle()
    }
}.getOrNull()

/** The colours of the card: from the cover, or the plain ones of the sheet without a cover. */
private class CardPaint(val surface: Color, val text2: Color, val track: Color, val accent: Color, val onAccent: Color)

@Composable
private fun paintOf(look: SongLook): CardPaint {
    val colors = CarUi.colors
    val cover = look.colors?.of(night = colors === CarColors.Night)
        ?: return CardPaint(colors.card, colors.text2, colors.track, colors.ink, colors.onInk)
    return CardPaint(Color(cover.tint), Color(cover.text2), Color(cover.track), Color(cover.accent), Color(cover.onAccent))
}

@Composable
private fun SongOnCard(look: SongLook, modifier: Modifier, keys: MusicKeys, moves: Boolean) {
    val units = CarUi.units
    val card = look.card
    val paint = paintOf(look)
    val edge = units.pick(40, 32).dp
    Box(modifier.background(paint.surface)) {
        if (units.wide) {
            Row(Modifier.padding(start = edge, top = edge, end = edge), verticalAlignment = Alignment.CenterVertically) {
                Cover(card.cover, 240)
                Spacer(Modifier.width(32.dp))
                SongTexts(card, gap = 12)
            }
        } else {
            Column(Modifier.padding(start = edge, top = edge, end = edge)) {
                Cover(card.cover, 210)
                // Arabic letters stand lower in their line, so the same distance needs less space.
                Spacer(Modifier.height((if (card.title?.let(::startsRightToLeft) == true) 12 else 18).dp))
                SongTexts(card, gap = 4)
            }
        }
        if (card.durationMs != null) {
            Progress(card, paint, moves, Modifier.padding(start = edge, top = units.pick(338, 390).dp, end = edge))
        }
        MusicButtons(
            keys, if (card.playing) R.drawable.ic_pause else R.drawable.ic_play_arrow,
            play = units.pick(156, 128), playIconSize = if (card.playing) units.pick(87, 72) else units.pick(94, 76),
            side = units.pick(116, 102), gap = units.pick(56, 18),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = units.pick(44, 32).dp),
            surface = paint.surface, playSurface = paint.accent, playColor = paint.onAccent,
        )
    }
}

/** The cover, or a note in its place. The picture has no description: the song's texts stand next to it. */
@Composable
private fun Cover(cover: ImageBitmap?, size: Int) {
    val place = Modifier.size(size.dp).clip(RoundedCornerShape(24.dp)).background(CarUi.colors.raised)
    if (cover != null) {
        Image(cover, null, place, contentScale = ContentScale.Crop)
    } else {
        Box(place, contentAlignment = Alignment.Center) {
            Image(
                painterResource(R.drawable.ic_music_note), null, Modifier.size((size * 0.38f).dp),
                colorFilter = ColorFilter.tint(CarUi.colors.text2),
            )
        }
    }
}

/**
 * The song and the artist (docs/car-screen.md, "Long texts of a song"). Beside the cover, the song has up to two
 * lines. A text that still does not fit gets a little smaller, but stays readable from the driver's seat, and then
 * ends with "…". Each text starts at the side of its own language: an Arabic title at the right, also on an English page.
 */
@Composable
private fun SongTexts(card: SongCard, gap: Int) {
    val units = CarUi.units
    val colors = CarUi.colors
    Column {
        card.title?.let {
            val size = units.pick(if (startsRightToLeft(it)) 46f else 50f, 42f)
            CarText(
                it, CarType.title(size).forText(it, latinLine = 1.12f, latinSpacing = -0.015f), colors.text, Modifier.fillMaxWidth(),
                maxLines = units.pick(2, 1), align = sideOf(it), smallest = units.pick(42f, 34f) / size,
            )
        }
        if (card.title != null && card.artist != null) Spacer(Modifier.height(gap.dp))
        card.artist?.let {
            val size = units.pick(36f, 32f)
            CarText(
                it, CarType.text(size).forText(it, latinLine = 1.25f), colors.text, Modifier.fillMaxWidth(),
                align = sideOf(it), smallest = units.pick(30f, 28f) / size,
            )
        }
    }
}

/**
 * The line of a style for [text] itself: a song can be Arabic on an English page, and English on an Arabic one.
 * Arabic letters need a higher line and no letter spacing. Under the cover of the narrow layout the line is lower, so
 * the artist keeps its distance from the progress line.
 */
@Composable
private fun TextStyle.forText(text: String, latinLine: Float, latinSpacing: Float = 0f): TextStyle =
    if (startsRightToLeft(text)) copy(lineHeight = CarUi.units.pick(1.45f, 1.3f).em, letterSpacing = 0.em)
    else copy(lineHeight = latinLine.em, letterSpacing = latinSpacing.em)

private fun sideOf(text: String) = if (startsRightToLeft(text)) TextAlign.Right else TextAlign.Left

/** The style of both times. They are digits, so their line is the same in every language. */
@Composable
private fun timeStyle() = CarType.text(28f).copy(lineHeight = 1.25.em)

/**
 * The progress line with both times. It never mirrors. Only this part changes while a song plays, and only while the
 * card [moves]: a hidden card runs no timer.
 */
@Composable
private fun Progress(card: SongCard, paint: CardPaint, moves: Boolean, modifier: Modifier) {
    val length = card.durationMs ?: return
    val now = remember { mutableLongStateOf(AaCarData.nowMs()) }
    LaunchedEffect(card, moves) {
        now.longValue = AaCarData.nowMs()
        // A paused song stands still, so nothing is drawn again for it.
        while (card.playing && moves) {
            delay(PROGRESS_STEP_MS)
            now.longValue = AaCarData.nowMs()
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(modifier.fillMaxWidth()) {
            // The clock is read while drawing: a new value draws the line again and builds no part of the card again.
            Box(
                Modifier.fillMaxWidth().height(8.dp).drawBehind {
                    val round = CornerRadius(size.height / 2)
                    drawRoundRect(paint.track, cornerRadius = round)
                    val played = size.width * (card.progressAt(now.longValue) ?: 0f)
                    // A line shorter than its own height would not be round.
                    if (played > 0) drawRoundRect(paint.accent, size = Size(maxOf(played, size.height), size.height), cornerRadius = round)
                },
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                PlayedTime(card, now, paint.text2)
                CarText(songTime(length), timeStyle(), paint.text2)
            }
        }
    }
}

/** The played time. It is built again only when its text changes, once a second. */
@Composable
private fun PlayedTime(card: SongCard, now: LongState, color: Color) {
    val text by remember(card) { derivedStateOf { songTime(card.positionAt(now.longValue)) } }
    CarText(text, timeStyle(), color)
}

@Composable
private fun NothingPlays(modifier: Modifier, keys: MusicKeys) {
    val units = CarUi.units
    val colors = CarUi.colors
    Column(
        modifier.background(colors.card).padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CarText(stringResource(R.string.music_nothing_plays), CarType.title(units.pick(52f, 42f)), colors.text, align = TextAlign.Center)
        Spacer(Modifier.height(14.dp))
        CarText(stringResource(R.string.music_nothing_plays_hint), CarType.text(units.pick(34f, 28f)), colors.text2, align = TextAlign.Center)
        Spacer(Modifier.height(44.dp))
        MusicButtons(
            keys, R.drawable.ic_play_arrow,
            play = units.pick(168, 128), playIconSize = units.pick(100, 76), side = units.pick(116, 102), gap = units.pick(56, 18),
        )
    }
}

/** The corner of every card, in units. */
internal const val CARD_CORNER = 40

/** The side of the small picture that gives the colours of a cover. */
private const val COLOR_SIDE = 48

/**
 * How often the progress is drawn again. The line of a song of three minutes moves by one pixel in about 0.3 s, and
 * the played time changes once a second. The car's encoder sends each new picture, so more would only cost data.
 */
private const val PROGRESS_STEP_MS = 500L

/** How long "no song" waits when the card shows again. A cover of a recorded drive was decoded in less time. */
private const val FIRST_WAIT_MS = 400L
