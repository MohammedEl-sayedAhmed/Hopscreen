package io.github.mohammedelsayedahmed.hopscreen

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.service.AttachEvents
import io.github.mohammedelsayedahmed.hopscreen.service.AttachStartPlan
import io.github.mohammedelsayedahmed.hopscreen.service.LinkServiceStart
import io.github.mohammedelsayedahmed.hopscreen.service.LinkServiceStarter
import io.github.mohammedelsayedahmed.hopscreen.service.LockScreenAccess
import io.github.mohammedelsayedahmed.hopscreen.service.UsbLinkForegroundService

/**
 * Where Android sends the car's USB attach (#158). The screen has no content: it starts the car
 * session, opens Home as the attach did before, and closes.
 *
 * The screen closes itself, so each plug-in launches a new instance. Android lets an app start a
 * foreground service for 10 s after it launched a new activity of the app, while app switches are
 * allowed. The old attach went to the running MainActivity (`onNewIntent`), which does not count.
 *
 * Behind the lock screen, Android 12 and later can still refuse the start (#145). The screen then shows over
 * the lock screen and turns the screen on, so that the app counts as in front, and makes the kept
 * start again ([AttachStartPlan]). It is see-through, so the lock screen's wallpaper shows for that
 * moment. Home must not show on a locked phone, so the screen then closes without opening it.
 * A phone can ignore the request to show over the lock screen ([LockScreenAccess]). The screen then stays
 * behind the lock screen, and the start is made when it is in front after the unlock. It closes when the
 * cable goes out, so that the next plug-in launches a new instance.
 *
 * A screen that Android restores with an old plug-in starts nothing ([AttachEvents]).
 */
class CableAttachActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private val log by lazy { DiagnosticLogger(applicationContext, "service") }
    private val events = AttachEvents()

    /** When the screen asked to show over the lock screen; 0 until it asks. */
    private var overLockSince = 0L

    /** When this screen first saw, over the lock screen, that no cable start waits; 0 until then. */
    private var madeSince = 0L

    /** True once the screen stopped asking for the start and only waits for the unlock. */
    private var waitsForUnlock = false
    private val retryTick = Runnable { if (waitsForUnlock) follow() else tryAgain("timed try") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (events.created(restored = savedInstanceState != null)) onAttach(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        events.newIntent()
        onAttach(intent)
    }

    override fun onResume() {
        super.onResume()
        if (events.closesAtResume()) {
            log.log("attach screen: Android restored the screen with an old plug-in -- nothing to start")
            finish()
            return
        }
        // The starter tried again when this screen resumed (an app screen in front).
        if (overLockSince > 0) follow()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Focus means that the window shows: over the lock screen, the app is now in front.
        if (hasFocus && overLockSince > 0) tryAgain()
    }

    override fun onDestroy() {
        handler.removeCallbacks(retryTick)
        super.onDestroy()
    }

    private fun onAttach(intent: Intent?) {
        val serviceIntent = sessionIntent(intent)
        if (serviceIntent == null) {
            finish()
            return
        }
        log.log("cable plugged in: locked=${phoneLocked()}, show on the lock screen: ${LockScreenAccess.state(this).logName}")
        madeSince = 0L
        // A waiting screen does not show over the lock screen any more, so it asks again for a new plug-in.
        if (waitsForUnlock) overLockSince = 0L
        waitsForUnlock = false
        LinkServiceStarter.start(this, LinkServiceStart.Kind.CABLE, serviceIntent)
        follow()
    }

    /** The service intent for a plug-in event, or null when there is nothing to start. */
    private fun sessionIntent(intent: Intent?): Intent? {
        if (intent?.action != UsbManager.ACTION_USB_ACCESSORY_ATTACHED) return null
        // The screen is not in recents. If a launcher still opens it from there, the event is an old one.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        @Suppress("DEPRECATION")
        val accessory = intent.getParcelableExtra<UsbAccessory>(UsbManager.EXTRA_ACCESSORY) ?: return null
        return Intent(this, UsbLinkForegroundService::class.java)
            .setAction(UsbLinkForegroundService.ACTION_START_SESSION)
            .putExtra(UsbManager.EXTRA_ACCESSORY, accessory)
            .putExtra(UsbLinkForegroundService.EXTRA_ATTACHED_AT, SystemClock.elapsedRealtime())
    }

    /** Lets the starter make the kept start again, and lets the service ask for a missing microphone type. */
    private fun tryAgain(trigger: String = HopscreenApplication.SCREEN_IN_FRONT) {
        HopscreenApplication.screenShows(trigger)
        follow()
    }

    private fun follow() {
        handler.removeCallbacks(retryTick)
        if (isFinishing) return
        val now = SystemClock.elapsedRealtime()
        val waited = if (overLockSince > 0) now - overLockSince else 0L
        val kept = LinkServiceStarter.cableStartKept(this)
        if (!kept && overLockSince > 0 && madeSince == 0L) {
            madeSince = now
            // The starter's line before this one says whether the start was made or dropped.
            log.log("attach screen: no cable start waits ${waited}ms after the screen asked to show over the lock screen")
        }
        val sinceMade = now - madeSince
        when (AttachStartPlan.next(kept, overLockSince > 0, phoneLocked(), waited, sinceMade)) {
            AttachStartPlan.Step.DONE -> close()
            AttachStartPlan.Step.HOLD -> handler.postDelayed(retryTick, AttachStartPlan.HOLD_MS - sinceMade)
            AttachStartPlan.Step.SHOW_OVER_LOCK_SCREEN -> {
                overLockSince = SystemClock.elapsedRealtime()
                log.log("attach screen: the start was refused -- asking to show over the lock screen to make it again")
                setShowWhenLocked(true)
                setTurnScreenOn(true)
                handler.postDelayed(retryTick, AttachStartPlan.RETRY_MS)
            }
            AttachStartPlan.Step.TRY_AGAIN -> handler.postDelayed(retryTick, AttachStartPlan.RETRY_MS)
            AttachStartPlan.Step.WAIT_FOR_UNLOCK -> {
                if (!waitsForUnlock) {
                    waitsForUnlock = true
                    log.log("attach screen: still refused after ${waited}ms -- the kept start waits for the unlock")
                    setShowWhenLocked(false)
                    setTurnScreenOn(false)
                }
                handler.postDelayed(retryTick, AttachStartPlan.RETRY_MS)
            }
            AttachStartPlan.Step.GIVE_UP -> {
                log.log("attach screen: still refused after ${waited}ms on an unlocked phone")
                close()
            }
        }
    }

    /** Closes the screen, and opens Home behind it when [AttachStartPlan.opensHome] says so. */
    private fun close() {
        if (isFinishing) return
        if (AttachStartPlan.opensHome(overLockSince > 0, phoneLocked())) startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun phoneLocked(): Boolean = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: true
}
