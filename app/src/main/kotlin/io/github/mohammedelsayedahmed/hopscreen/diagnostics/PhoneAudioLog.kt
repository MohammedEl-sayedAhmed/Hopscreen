package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder

/**
 * Logs the phone's own sound around car sessions (#131): the sound outputs, each one added or
 * removed, the "audio becoming noisy" broadcast, the active players by usage, and the audio mode.
 *
 * The watchers run while the link state is not NONE: from the cable attach or the start of a
 * wireless search, until the service cleans up, about 30 s after the cable is pulled. A re-plug
 * inside those 30 s keeps the same watch. So each new car session (each time the phase enters
 * ATTACHED) also logs a fresh snapshot of the outputs, the mode and the players. Other lines are
 * written only on a change.
 *
 * Device types only: no product name, no address, no device ID. No permission is needed.
 * Nothing here changes the sound: it only listens.
 */
object PhoneAudioLog {
    private var started = false

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        val logger = DiagnosticLogger(app, "phone-audio", LogCategory.AUDIO)
        // All watcher work and every callback run on the main thread, so the watcher needs no lock.
        val handler = Handler(Looper.getMainLooper())
        val watch = PhoneAudioWatch(app, logger, handler)
        ConnectionStateHolder.addListener(
            CarLinkEdge { event ->
                handler.post {
                    when (event) {
                        CarLinkEdge.Event.LINK_UP -> watch.start()
                        CarLinkEdge.Event.CAR_ATTACHED -> watch.carAttached()
                        CarLinkEdge.Event.LINK_DOWN -> watch.stop()
                    }
                }
            },
        )
    }
}

/**
 * Turns link state updates into three events: the link leaves NONE ([Event.LINK_UP]), a car
 * session starts while the link is up ([Event.CAR_ATTACHED]: the phase enters ATTACHED, at each
 * plug and re-plug), and the link goes back to NONE ([Event.LINK_DOWN]). The state holder calls a
 * listener on every update, also for the byte counters, so this passes on only these changes. The
 * holder calls its listeners one at a time.
 */
internal class CarLinkEdge(private val onEvent: (Event) -> Unit) : (ConnectionSnapshot) -> Unit {
    enum class Event { LINK_UP, CAR_ATTACHED, LINK_DOWN }

    @Volatile private var up = false
    @Volatile private var attached = false

    override fun invoke(now: ConnectionSnapshot) {
        val nowUp = now.link != CarLink.NONE
        if (nowUp && !up) {
            up = true
            onEvent(Event.LINK_UP)
        }
        val nowAttached = nowUp && now.phase == ConnectionPhase.ATTACHED
        if (nowAttached && !attached) onEvent(Event.CAR_ATTACHED)
        attached = nowAttached
        if (!nowUp && up) {
            up = false
            onEvent(Event.LINK_DOWN)
        }
    }
}

/**
 * The Android side of [PhoneAudioLog]: registers and unregisters the watchers, and turns their
 * objects into [PhoneAudioTracker] input. Call [start] and [stop] on the thread of [handler].
 */
internal class PhoneAudioWatch(private val context: Context, private val logger: DiagnosticLogger, private val handler: Handler) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val tracker = PhoneAudioTracker(logger::log)
    private var running = false
    private var modeListener: Any? = null

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = tracker.outputsAdded(outputs(added))
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = tracker.outputsRemoved(outputs(removed))
    }

    private val playback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) =
            tracker.players(configs.map(::player))
    }

    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) tracker.noisy()
        }
    }

    fun start() {
        if (running) return
        running = true
        step("start") {
            tracker.start(
                outputs(audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)), audio.mode,
                audio.activePlaybackConfigurations.map(::player),
            )
        }
        // The first call of this callback lists the outputs again; the tracker logs only new ones.
        step("output watch") { audio.registerAudioDeviceCallback(devices, handler) }
        step("player watch") { audio.registerAudioPlaybackCallback(playback, handler) }
        // Not exported: the action is a protected broadcast from the system, which Android still
        // delivers to a not-exported receiver. No other app can reach this receiver.
        step("noisy watch") {
            ContextCompat.registerReceiver(
                context, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), null, handler,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) step("mode watch") { addModeListener() }
    }

    /** A new car session started while the watch runs: logs a fresh snapshot, so each re-plug has its own. */
    fun carAttached() {
        if (!running) return
        step("snapshot") {
            tracker.snapshot(
                outputs(audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)), audio.mode,
                audio.activePlaybackConfigurations.map(::player),
            )
        }
    }

    fun stop() {
        if (!running) return
        running = false
        step("stop") { audio.unregisterAudioDeviceCallback(devices) }
        step("stop") { audio.unregisterAudioPlaybackCallback(playback) }
        step("stop") { context.unregisterReceiver(noisy) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) step("stop") { removeModeListener() }
        tracker.stop()
    }

    /** Runs one step; a failure is logged and the other steps still run. */
    private fun step(name: String, block: () -> Unit) {
        runCatching(block).onFailure { logger.log("phone audio $name failed: ${it.javaClass.simpleName}") }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun addModeListener() {
        val listener = AudioManager.OnModeChangedListener { tracker.mode(it) }
        audio.addOnModeChangedListener(context.mainExecutor, listener)
        modeListener = listener
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun removeModeListener() {
        (modeListener as? AudioManager.OnModeChangedListener)?.let(audio::removeOnModeChangedListener)
        modeListener = null
    }

    private fun outputs(list: Array<out AudioDeviceInfo>) =
        list.filter { it.isSink }.map { PhoneAudioTracker.Output(it.id, it.type) }

    @Suppress("DEPRECATION") // getAudioDeviceInfo(): its replacement needs a newer Android than the minimum.
    private fun player(config: AudioPlaybackConfiguration) = PhoneAudioTracker.Player(
        config.audioAttributes.usage,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) config.audioDeviceInfo?.type else null,
    )
}

