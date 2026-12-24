package io.github.mohammedelsayedahmed.hopscreen.aa

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.RequiresApi
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.CarLinkEdge
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.LogCategory
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.PhoneAudioTracker.Companion.MODE_ASSISTANT_CONVERSATION

/**
 * Rescues "Hey Google" on a locked phone (#204, AgDR-0024). There the phone's own assistant can take
 * the request, stop after about 2 s, and leave Android Auto without a word. This watches the audio
 * mode for such a start and then sends the voice key, so that Android Auto's assistant opens.
 *
 * The sign is `MODE_ASSISTANT_CONVERSATION`, which exists from Android 16 QPR2 on. Older versions never
 * report it, so nothing happens there. It runs while a car link is up, and needs no permission.
 * [LockedAssistantRules] decides; this class only listens, waits and sends.
 */
@SuppressLint("StaticFieldLeak") // It keeps only the application context, which lives as long as the process.
internal object LockedAssistantWatch {
    private val rules = LockedAssistantRules()
    private val handler = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var logger: DiagnosticLogger? = null
    private var modeListener: Any? = null
    private val decide = Runnable { decide() }

    fun start(context: Context) {
        if (app != null) return
        app = context.applicationContext
        logger = DiagnosticLogger(context.applicationContext, "assistant", LogCategory.AUDIO)
        ConnectionStateHolder.addListener(
            CarLinkEdge { event ->
                handler.post {
                    when (event) {
                        CarLinkEdge.Event.LINK_UP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) listen()
                        CarLinkEdge.Event.CAR_ATTACHED -> Unit
                        CarLinkEdge.Event.LINK_DOWN -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) stopListening()
                            handler.removeCallbacks(decide)
                            rules.stopped(now())?.let(::write)
                        }
                    }
                }
            },
        )
    }

    /** Android Auto asked to open or close the microphone. Any thread. */
    fun onMicrophoneRequest() = rules.microphoneRequest(now())

    /** A voice key went out to Android Auto, from any source. Any thread. */
    fun onKeySent() = rules.keySent(now())

    /** The phone's audio mode changed. Main thread. The debug trigger calls it too. */
    fun onMode(mode: Int) {
        val context = app ?: return
        if (mode == MODE_ASSISTANT_CONVERSATION) {
            handler.removeCallbacks(decide)
            rules.started(now(), locked(context))?.let(::write)
        } else if (rules.ended(now())) {
            handler.postDelayed(decide, LockedAssistantRules.SETTLE_MS)
        }
    }

    private fun decide() {
        val context = app ?: return
        val probe = AaSessionProbe.active
        val mode = context.getSystemService(AudioManager::class.java)?.mode ?: AudioManager.MODE_NORMAL
        val verdict = rules.decide(
            now(),
            LockedAssistantRules.Phone(
                locked = locked(context),
                // The mode does not show a call that rings silently; Android Auto's call state does.
                call = mode !in setOf(AudioManager.MODE_NORMAL, MODE_ASSISTANT_CONVERSATION) || probe?.callInProgress == true,
                androidAutoOnCar = probe?.showsPicture == true && ConnectionStateHolder.snapshot.carShowsPicture,
            ),
        ) ?: return
        write(verdict)
        if (verdict.sendKey) AaSessionProbe.requestAssistant(context, "locked phone")
    }

    private fun write(verdict: LockedAssistantRules.Verdict) {
        logger?.log(verdict.line)
    }

    private fun now() = SystemClock.elapsedRealtime()

    /** True while the lock screen is on, also when the assistant shows on top of it. */
    private fun locked(context: Context) = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    @RequiresApi(Build.VERSION_CODES.S)
    private fun listen() {
        if (modeListener != null) return
        val context = app ?: return
        val listener = AudioManager.OnModeChangedListener(::onMode)
        runCatching { context.getSystemService(AudioManager::class.java).addOnModeChangedListener(context.mainExecutor, listener) }
            .onSuccess { modeListener = listener }
            .onFailure { logger?.log("the watch for the phone's assistant failed: ${it.javaClass.simpleName}") }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun stopListening() {
        val listener = modeListener as? AudioManager.OnModeChangedListener ?: return
        modeListener = null
        runCatching { app?.getSystemService(AudioManager::class.java)?.removeOnModeChangedListener(listener) }
    }
}

/**
 * The rules of [LockedAssistantWatch], free of Android calls so they can be unit-tested with made-up
 * times. All times are milliseconds of one clock that never goes back. Each start of the phone's
 * assistant gives exactly one [Verdict]. Thread-safe: the microphone requests come from another thread.
 */
