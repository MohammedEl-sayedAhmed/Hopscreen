package io.github.mohammedelsayedahmed.hopscreen.aa

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The song of the current Android Auto session. A text, the cover, a length or a position that is not known is null.
 * [positionAt] moves the progress bar, so the value stays the same while a song just plays.
 */
data class CarSong(
    val title: String?,
    val artist: String?,
    val album: String?,
    val cover: ImageBitmap?,
    /** [AaStatusLog.Music.PAUSED] also stands for a state that is not known. */
    val state: AaStatusLog.Music,
    val durationMs: Long?,
    /** The position at [positionAtMs], a time of [AaCarData.nowMs]. A screen uses [positionAt]. */
    val positionMs: Long?,
    val positionAtMs: Long,
) {
    /** The position at [nowMs], a time of [AaCarData.nowMs]. */
    fun positionAt(nowMs: Long): Long? = runningPosition(nowMs)?.let { if (durationMs == null) it else minOf(it, durationMs) }

    /** [positionAt] without the end of the song, to compare with the position that the phone sends. */
    internal fun runningPosition(nowMs: Long): Long? =
        positionMs?.let { if (state == AaStatusLog.Music.PLAYING) it + (nowMs - positionAtMs) else it }

    /** Only the state: the song must not reach a log. */
    override fun toString() = "CarSong($state)"
}

/** One call. [name] and [number] are null when the phone sends none. */
data class CarCall(
    val state: State,
    val name: String?,
    val number: String?,
    /** When the call began to run, a time of [AaCarData.nowMs]; null before that. */
    val startedAtMs: Long?,
) {
    /** [MUTED] is a running call with the microphone off. [UNKNOWN] is state 0, or one that the sources do not name. */
    enum class State { RINGING, ACTIVE, ON_HOLD, CONFERENCE, MUTED, UNKNOWN }

    /** Only the state: the caller must not reach a log. */
    override fun toString() = "CarCall($state)"
}

/**
 * The song and the calls that Android Auto sends, for a screen of ours in the car (#242).
 *
 * A screen asks by collecting [song] or [calls] (`collectAsState()` in Compose) and stops asking when it stops
 * collecting. While nobody collects, nothing is decoded and both are empty. The session keeps only the last message of
 * each kind as it came, because Android Auto sends a song once: a screen that opens in the middle of a song needs it.
 * It also keeps the calls that a screen has shown, with name, number and start time, until the last call ends.
 *
 * Personal data: this class and its readers have no logger, and no `toString()` here shows a text. Everything is in
 * memory only and is gone when the session ends.
 */
class AaCarData internal constructor(
    scope: CoroutineScope,
    private val decodeCover: (data: ByteArray, offset: Int, length: Int) -> ImageBitmap?,
    private val settleMs: Long = SETTLE_MS,
) {
    private val rawSong = MutableStateFlow<RawSong?>(null)
    private val rawCalls = MutableStateFlow<RawCalls?>(null)
    private var current: Session? = null

    /** The song; null when there is no session or nothing is known yet. */
    val song: StateFlow<CarSong?> = readSongs().stateIn(scope, WHILE_ASKED, null)

    /** The calls that ring, run or wait, in the order of the phone; empty when there is none. */
    val calls: StateFlow<List<CarCall>> = readCalls().stateIn(scope, WHILE_ASKED, emptyList())

    private fun readSongs(): Flow<CarSong?> = flow {
        val reader = SongReader()
        rawSong.collect { raw ->
            // A song change is a burst of messages. Wait for its end, but not after the end of the session. A new
            // session can follow so fast that no empty value is seen between the two.
            if (raw != null && reader.mayBeSongChange(raw)) withTimeoutOrNull(settleMs) { rawSong.first { it?.covers !== raw.covers } }
            val now = rawSong.value
            val song = reader.read(now)
            // The decoding of a cover can take longer than its session.
            emit(song.takeIf { rawSong.value?.covers === now?.covers })
        }
    }

    private fun readCalls(): Flow<List<CarCall>> = flow {
        rawCalls.collect { emit(it?.reader?.read(it.message) ?: emptyList()) }
    }

    /** A new session. It takes the place of an older one that has not ended yet. */
    internal fun start(): Session = synchronized(this) {
        rawSong.value = null
        rawCalls.value = null
        Session().also { current = it }
    }

    /** One connection to Android Auto. */
    internal inner class Session {
        private val covers = CoverCache(decodeCover)
        private var callReader = CallReader()

        /** Keeps [body] if it is about the song or the calls. It reads no personal data and never waits for a reader. */
        fun onMessage(channelId: Int, messageId: Int?, body: ByteArray) {
            val isMedia = channelId == AaServiceDiscovery.CHANNEL_MEDIA_PLAYBACK_STATUS
            when {
                isMedia && messageId == AaStatusLog.MSG_PLAYBACK_METADATA -> ifCurrent {
                    rawSong.value = RawSong(covers, metadata = RawMessage(body, nowMs()), status = rawSong.value?.status)
                }
                isMedia && messageId == AaStatusLog.MSG_PLAYBACK_STATUS -> ifCurrent {
                    rawSong.value = RawSong(covers, metadata = rawSong.value?.metadata, status = RawMessage(body, nowMs()))
                }
                channelId == AaServiceDiscovery.CHANNEL_PHONE_STATUS && messageId == AaStatusLog.MSG_PHONE_STATUS -> ifCurrent {
                    // The next call can be the same person again: it must not get the start time of this one.
                    if (AaStatusLog.callStates(body)?.all { it == AaStatusLog.CALL_INACTIVE } == true) callReader = CallReader()
                    rawCalls.value = RawCalls(callReader, RawMessage(body, nowMs()))
                }
            }
        }

        /** Forgets everything of this session. */
        fun end() = ifCurrent {
            current = null
            rawSong.value = null
            rawCalls.value = null
        }

        /** Runs [change] only for the current session, so an old one that ends late cannot touch the new one. */
        private fun ifCurrent(change: () -> Unit) = synchronized(this@AaCarData) { if (current === this) change() }
    }

    companion object {
        /**
         * From the first message of a song change to the new value. In recorded drives, a new song often came first
         * with a small picture, and up to 0.5 s later with the real one.
         */
        private const val SETTLE_MS = 500L

        /** Read only while somebody collects, and empty again at once after that. */
        private val WHILE_ASKED = SharingStarted.WhileSubscribed(stopTimeoutMillis = 0, replayExpirationMillis = 0)

        /** The clock of [CarSong.positionAt] and [CarCall.startedAtMs]. It is not the time of day. */
        fun nowMs(): Long = System.nanoTime() / 1_000_000

        /** The data of the app's Android Auto session. */
        val shared: AaCarData by lazy { AaCarData(CoroutineScope(SupervisorJob() + Dispatchers.Default), AaCoverDecoder::decode) }
    }
}
