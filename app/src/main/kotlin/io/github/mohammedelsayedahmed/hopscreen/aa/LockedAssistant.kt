package io.github.mohammedelsayedahmed.hopscreen.aa

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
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
            LockedAssistantRules.Phone(
                locked = locked(context),
                screenOn = context.getSystemService(PowerManager::class.java)?.isInteractive == true,
                // The message about a new start can still be on its way.
                assistantTalks = mode == MODE_ASSISTANT_CONVERSATION,
                // The mode does not show a call that rings silently; Android Auto's call state does.
                call = mode !in setOf(AudioManager.MODE_NORMAL, MODE_ASSISTANT_CONVERSATION) || probe?.callInProgress == true,
                androidAutoOnCar = probe?.showsPicture == true && ConnectionStateHolder.snapshot.carShowsPicture,
                // The wheel button shares this key, so its press counts too.
                lastKeyAgeMs = AaSessionProbe.assistantKey.msSinceLastKey(),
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
 * times. All times are milliseconds of one clock that never goes back. Thread-safe: the microphone
 * requests come from another thread.
 *
 * An assistant can turn the mode off and on again inside one talk. So a run that begins inside the wait
 * belongs to the same talk, and the rules judge the whole talk, from its first start. Each run still gives
 * exactly one [Verdict]. In doubt nothing is sent: for a driver, a wrong key is worse than a missed one.
 */
internal class LockedAssistantRules {

    /**
     * What is true when the wait after the end is over. [assistantTalks]: the audio mode of an assistant is
     * on again. [lastKeyAgeMs] is null when no voice key went out yet.
     */
    data class Phone(
        val locked: Boolean,
        val screenOn: Boolean,
        val assistantTalks: Boolean,
        val call: Boolean,
        val androidAutoOnCar: Boolean,
        val lastKeyAgeMs: Long?,
    )

    /** Whether to send the voice key now, and the log line that says why. */
    data class Verdict(val sendKey: Boolean, val line: String)

    /** One talk. [startedAt] and [locked] are those of its first run, [endedAt] is the end of its last run. */
    private class Talk(val startedAt: Long, val locked: Boolean, var endedAt: Long? = null, var runs: Int = 1)

    private var current: Talk? = null
    private var microphoneAt: Long? = null

    /** The end of the last talk that did its work, see [markWork]. */
    private var workedUntil: Long? = null

    /** The phone's assistant started. Returns the verdict on a run of the same talk that was still in its wait. */
    @Synchronized
    fun started(at: Long, locked: Boolean): Verdict? {
        val talk = current
        if (talk == null) {
            current = Talk(at, locked)
            return null
        }
        val endedAt = talk.endedAt ?: return null // It still runs.
        return goesOn(talk, "it started again ${at - endedAt} ms after its end")
    }

    /** The phone's assistant ended. True when [decide] must be called [SETTLE_MS] later. */
    @Synchronized
    fun ended(at: Long): Boolean {
        val talk = current?.takeIf { it.endedAt == null } ?: return false
        talk.endedAt = at
        return true
    }

    /** Android Auto sent a microphone request, to open or to close. */
    @Synchronized
    fun microphoneRequest(at: Long) {
        microphoneAt = at
    }

    /** The wait after the end is over. Null when there is nothing to decide. */
    @Synchronized
    fun decide(phone: Phone): Verdict? {
        val talk = current ?: return null
        val endedAt = talk.endedAt ?: return null
        if (phone.assistantTalks) return goesOn(talk, "an assistant talks again")
        current = null
        val work = markWork(talk, endedAt)
        val reason = when {
            !talk.locked || !phone.locked -> "the phone is not locked"
            work != null -> work
            phone.call -> "there is a phone call"
            !phone.screenOn -> "the phone's screen is off"
            !phone.androidAutoOnCar -> "the car does not show Android Auto"
            else -> phone.lastKeyAgeMs?.takeIf { it <= KEY_GAP_MS }?.let { "the last voice key is only $it ms old" }
        }
        return if (reason != null) nothing(talk, endedAt, reason) else
            Verdict(true, head(talk, endedAt) + ": sending the voice key, Android Auto did not ask for the microphone")
    }

    /** The car link went down: the verdict on a talk that is not decided yet. */
    @Synchronized
    fun stopped(at: Long): Verdict? {
        val talk = current ?: return null
        current = null
        markWork(talk, talk.endedAt ?: at)
        return nothing(talk, at, "the car link went down")
    }

    /** The talk has one more run. Returns the verdict on the run before it. */
    private fun goesOn(talk: Talk, reason: String): Verdict {
        val verdict = nothing(talk, talk.endedAt ?: talk.startedAt, reason)
        talk.endedAt = null
        talk.runs++
        return verdict
    }

    /**
     * Why [talk], which ended at [endedAt], was no failed request: it was long, or Android Auto's assistant
     * was in use, or it follows such a talk. Null when it can be the failure. The [ANDROID_AUTO_TALK_MS] then
     * count again from its end. But a talk that only follows moves them only within [SAME_ANSWER_MS]. Later it
     * can be a driver who tries again, and each try would delay the rescue.
     */
    private fun markWork(talk: Talk, endedAt: Long): String? {
        val microphoneAfter = microphoneAt?.let { it - talk.startedAt }
        val reason = when {
            endedAt - talk.startedAt >= MAX_LENGTH_MS -> "it did not stop early"
            microphoneAfter != null && microphoneAfter >= 0 ->
                "Android Auto used the microphone $microphoneAfter ms after the start"
            microphoneAfter != null && -microphoneAfter <= ANDROID_AUTO_TALK_MS ->
                "Android Auto used the microphone ${-microphoneAfter} ms before the start"
            else -> null
        }
        if (reason != null) {
            workedUntil = endedAt
            return reason
        }
        val sinceWork = talk.startedAt - (workedUntil ?: return null)
        if (sinceWork > ANDROID_AUTO_TALK_MS) return null
        if (sinceWork <= SAME_ANSWER_MS) workedUntil = endedAt
        return "an assistant did its work until $sinceWork ms before the start"
    }

    private fun nothing(talk: Talk, at: Long, reason: String) = Verdict(false, head(talk, at) + ": nothing sent, $reason")

    /** The length counts from the first start of the talk, with the short gaps between its runs. */
    private fun head(talk: Talk, at: Long) =
        "the phone's assistant ran ${(talk.endedAt ?: at) - talk.startedAt} ms" +
            (if (talk.runs > 1) " in ${talk.runs} runs" else "") +
            ", phone ${if (talk.locked) "locked" else "unlocked"} at the start"

    companion object {
        /** A talk that lasts this long did its work. The logged failure lasted 2.1 s. */
        const val MAX_LENGTH_MS = 4_000L

        /**
         * The wait between the end of the phone's assistant and the key. In the drive logs, 5 of 15 starts came
         * 46 to 187 ms after an end, and all others 4.2 s or later. So 400 ms finds the runs of one talk. The
         * wait also gives the assistant's window time to close: while it is on top, Android mutes Hopscreen's
         * microphone.
         */
        const val SETTLE_MS = 400L

        /**
         * The mode is also on while Android Auto's own assistant speaks, with no new microphone request. In the
         * drive logs, such a start came up to 11 s after the last request. A key there would cut the answer off.
         * An answer can last longer than this, so the time also counts from the end of a talk that did its work.
         */
        const val ANDROID_AUTO_TALK_MS = 30_000L

        /**
         * A talk that begins this soon after a talk that did its work goes on with the same answer. In the drive
         * logs, the runs of one answer came at most 187 ms after an end, and a new request 4.2 s or later.
         */
        const val SAME_ANSWER_MS = 2_000L

        /** At most one key in this time, so a key that starts nothing cannot repeat itself. */
        const val KEY_GAP_MS = 10_000L
    }
}