internal class LockedAssistantRules {

    /** What is true when the wait after the end is over. */
    data class Phone(val locked: Boolean, val call: Boolean, val androidAutoOnCar: Boolean)

    /** Whether to send the voice key now, and the log line that says why. */
    data class Verdict(val sendKey: Boolean, val line: String)

    private class Conversation(val startedAt: Long, val locked: Boolean, var endedAt: Long? = null)

    private var current: Conversation? = null
    private var microphoneAt: Long? = null
    private var keyAt: Long? = null

    /** The phone's assistant started. Returns the verdict on an earlier start that was still in its wait. */
    @Synchronized
    fun started(at: Long, locked: Boolean): Verdict? {
        val earlier = current
        if (earlier != null && earlier.endedAt == null) return null // It still runs.
        current = Conversation(at, locked)
        return earlier?.let { nothing(it, at, "it started again ${at - (it.endedAt ?: at)} ms after its end") }
    }

    /** The phone's assistant ended. True when [decide] must be called [SETTLE_MS] later. */
    @Synchronized
    fun ended(at: Long): Boolean {
        val conversation = current?.takeIf { it.endedAt == null } ?: return false
        conversation.endedAt = at
        return true
    }

    /** Android Auto sent a microphone request, to open or to close. */
    @Synchronized
    fun microphoneRequest(at: Long) {
        microphoneAt = at
    }

    /** The voice key went out to Android Auto, from any source. */
    @Synchronized
    fun keySent(at: Long) {
        keyAt = at
    }

    /** The wait after the end is over. Null when there is nothing to decide. */
    @Synchronized
    fun decide(at: Long, phone: Phone): Verdict? {
        val conversation = current ?: return null
        val length = (conversation.endedAt ?: return null) - conversation.startedAt
        current = null
        val reason = when {
            !conversation.locked || !phone.locked -> "the phone is not locked"
            length >= MAX_LENGTH_MS -> "it did not stop early"
            else -> microphoneReason(conversation)
                ?: when {
                    phone.call -> "there is a phone call"
                    !phone.androidAutoOnCar -> "the car does not show Android Auto"
                    else -> keyAt?.takeIf { at - it <= KEY_GAP_MS }?.let { "the last voice key is only ${at - it} ms old" }
                }
        }
        return if (reason != null) nothing(conversation, at, reason) else
            Verdict(true, head(conversation, at) + ": sending the voice key, Android Auto did not ask for the microphone")
    }

    /** The car link went down: the verdict on a start that is not decided yet. */
    @Synchronized
    fun stopped(at: Long): Verdict? {
        val conversation = current ?: return null
        current = null
        return nothing(conversation, at, "the car link went down")
    }

    private fun microphoneReason(conversation: Conversation): String? {
        val after = (microphoneAt ?: return null) - conversation.startedAt
        return when {
            after >= 0 -> "Android Auto used the microphone $after ms after the start"
            -after <= ANDROID_AUTO_TALK_MS -> "Android Auto used the microphone ${-after} ms before the start"
            else -> null
        }
    }

    private fun nothing(conversation: Conversation, at: Long, reason: String) =
        Verdict(false, head(conversation, at) + ": nothing sent, $reason")

    private fun head(conversation: Conversation, at: Long) =
        "the phone's assistant ran ${(conversation.endedAt ?: at) - conversation.startedAt} ms, " +
            "phone ${if (conversation.locked) "locked" else "unlocked"} at the start"

    companion object {
        /** A phone assistant that runs this long did its work. The logged failure lasted 2.1 s. */
        const val MAX_LENGTH_MS = 4_000L

        /**
         * The wait between the end of the phone's assistant and the key. In the drive logs, a new start or a
         * microphone request came at most 62 ms after an end, so 400 ms leaves room for it. The wait also gives
         * the assistant's window time to close: while it is on top, Android mutes Hopscreen's microphone.
         */
        const val SETTLE_MS = 400L

        /**
         * The mode is also on while Android Auto's own assistant speaks, with no new microphone request. In the
         * drive logs, such a start came up to 11 s after the last request. A key there would cut the answer off.
         */
        const val ANDROID_AUTO_TALK_MS = 30_000L

        /** At most one key in this time, so a key that starts nothing cannot repeat itself. */
        const val KEY_GAP_MS = 10_000L
    }
}