/**
 * The rules of [PhoneAudioLog], free of Android calls so they can be unit-tested: what to log, and
 * only on a change. Every method does nothing outside a watch ([start] to [stop]).
 */
internal class PhoneAudioTracker(private val log: (String) -> Unit) {

    /** One sound output: Android's device ID (to tell outputs apart, never logged) and its type. */
    data class Output(val id: Int, val type: Int)

    /** One active player: its usage and, when Android says, the type of the output it plays on. */
    data class Player(val usage: Int, val outputType: Int?)

    private val outputs = LinkedHashMap<Int, Int>()
    private var players: String? = null
    private var mode: Int? = null
    private var on = false

    /** The watch starts: the link left NONE. Logs the first snapshot. */
    fun start(outputs: List<Output>, mode: Int, players: List<Player>) {
        on = true
        takeSnapshot("phone audio watch started", outputs, mode, players)
    }

    /** A new car session (a plug or re-plug) while the watch runs: logs a fresh snapshot and starts the change rules from it. */
    fun snapshot(outputs: List<Output>, mode: Int, players: List<Player>) {
        if (on) takeSnapshot("car session start", outputs, mode, players)
    }

    private fun takeSnapshot(event: String, outputs: List<Output>, mode: Int, players: List<Player>) {
        this.outputs.clear()
        outputs.forEach { this.outputs[it.id] = it.type }
        this.mode = mode
        this.players = playersText(players)
        log("$event: outputs: ${typesText(this.outputs.values)}; mode: ${modeName(mode)}; " +
            "players: ${this.players}")
    }

    fun outputsAdded(added: List<Output>) {
        if (!on) return
        val new = added.filter { it.id !in outputs }.distinctBy { it.id }
        if (new.isEmpty()) return
        new.forEach { outputs[it.id] = it.type }
        log("audio output added: ${typesText(new.map { it.type })} (now: ${typesText(outputs.values)})")
    }

    fun outputsRemoved(removed: List<Output>) {
        if (!on) return
        val gone = removed.filter { it.id in outputs }.distinctBy { it.id }
        if (gone.isEmpty()) return
        gone.forEach { outputs.remove(it.id) }
        log("audio output removed: ${typesText(gone.map { it.type })} (now: ${typesText(outputs.values)})")
    }

    fun players(list: List<Player>) {
        if (!on) return
        val text = playersText(list)
        if (text == players) return
        players = text
        log("players: $text")
    }

    fun noisy() {
        if (on) log("audio becoming noisy: Android tells music apps to pause (outputs: ${typesText(outputs.values)})")
    }

    fun mode(mode: Int) {
        if (!on || mode == this.mode) return
        this.mode = mode
        log("audio mode: ${modeName(mode)}")
    }

    fun stop() {
        if (!on) return
        on = false
        outputs.clear()
        players = null
        mode = null
        log("phone audio watch stopped: the car link is down")
    }

