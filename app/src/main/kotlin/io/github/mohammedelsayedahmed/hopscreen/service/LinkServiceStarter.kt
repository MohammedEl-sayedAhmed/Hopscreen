package io.github.mohammedelsayedahmed.hopscreen.service

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import io.github.mohammedelsayedahmed.hopscreen.HopscreenApplication
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger

/**
 * The one place the app starts [UsbLinkForegroundService] in the foreground. A start that Android
 * refuses does not crash the app: [LinkServiceStart] keeps it, and this object makes it again when a
 * screen of the app comes to the front, or when the phone is unlocked with one in front (#145).
 * Call it on the main thread only.
 */
internal object LinkServiceStarter {
    private var starts: LinkServiceStart<Intent>? = null

    /** Starts the link service with [intent], a cable ([LinkServiceStart.Kind.CABLE]) or a wireless start. */
    fun start(context: Context, kind: LinkServiceStart.Kind, intent: Intent) {
        starts(context.applicationContext).start(kind, intent)
    }

    /** True while a refused cable start waits to be made again. */
    fun cableStartKept(context: Context): Boolean =
        starts(context.applicationContext).pendingKind == LinkServiceStart.Kind.CABLE

    private fun starts(app: Context): LinkServiceStart<Intent> {
        starts?.let { return it }
        val logger = DiagnosticLogger(app, "service")
        val created = LinkServiceStart<Intent>(
            launch = { app.startForegroundService(it) },
            isRefusal = { LinkServiceStart.isRefusedStart(Build.VERSION.SDK_INT, it) },
            log = logger::log,
            phoneState = { phoneState(app) },
            now = SystemClock::elapsedRealtime,
            cableAttached = { accessoryAttached(app) },
        )
        starts = created
        HopscreenApplication.addFrontListener { retry(created, HopscreenApplication.frontTrigger) }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                when (intent.action) {
                    UsbManager.ACTION_USB_ACCESSORY_DETACHED -> created.cableRemoved()
                    // An app screen can resume behind the lock screen; the unlock is then the moment it is really in front.
                    Intent.ACTION_USER_PRESENT -> if (HopscreenApplication.inFront) retry(created, "phone unlocked")
                }
            }
        }
        val filter = IntentFilter(UsbManager.ACTION_USB_ACCESSORY_DETACHED).apply { addAction(Intent.ACTION_USER_PRESENT) }
        // Exported on purpose: SystemUI sends the unlock, and a not-exported receiver drops it. Both
        // actions are protected broadcasts, so only the system can send them.
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        return created
    }

    private fun retry(starts: LinkServiceStart<Intent>, trigger: String) {
        starts.retry(trigger) { kind -> LinkServiceStart.stillNeeded(kind, ConnectionStateHolder.snapshot) }
    }

    /** The phone is a USB accessory of one car at most, so any entry means that the cable is in. */
    private fun accessoryAttached(app: Context): Boolean =
        runCatching { !app.getSystemService(UsbManager::class.java)?.accessoryList.isNullOrEmpty() }.getOrDefault(false)

    /** The facts that decide whether Android allows the start. AgDR-0022 has the rule for a locked phone. */
    private fun phoneState(app: Context): String = runCatching {
        val locked = app.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked
        val screenOn = app.getSystemService(PowerManager::class.java)?.isInteractive
        val importance = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance
        "appInFront=${HopscreenApplication.inFront} locked=$locked screenOn=$screenOn importance=$importance"
    }.getOrDefault("state=unknown")
}
