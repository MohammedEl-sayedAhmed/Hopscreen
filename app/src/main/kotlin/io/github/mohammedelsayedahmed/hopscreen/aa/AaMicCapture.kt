package io.github.mohammedelsayedahmed.hopscreen.aa

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Captures the phone's mic and streams it to [onChunk] as raw PCM, in the
 * 16kHz/16-bit/mono format advertised in [AaServiceDiscovery]'s mic service.
 * Matches the chunking cadence of openauto's
 * `MediaSourceService::onMediaSourceDataReady` loop (read -> send -> read).
 *
 * Routing follows Settings > Android Auto > "Mic and speaker" ([MicRoutePlanner] decides): with
 * `BT_PREFERRED` or `PHONE_DIRECT` (default), [MediaRecorder.AudioSource.VOICE_RECOGNITION] follows
 * whatever `AudioManager` currently treats as the active communication
 * device, which is the connected BT headset/car kit's SCO mic when one is
 * present (same as any other app's call audio) and the on-device mic
 * otherwise. `DEVICE_ONLY` gives the recorder the phone's built-in mic as its
 * preferred device, so a connected BT device can't be picked. It never starts
 * Bluetooth SCO and never changes the audio mode. On API 31 and later it also
 * cancels this app's own communication device request at start and at stop.
 */
class AaMicCapture(private val context: Context, private val onChunk: (ByteArray) -> Unit) {

    companion object {
        private const val SAMPLE_RATE = 16_000
        // 20ms per chunk at 16kHz/16-bit/mono.
        private const val CHUNK_BYTES = (SAMPLE_RATE / 50) * 2
    }

    private val logger = DiagnosticLogger(context, "aa-mic")
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null
    private var record: AudioRecord? = null
    private var plan: MicRoutePlanner.Plan? = null

    @SuppressLint("MissingPermission") // caller is responsible for RECORD_AUDIO having been granted
    fun start() {
        if (!running.compareAndSet(false, true)) return
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val route = AppSettings.aaAudioRoute(context)
        val inputs = runCatching { audioManager?.getDevices(AudioManager.GET_DEVICES_INPUTS)?.toList() }.getOrNull().orEmpty()
        val plan = MicRoutePlanner.plan(route, Build.VERSION.SDK_INT, inputs.map { it.type })
        this.plan = plan
        if (plan.clearCommunicationDevice) clearOwnCommunicationDevice(audioManager)
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) {
            logger.log("getMinBufferSize failed: $minBuf")
            running.set(false)
            return
        }
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf.coerceAtLeast(CHUNK_BYTES * 4),
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            logger.log("AudioRecord init failed")
            rec.release()
            running.set(false)
            return
        }
        record = rec
        val preferred = plan.preferredInput?.let(inputs::getOrNull)
        if (preferred != null) {
            val accepted = runCatching { rec.setPreferredDevice(preferred) }.getOrDefault(false)
            logger.log("preferred input: ${describe(preferred)} accepted=$accepted")
        } else if (route == AppSettings.AaAudioRoute.DEVICE_ONLY) {
            logger.log("preferred input: no built-in mic in ${inputs.map { MicRoutePlanner.inputName(it.type) }}, Android chooses")
        }
        rec.startRecording()
        // The input that the recording uses, so a car log shows the route.
        runCatching {
            logger.log(
                "mic start: route=${route.stored} input=${rec.routedDevice?.let(::describe) ?: "none"}" +
                    " communication=${communicationDevice(audioManager)}",
            )
        }
        thread = Thread({
            val buf = ByteArray(CHUNK_BYTES)
            var chunks = 0
            var peak = 0
            while (running.get()) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                for (i in 0 until n - 1 step 2) {
                    peak = maxOf(peak, abs((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF)))
                }
                // Once a second: a peak of 0 is Android handing us silence.
                if (++chunks % 50 == 0) {
                    // stop() may release the recorder meanwhile.
                    runCatching {
                        logger.log(
                            "peak=$peak silenced=${rec.activeRecordingConfiguration?.isClientSilenced}" +
                                " device=${MicRoutePlanner.inputName(rec.routedDevice?.type)}",
                        )
                    }
                    peak = 0
                }
                onChunk(if (n == buf.size) buf.copyOf() else buf.copyOf(n))
            }
        }, "AaMicCapture").apply { isDaemon = true; start() }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        thread?.interrupt()
        thread = null
        runCatching { record?.stop() }
        runCatching { record?.release() }
        record = null
        // Leave no communication device request of this app behind.
        if (plan?.clearCommunicationDevice == true) {
            clearOwnCommunicationDevice(context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
        }
        plan = null
    }

    /**
     * Cancels this app's own communication device request, if any (the replacement of the deprecated
     * `stopBluetoothSco`). Another app's request, such as a call app's, stays as it is.
     */
    private fun clearOwnCommunicationDevice(audioManager: AudioManager?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching { audioManager?.clearCommunicationDevice() }
    }

    /** The device that Android uses for calls and voice chat, for the log. API 31 and later only. */
    private fun communicationDevice(audioManager: AudioManager?): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { audioManager?.communicationDevice?.let(::describe) }.getOrNull() ?: "none"
        } else {
            "n/a"
        }

    private fun describe(device: AudioDeviceInfo): String = "${MicRoutePlanner.inputName(device.type)} (id ${device.id})"
}
