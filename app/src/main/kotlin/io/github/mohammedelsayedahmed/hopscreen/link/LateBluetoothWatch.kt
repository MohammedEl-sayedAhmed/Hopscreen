package io.github.mohammedelsayedahmed.hopscreen.link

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
 * The Android side of [LateBluetooth], for one opening of a QDLink car link: it watches the phone's sound outputs and
 * runs the rules on the main thread. The event functions can be called from any thread. It needs no permission.
 */
internal class LateBluetoothWatch(
    context: Context,
    private val logger: DiagnosticLogger,
    sendAppStatus: () -> Unit,
    /** Called on the main thread. */
    musicStopped: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val rules = LateBluetooth(
        openedAt = SystemClock.elapsedRealtime(),
        repairOn = { AppSettings.lateBluetoothRepair(context) },
        // Android reports the assistant only from 16 QPR2 on (see LockedAssistant). Before that, only a call is seen here.
        busy = { audio.mode != AudioManager.MODE_NORMAL || AaSessionProbe.active?.callInProgress == true },
        pageOpen = { ConnectionStateHolder.snapshot.carShowsPicture },
        sendAppStatus = sendAppStatus,
        musicStopped = musicStopped,
        log = logger::log,
    )
    @Volatile private var running = false

    /** The Bluetooth music outputs of the phone, by Android's device ID. Main thread only after [start]. */
    private val a2dp = mutableSetOf<Int>()

    private val outputs = object : AudioDeviceCallback() {
        // The first call lists the outputs that were there before; [start] knows them already.
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            if (a2dp.addAll(a2dpIds(added))) event { rules.a2dpUp(it) }
        }

        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (a2dp.removeAll(a2dpIds(removed)) && a2dp.isEmpty()) event { rules.a2dpDown() }
        }
    }

    private val tick = Runnable { event { rules.tick(it) } }

    /** Call it before the first message goes to the car, so an output that comes up later is seen as late. */
    fun start() {
        running = true
        runCatching {
            a2dp += a2dpIds(audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS))
            audio.registerAudioDeviceCallback(outputs, main)
        }.onFailure { logger.log("late bluetooth: the watch failed to start: ${it.javaClass.simpleName}") }
    }

    fun stop() {
        running = false
        main.removeCallbacks(tick)
        runCatching { audio.unregisterAudioDeviceCallback(outputs) }
    }

    fun carBluetooth(needAutoConnect: Int?) = event { rules.carBluetooth(needAutoConnect, it) }
    fun carInfo() = event { rules.carInfo() }
    fun videoStart() = event { rules.videoStart(it) }
    fun carTouch() = event { rules.carTouch() }
    fun music(state: AaStatusLog.Music?) = event { rules.music(state, it) }

    private fun event(run: (now: Long) -> Unit) {
        val now = SystemClock.elapsedRealtime()
        main.post {
            if (!running) return@post
            run(now)
            main.removeCallbacks(tick)
            rules.nextDue()?.let { main.postDelayed(tick, (it - SystemClock.elapsedRealtime()).coerceAtLeast(0L)) }
        }
    }

    private fun a2dpIds(devices: Array<out AudioDeviceInfo>) =
        devices.filter { it.isSink && it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }.map { it.id }.toSet()
}
