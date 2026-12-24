package io.github.mohammedelsayedahmed.hopscreen.voice

import android.app.Activity
import android.app.KeyguardManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import io.github.mohammedelsayedahmed.hopscreen.aa.AaSessionProbe
import io.github.mohammedelsayedahmed.hopscreen.aa.AssistantResult
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.service.UsbLinkForegroundService

/**
 * Answers the car's voice button (#141, AgDR-0023). It shows nothing. With an Android Auto session it
 * sends the voice key and closes; without one it gives the request to the phone's own voice app.
 *
 * When the link service has no microphone (it started on a locked phone), Android Auto would hear
 * silence. Only then does this activity show over the lock screen for a moment, because Android gives
 * a service the microphone only while the app has a visible screen.
 *
 * Any app on the phone can start it, so it does nothing else, and it logs nothing from the intent.
 */
class VoiceCommandActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var log: DiagnosticLogger
    private var startedAt = 0L

    /** True from the start of a [PressPlan.MICROPHONE_FIRST] press until its key goes out. */
    private var waiting = false
    private var asking = false
    private val askAgain = Runnable { askWhenOnTop() }
    private val giveUp = Runnable { finishPress("no answer") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        log = VoiceButton.logger(this)
        // Android makes the activity again after it ended the process: that press is over.
        if (savedInstanceState != null) return finish()
        startedAt = SystemClock.elapsedRealtime()

        val session = AaSessionProbe.takesKeys
        val mic = UsbLinkForegroundService.microphone(this)
        val plan = VoiceDecisions.plan(VoiceButton.isSetup(intent), session, mic)
        val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        val screenOn = getSystemService(PowerManager::class.java)?.isInteractive == true
        log.log("voice button: locked=$locked screenOn=$screenOn session=$session microphone=$mic -> $plan")
        when (plan) {
            PressPlan.SETUP_CHECK -> {
                VoiceButton.hopscreenChosen()
                finish()
            }
            PressPlan.SEND_KEY -> sendKeyOrPassOn()
            PressPlan.PASS_ON -> passOn()
            PressPlan.MICROPHONE_FIRST -> {
                waiting = true
                if (locked || !screenOn) {
                    setShowWhenLocked(true)
                    setTurnScreenOn(true)
                }
                // The key goes out in any case: the driver may at least see the assistant open.
                handler.postDelayed(giveUp, MIC_TIMEOUT_MS)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Not at once: behind the lock screen, the first resume lasts a few milliseconds only.
        if (waiting) checkTopSoon()
    }

    /**
     * Behind the lock screen, the activity resumes, pauses and resumes again before its window shows, and
     * Android refuses the microphone until then. So it asks again until the app stays on top. On a Xiaomi
     * phone whose "Show on Lock screen" is off it never shows, and [giveUp] ends the press.
     */
    private fun askWhenOnTop() {
        if (!waiting || asking) return
        if (!UsbLinkForegroundService.appOnTop()) return checkTopSoon()
        asking = true
        UsbLinkForegroundService.addMicrophone(this) { answer ->
            asking = false
            when (answer) {
                MicAnswer.ADDED -> finishPress("added")
                MicAnswer.REFUSED -> finishPress("refused")
                MicAnswer.NOT_ON_TOP -> checkTopSoon()
            }
        }
    }

    private fun checkTopSoon() {
        handler.removeCallbacks(askAgain)
        handler.postDelayed(askAgain, TOP_CHECK_MS)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun finishPress(microphone: String) {
        if (!waiting) return
        waiting = false
        handler.removeCallbacks(giveUp)
        log.log("voice button: microphone $microphone after ${SystemClock.elapsedRealtime() - startedAt} ms, visible=${UsbLinkForegroundService.appOnTop()}")
        sendKeyOrPassOn()
    }

    private fun sendKeyOrPassOn() {
        when (AaSessionProbe.requestAssistant(this, "wheel")) {
            // IGNORED is the same press again: the assistant is opening.
            AssistantResult.SENT, AssistantResult.IGNORED -> finish()
            AssistantResult.NO_SESSION, AssistantResult.FAILED -> passOn()
        }
    }

    private fun passOn() {
        log.log("voice button: ${VoiceButton.passOn(this, intent)}")
        finish()
    }

    private companion object {
        /** The car waits 5 s for an answer, and the driver starts to speak well before that. */
        const val MIC_TIMEOUT_MS = 1_500L

        const val TOP_CHECK_MS = 50L
    }
}
