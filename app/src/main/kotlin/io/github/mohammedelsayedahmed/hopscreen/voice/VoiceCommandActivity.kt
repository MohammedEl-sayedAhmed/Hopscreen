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
import io.github.mohammedelsayedahmed.hopscreen.service.LockScreenAccess
import io.github.mohammedelsayedahmed.hopscreen.service.UsbLinkForegroundService

/**
 * Answers the car's voice button (#141, AgDR-0023). It shows nothing: it sends the voice key to Android
 * Auto and closes. [VoiceButton] turns it on only while a car session runs.
 *
 * When the link service has no microphone (it started on a locked phone), Android Auto would hear
 * silence. Only then does this activity show over the lock screen for a moment, because Android gives
 * a service the microphone only while the app has a visible screen.
 *
 * While it is on, any app on the phone can start it. So it does nothing else, and it logs nothing from the
 * intent. The log only says if the sender is Android's Bluetooth app.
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
        val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        val screenOn = getSystemService(PowerManager::class.java)?.isInteractive == true
        var access = ""
        val plan = VoiceDecisions.plan(VoiceButton.isSetup(intent), session, mic, covered = locked || !screenOn) {
            LockScreenAccess.state(this).also { access = " showOnLockScreen=${it.logName}" }
        }
        log.log("voice button: fromBluetooth=${VoiceButton.fromBluetoothApp(this)} locked=$locked screenOn=$screenOn session=$session microphone=$mic$access -> $plan")
        when (plan) {
            PressPlan.SETUP_CHECK -> {
                VoiceButton.hopscreenChosen()
                finish()
            }
            PressPlan.SEND_KEY -> sendKey()
            PressPlan.NO_SESSION -> endWithoutSession()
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
     * Android refuses the microphone until then. So it asks again until the app stays on top. If the
     * phone does not show it, [giveUp] ends the wait.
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
        sendKey()
    }

    private fun sendKey() {
        when (AaSessionProbe.requestAssistant(this, "wheel")) {
            // IGNORED is the same press again: the assistant is opening.
            AssistantResult.SENT, AssistantResult.IGNORED -> finish()
            AssistantResult.NO_SESSION, AssistantResult.FAILED -> endWithoutSession()
        }
    }

    private fun endWithoutSession() {
        VoiceButton.pressedWithoutSession(this)
        finish()
    }

    private companion object {
        /** The car waits 5 s for an answer, and the driver starts to speak well before that. */
        const val MIC_TIMEOUT_MS = 1_500L

        const val TOP_CHECK_MS = 50L
    }
}
