package io.github.mohammedelsayedahmed.hopscreen.link

import android.bluetooth.BluetoothManager
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.mohammedelsayedahmed.hopscreen.aa.AaSessionProbe
import io.github.mohammedelsayedahmed.hopscreen.aa.AaStatusLog
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings

/**
 * The Android side of [BluetoothWait] and [LateBluetooth], for one opening of a QDLink car link: it watches the phone's
 * sound outputs and runs the rules on the main thread. Call [start] there. The other functions can be called from any
 * thread. It needs no permission.
 */
internal class LateBluetoothWatch(
    private val context: Context,
    private val logger: DiagnosticLogger,
    /** When the cable went in, in [SystemClock.elapsedRealtime] milliseconds. */
    pluggedInAt: Long,
    /** Sends the first message after a wait. Called on the main thread. */
    sendFirst: () -> Unit,
    /** Called on the main thread. */
    musicStopped: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val rules = LateBluetooth(
        openedAt = SystemClock.elapsedRealtime(),
        // Android reports the assistant only from 16 QPR2 on (see LockedAssistant). Before that, only a call is seen here.
        busy = { audio.mode != AudioManager.MODE_NORMAL || AaSessionProbe.active?.callInProgress == true },
        pageOpen = { ConnectionStateHolder.snapshot.carShowsPicture },
        musicStopped = musicStopped,
        log = logger::log,
    )
    private val wait = BluetoothWait(pluggedInAt, AppSettings.bluetoothWaitMemory(context), sendFirst, logger::log)
    @Volatile private var running = false

    // The Bluetooth outputs of the phone for music and for calls, by Android's device ID. Main thread only.
    private val a2dp = mutableSetOf<Int>()
    private val sco = mutableSetOf<Int>()

    private val outputs = object : AudioDeviceCallback() {
        // The first call lists the outputs that were there before; [start] knows them already.
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            val newA2dp = a2dp.addAll(ids(added, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
            val newSco = sco.addAll(ids(added, AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
            if (newA2dp) event { rules.a2dpUp(it) }
            if ((newA2dp || newSco) && bothUp()) event { wait.outputsUp(it) }
        }

        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            sco.removeAll(ids(removed, AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
            if (a2dp.removeAll(ids(removed, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)) && a2dp.isEmpty()) event { rules.a2dpDown() }
        }
    }

    private fun bothUp() = a2dp.isNotEmpty() && sco.isNotEmpty()

    private val tick = Runnable {
        event {
            wait.tick(it)
            rules.tick(it)
        }
    }

    /**
     * Call it before the first message goes to the car, so an output that comes up later is seen as late.
     * True: the first message waits, and `sendFirst` comes later. False: the caller sends it now.
     */
    fun start(): Boolean {
        running = true
        val watches = runCatching {
            val now = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            a2dp += ids(now, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            sco += ids(now, AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
            audio.registerAudioDeviceCallback(outputs, main)
        }.onFailure { logger.log("late bluetooth: the watch failed to start: ${it.javaClass.simpleName}") }.isSuccess
        // With no watch, nothing would end the wait before its limit.
        val waits = watches && wait.start(SystemClock.elapsedRealtime(), AppSettings.waitForBluetooth(context), bluetoothOn(), bothUp())
        schedule()
        return waits
    }

    /** False when it is not known, so the link then starts with no wait. */
    private fun bluetoothOn() =
        runCatching { context.getSystemService(BluetoothManager::class.java).adapter.isEnabled }.getOrDefault(false)

    /** The link ended; see [BluetoothWait.linkEnded]. Call it before [stop]. */
    fun linkEnded(byWatchdog: Boolean, carShowedPicture: Boolean) = event { wait.linkEnded(it, byWatchdog, carShowedPicture) }

    fun stop() {
        runCatching { audio.unregisterAudioDeviceCallback(outputs) }
        // Posted, so an end that [linkEnded] posted before still counts.
        main.post {
            running = false
            main.removeCallbacks(tick)
        }
    }

    fun carBluetooth(needAutoConnect: Int?) = event { rules.carBluetooth(needAutoConnect, it) }
    fun carTouch() = event { rules.carTouch() }
    fun music(state: AaStatusLog.Music?) = event { rules.music(state, it) }

    private fun event(run: (now: Long) -> Unit) {
        val now = SystemClock.elapsedRealtime()
        main.post {
            if (!running) return@post
            run(now)
            schedule()
        }
    }

    private fun schedule() {
        main.removeCallbacks(tick)
        listOfNotNull(wait.nextDue(), rules.nextDue()).minOrNull()
            ?.let { main.postDelayed(tick, (it - SystemClock.elapsedRealtime()).coerceAtLeast(0L)) }
    }

    private fun ids(devices: Array<out AudioDeviceInfo>, type: Int) =
        devices.filter { it.isSink && it.type == type }.map { it.id }.toSet()
}
