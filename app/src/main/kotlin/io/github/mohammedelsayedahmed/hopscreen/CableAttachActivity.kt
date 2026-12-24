package io.github.mohammedelsayedahmed.hopscreen

import android.app.Activity
import android.content.Intent
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.service.AttachStartPlan
import io.github.mohammedelsayedahmed.hopscreen.service.LinkServiceStart
import io.github.mohammedelsayedahmed.hopscreen.service.LinkServiceStarter
import io.github.mohammedelsayedahmed.hopscreen.service.UsbLinkForegroundService
import io.github.mohammedelsayedahmed.hopscreen.ui.isRepeatedAttach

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
 * moment. After [AttachStartPlan.GIVE_UP_MS] it closes, and the kept start waits for the unlock.
 */
class CableAttachActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private val log by lazy { DiagnosticLogger(applicationContext, "service") }

    /** When the screen asked to show over the lock screen; 0 until it asks. */
    private var overLockSince = 0L
    private val retryTick = Runnable { tryAgain("attach screen") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A recreated screen had its plug-in event already.
        if (savedInstanceState != null) {
            finish()
            return
        }
        onAttach(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        onAttach(intent)
    }

    override fun onResume() {
        super.onResume()
        // The starter tried again when this screen resumed (an app screen in front).
        if (overLockSince > 0) follow()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Focus means that the window shows: over the lock screen, the app is now in front.
        if (hasFocus && overLockSince > 0) tryAgain("attach screen shown")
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
        LinkServiceStarter.start(this, LinkServiceStart.Kind.CABLE, serviceIntent)
        follow()
    }

    /** The service intent for a plug-in event, or null when there is nothing to start. */
    private fun sessionIntent(intent: Intent?): Intent? {
        if (intent?.action != UsbManager.ACTION_USB_ACCESSORY_ATTACHED) return null
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (isRepeatedAttach(fromRecents, ConnectionStateHolder.snapshot)) return null
        @Suppress("DEPRECATION")
        val accessory = intent.getParcelableExtra<UsbAccessory>(UsbManager.EXTRA_ACCESSORY) ?: return null
        return Intent(this, UsbLinkForegroundService::class.java)
            .setAction(UsbLinkForegroundService.ACTION_START_SESSION)
            .putExtra(UsbManager.EXTRA_ACCESSORY, accessory)
            .putExtra(UsbLinkForegroundService.EXTRA_ATTACHED_AT, SystemClock.elapsedRealtime())
    }

    private fun tryAgain(trigger: String) {
        if (LinkServiceStarter.cableStartKept(this)) LinkServiceStarter.retry(this, trigger)
        follow()
    }

    private fun follow() {
        handler.removeCallbacks(retryTick)
        if (isFinishing) return
        val waited = if (overLockSince > 0) SystemClock.elapsedRealtime() - overLockSince else 0L
        when (AttachStartPlan.next(LinkServiceStarter.cableStartKept(this), overLockSince > 0, waited)) {
            AttachStartPlan.Step.DONE -> {
                // The starter's line before this one says whether the start was made or dropped.
                if (overLockSince > 0) log.log("attach screen: no cable start waits ${waited}ms after it showed over the lock screen")
                close()
            }
            AttachStartPlan.Step.SHOW_OVER_LOCK_SCREEN -> {
                overLockSince = SystemClock.elapsedRealtime()
                log.log("attach screen: the start was refused -- showing over the lock screen to make it again")
                setShowWhenLocked(true)
                setTurnScreenOn(true)
                handler.postDelayed(retryTick, AttachStartPlan.RETRY_MS)
            }
            AttachStartPlan.Step.TRY_AGAIN -> handler.postDelayed(retryTick, AttachStartPlan.RETRY_MS)
            AttachStartPlan.Step.GIVE_UP -> {
                log.log("attach screen: no start after ${waited}ms over the lock screen -- the kept start waits for the unlock")
                close()
            }
        }
    }

    /**
     * Opens Home, as the plug-in did before this screen existed, and closes. Home does not show over the
     * lock screen, so a locked phone shows its lock screen again, and Home is in front after the unlock.
     */
    private fun close() {
        if (isFinishing) return
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
