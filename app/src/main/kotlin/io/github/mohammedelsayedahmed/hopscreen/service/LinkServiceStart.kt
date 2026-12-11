package io.github.mohammedelsayedahmed.hopscreen.service

import android.annotation.SuppressLint
import android.app.ForegroundServiceStartNotAllowedException
import android.os.Build
import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.ui.shouldAutoConnect

/**
 * Starts the link service, and keeps one start that Android refused so that it is made again later.
 *
 * Android 12 and later refuse to start a foreground service while the app is in the background: the
 * call throws ForegroundServiceStartNotAllowedException. The cable's attach event can reach the app
 * behind the lock screen, where Android sometimes counts the app as in the background (#145). The
 * refused start stays here. The caller asks for it again with [retry] when a screen of the app is in
 * front, the state from which Android allows the start (developer.android.com, "Restrictions on
 * starting a foreground service from the background").
 *
 * One start is kept at most, and a start that succeeds clears it, so a session never starts twice.
 * [T] is what [launch] needs to make the start (the service intent). Use on the main thread only.
 */
internal class LinkServiceStart<T>(
    /** Makes the start; throws when Android refuses it. */
    private val launch: (T) -> Unit,
    /** True for the error that means "refused for now". Every other error goes on to the caller. */
    private val isRefusal: (IllegalStateException) -> Boolean,
    private val log: (String) -> Unit,
    /** What the phone is doing, for the log line of a refusal. No personal values. */
    private val phoneState: () -> String = { "" },
    /** A clock in milliseconds that never goes back. */
    private val now: () -> Long = { 0L },
    /** True while the phone is the USB accessory of a car, so the cable is in. */
    private val cableAttached: () -> Boolean = { true },
) {
    enum class Kind(val label: String) { CABLE("cable"), WIRELESS("wireless") }

    private class Pending<T>(val kind: Kind, val request: T, val since: Long, var refusals: Int = 1)

    private var pending: Pending<T>? = null

    /** The kind of the start that waits for [retry]; null when none waits. */
    val pendingKind: Kind? get() = pending?.kind

    /**
     * Starts the service for [request]. Returns true when Android took the start. A refused start is
     * kept in place of an older one. The cable wins over wireless everywhere in the app, so a wireless
     * start does not replace a kept cable start and is not made.
     */
    fun start(kind: Kind, request: T): Boolean {
        if (kind == Kind.WIRELESS && pending?.kind == Kind.CABLE) {
            log("wireless start skipped: a cable start is kept")
            return false
        }
        if (launched(request)) {
            // The new start does the work of the kept one; the line closes the kept one's story in the log.
            pending?.let { log("kept car service start replaced by a new start: kept=${it.kind.label} new=${kind.label} refusals=${it.refusals} after=${now() - it.since}ms") }
            pending = null
            return true
        }
        pending = Pending(kind, request, now())
        log("car service start refused by Android: kind=${kind.label} ${phoneState()} -- kept until a screen of the app is in front")
        return false
    }

    /**
     * Makes the kept start again, if one waits. [stillNeeded] says whether the link it was for is
     * still missing: a start that is not needed any more is dropped. A cable start is also dropped when
     * no cable is in, because the detach event that drops it can be missed. Returns true when Android took it.
     */
    fun retry(trigger: String, stillNeeded: (Kind) -> Boolean): Boolean {
        val kept = pending ?: return false
        if (!stillNeeded(kept.kind)) {
            pending = null
            log("kept car service start dropped: kind=${kept.kind.label} reason=not needed any more")
            return false
        }
        if (kept.kind == Kind.CABLE && !cableAttached()) {
            pending = null
            log("kept car service start dropped: kind=cable reason=no cable attached trigger=$trigger")
            return false
        }
        if (launched(kept.request)) {
            pending = null
            log("kept car service start made: kind=${kept.kind.label} trigger=$trigger after=${now() - kept.since}ms refusals=${kept.refusals}")
            return true
        }
        kept.refusals++
        log("kept car service start refused again: kind=${kept.kind.label} trigger=$trigger refusals=${kept.refusals} ${phoneState()}")
        return false
    }

    /**
     * Android said that the cable's accessory went away: a kept cable start is dropped. A cable that is
     * in at this moment means a late event from an earlier plug-in, which must not drop the start of a new one.
     */
    fun cableRemoved() {
        val kept = pending ?: return
        if (kept.kind != Kind.CABLE || cableAttached()) return
        pending = null
        log("kept car service start dropped: kind=cable reason=cable removed")
    }

    private fun launched(request: T): Boolean = try {
        launch(request)
        true
    } catch (e: IllegalStateException) {
        // ForegroundServiceStartNotAllowedException is an IllegalStateException; any other one is a real fault.
        if (!isRefusal(e)) throw e
        false
    }

    companion object {
        /** The first Android version that refuses a foreground service start from the background (Android 12). */
        private const val REFUSAL_SDK = Build.VERSION_CODES.S

        /** True for the error that Android 12 and later throw for a foreground service start from the background. */
        // The class only exists from Android 12; sdkInt is checked first, so an older phone never loads it.
        @SuppressLint("NewApi")
        fun isRefusedStart(sdkInt: Int, error: Throwable): Boolean =
            sdkInt >= REFUSAL_SDK && error is ForegroundServiceStartNotAllowedException

        /**
         * Whether a kept start is still needed. A cable start is, until a cable session runs. A wireless
         * start is, while opening the app would still start the wireless search.
         */
        fun stillNeeded(kind: Kind, snapshot: ConnectionSnapshot): Boolean = when (kind) {
            Kind.CABLE -> snapshot.link != CarLink.CABLE
            Kind.WIRELESS -> shouldAutoConnect(snapshot, hasRememberedCar = true)
        }
    }
}