    companion object {
        /** `A2DP, earpiece, speaker`: sorted, a repeat as `x2`, `none` for an empty list. */
        internal fun typesText(types: Collection<Int>): String = counted(types.map(::outputName))

        /** `media on A2DP, navigation on A2DP`: one entry per usage and output, `none` for no player. */
        internal fun playersText(players: List<Player>): String =
            counted(players.map { p -> usageName(p.usage) + (p.outputType?.let { " on " + outputName(it) } ?: "") })

        private fun counted(names: List<String>): String {
            if (names.isEmpty()) return "none"
            return names.groupingBy { it }.eachCount().toSortedMap()
                .map { (name, n) -> if (n > 1) "$name x$n" else name }.joinToString(", ")
        }

        internal fun outputName(type: Int): String = when (type) {
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "earpiece"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> "wired headset"
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "wired headphones"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "SCO"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "A2DP"
            AudioDeviceInfo.TYPE_HEARING_AID -> "hearing aid"
            AudioDeviceInfo.TYPE_USB_DEVICE -> "USB device"
            AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB accessory"
            AudioDeviceInfo.TYPE_USB_HEADSET -> "USB headset"
            AudioDeviceInfo.TYPE_HDMI -> "HDMI"
            AudioDeviceInfo.TYPE_HDMI_ARC -> "HDMI ARC"
            AudioDeviceInfo.TYPE_TELEPHONY -> "telephony"
            AudioDeviceInfo.TYPE_LINE_ANALOG -> "line analog"
            AudioDeviceInfo.TYPE_LINE_DIGITAL -> "line digital"
            AudioDeviceInfo.TYPE_AUX_LINE -> "aux line"
            AudioDeviceInfo.TYPE_DOCK -> "dock"
            AudioDeviceInfo.TYPE_FM -> "FM"
            AudioDeviceInfo.TYPE_IP -> "IP"
            AudioDeviceInfo.TYPE_BUS -> "bus"
            // Types from newer Android versions, by number, so the minimum SDK needs no newer constant.
            TYPE_BUILTIN_SPEAKER_SAFE -> "speaker (safe)"
            TYPE_REMOTE_SUBMIX -> "remote submix"
            TYPE_BLE_HEADSET -> "BLE headset"
            TYPE_BLE_SPEAKER -> "BLE speaker"
            TYPE_HDMI_EARC -> "HDMI eARC"
            TYPE_BLE_BROADCAST -> "BLE broadcast"
            TYPE_DOCK_ANALOG -> "dock analog"
            else -> "type$type"
        }

        internal fun usageName(usage: Int): String = when (usage) {
            AudioAttributes.USAGE_UNKNOWN -> "unknown"
            AudioAttributes.USAGE_MEDIA -> "media"
            AudioAttributes.USAGE_VOICE_COMMUNICATION -> "voice call"
            AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING -> "call signalling"
            AudioAttributes.USAGE_ALARM -> "alarm"
            AudioAttributes.USAGE_NOTIFICATION -> "notification"
            AudioAttributes.USAGE_NOTIFICATION_RINGTONE -> "ringtone"
            AudioAttributes.USAGE_NOTIFICATION_EVENT -> "notification event"
            AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY -> "accessibility"
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE -> "navigation"
            AudioAttributes.USAGE_ASSISTANCE_SONIFICATION -> "system sound"
            AudioAttributes.USAGE_GAME -> "game"
            AudioAttributes.USAGE_ASSISTANT -> "assistant"
            else -> "usage$usage"
        }

        internal fun modeName(mode: Int): String = when (mode) {
            AudioManager.MODE_NORMAL -> "normal"
            AudioManager.MODE_RINGTONE -> "ringtone"
            AudioManager.MODE_IN_CALL -> "in call"
            AudioManager.MODE_IN_COMMUNICATION -> "in communication"
            MODE_CALL_SCREENING -> "call screening"
            MODE_CALL_REDIRECT -> "call redirect"
            MODE_COMMUNICATION_REDIRECT -> "communication redirect"
            MODE_ASSISTANT_CONVERSATION -> "assistant conversation"
            else -> "mode$mode"
        }

        // AudioDeviceInfo and AudioManager values added after the minimum SDK (29).
        private const val TYPE_BUILTIN_SPEAKER_SAFE = 24 // API 30
        private const val TYPE_REMOTE_SUBMIX = 25 // API 31
        private const val TYPE_BLE_HEADSET = 26 // API 31
        private const val TYPE_BLE_SPEAKER = 27 // API 31
        private const val TYPE_HDMI_EARC = 29 // API 31
        private const val TYPE_BLE_BROADCAST = 30 // API 33
        private const val TYPE_DOCK_ANALOG = 31 // API 34
        private const val MODE_CALL_SCREENING = 4 // API 30
        private const val MODE_CALL_REDIRECT = 5 // API 33
        private const val MODE_COMMUNICATION_REDIRECT = 6 // API 33
        internal const val MODE_ASSISTANT_CONVERSATION = 7 // Android 16 QPR2
    }
}
