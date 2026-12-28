package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.os.SystemClock
import io.github.mohammedelsayedahmed.hopscreen.aa.AaFraming
import io.github.mohammedelsayedahmed.hopscreen.aa.AaIdentity
import io.github.mohammedelsayedahmed.hopscreen.aa.AaProtobuf
import io.github.mohammedelsayedahmed.hopscreen.aa.AaServiceDiscovery
import io.github.mohammedelsayedahmed.hopscreen.aa.AaSessionProbe
import io.github.mohammedelsayedahmed.hopscreen.aa.AaStatusLog
import io.github.mohammedelsayedahmed.hopscreen.aa.AaTlsChannel
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult.HandshakeStatus
import javax.net.ssl.SSLEngineResult.Status

/**
 * The phone's side of an Android Auto session: real encryption and real messages, over 127.0.0.1. The app's own
 * [AaSessionProbe] talks to it, so a check sees what the app sends and what it does with each message.
 */
internal class FakePhone(private val bench: Bench) {
    /** One message of the app. */
    private class Got(val channel: Int, val id: Int, val body: ByteArray)

    private val got = CopyOnWriteArrayList<Got>()
    private val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
    @Volatile private var channel: AaTlsChannel? = null
    @Volatile private var ended = false
    lateinit var session: AaSessionProbe
        private set

    /** Starts the app's session for [rig] and waits until it can take a key. */
    fun connect(rig: CarRig, newScreen: Boolean = true) {
        Thread({
            try {
                serve(server.accept())
            } catch (e: Exception) {
                if (!ended) bench.say("INFO the made-up phone stopped: $e")
            }
        }, "made-up phone").start()
        session = AaSessionProbe(bench.app, AaSessionProbe.Config(port = server.localPort, newScreen = newScreen))
        // As CarSession does.
        session.onExit = rig.display::openHome
        session.start()
        checkNotNull(waitUntil { session.isConnectionActive && channel != null }) { "no session" }
        askForServices()
        val input = AaServiceDiscovery.CHANNEL_INPUT_SOURCE
        channel!!.sendChannelControl(input, AaFraming.MSG_CHANNEL_OPEN_REQUEST, AaProtobuf.Writer().int(1, 0).int(2, input).build())
        checkNotNull(waitUntil { AaSessionProbe.takesKeys }) { "no channel for keys" }
    }

    /** Asks what the car has, as at the start of each connection, and gives the app's answer. The size is in it. */
    fun askForServices(): List<Byte> {
        fun answers() = bodies(AaFraming.CHANNEL_CONTROL, AaFraming.MSG_SERVICE_DISCOVERY_RESPONSE)
        val before = answers().size
        channel!!.sendControlEncrypted(AaFraming.MSG_SERVICE_DISCOVERY_REQUEST, ByteArray(0))
        checkNotNull(waitUntil { answers().size > before }) { "no list of services" }
        return answers().last().toList()
    }

    private fun serve(socket: Socket) {
        val input = DataInputStream(socket.getInputStream())
        val output = socket.getOutputStream()
        record(input)
        output.write(AaFraming.controlMessage(AaFraming.MSG_VERSION_RESPONSE, byteArrayOf(0, 1, 0, 6, 0, 0)))
        val engine = AaIdentity.load(bench.app).sslContext.createSSLEngine().apply {
            useClientMode = false
            enabledProtocols = arrayOf("TLSv1.2")
            beginHandshake()
        }
        handshake(engine, { record(input).let { it.copyOfRange(2, it.size) } }) {
            output.write(AaFraming.controlMessage(AaFraming.MSG_ENCAPSULATED_SSL, it))
        }
        val channel = AaTlsChannel(engine, input, output, DiagnosticLogger(bench.app, "made-up-phone"))
        this.channel = channel
        keepAlive(channel)
        while (true) {
            val message = channel.receiveMessage()
            if (message.payload.size >= 2) got += Got(message.channelId, AaFraming.u16(message.payload, 0), message.payload.copyOfRange(2, message.payload.size))
        }
    }

    private fun record(input: DataInputStream): ByteArray {
        input.readUnsignedShort()
        return ByteArray(input.readUnsignedShort()).also(input::readFully)
    }

    private fun handshake(engine: SSLEngine, receive: () -> ByteArray, send: (ByteArray) -> Unit) {
        val out = ByteBuffer.allocate(40_000)
        val plain = ByteBuffer.allocate(40_000)
        var pending = ByteBuffer.allocate(0)
        while (true) when (engine.handshakeStatus) {
            HandshakeStatus.NEED_TASK -> engine.delegatedTask?.run()
            HandshakeStatus.NEED_WRAP -> {
                out.clear()
                engine.wrap(ByteBuffer.allocate(0), out)
                out.flip()
                send(ByteArray(out.remaining()).also(out::get))
            }
            HandshakeStatus.NEED_UNWRAP -> {
                if (!pending.hasRemaining()) pending = ByteBuffer.wrap(receive())
                plain.clear()
                if (engine.unwrap(pending, plain).status == Status.BUFFER_UNDERFLOW) {
                    pending = ByteBuffer.wrap(ByteArray(pending.remaining()).also(pending::get) + receive())
                }
            }
            else -> return
        }
    }

    /** As a phone does. Without any message, the app ends the session after 15 s. */
    private fun keepAlive(channel: AaTlsChannel) = Thread({
        while (!ended) {
            runCatching { channel.sendControlEncrypted(AaFraming.MSG_PING_REQUEST, AaProtobuf.Writer().varint(1, System.nanoTime() / 1000).build()) }
            SystemClock.sleep(1000)
        }
    }, "made-up phone, ping").start()

    private fun send(channelId: Int, id: Int, body: ByteArray) = channel!!.sendChannelSpecific(channelId, id, body)

    /** One video picture. Nothing decodes it, but the app counts it. */
    fun sendVideo() = send(AaServiceDiscovery.CHANNEL_MEDIA_SINK_VIDEO, AaFraming.MSG_MEDIA_DATA, ByteArray(8) + byteArrayOf(0, 0, 0, 1, 0x41, 1, 2, 3))

    /** Android Auto gives the screen back: the driver tapped its exit icon, or the phone's screen went off. */
    fun leaveScreen(phoneScreenOff: Boolean = false) = send(
        AaServiceDiscovery.CHANNEL_MEDIA_SINK_VIDEO, AaFraming.MSG_MEDIA_VIDEO_FOCUS_REQUEST,
        AaProtobuf.Writer().int(2, 2).int(3, if (phoneScreenOff) 1 else 0).build(),
    )

    fun askForNight() = send(AaServiceDiscovery.CHANNEL_SENSOR, AaFraming.MSG_SENSOR_REQUEST, AaProtobuf.Writer().int(1, 10).build())

    fun play(song: MadeUpSong) {
        send(AaServiceDiscovery.CHANNEL_MEDIA_PLAYBACK_STATUS, AaStatusLog.MSG_PLAYBACK_METADATA, song.metadata())
        send(AaServiceDiscovery.CHANNEL_MEDIA_PLAYBACK_STATUS, AaStatusLog.MSG_PLAYBACK_STATUS, song.status())
    }

    fun sendCalls(vararg calls: MadeUpCall) = send(AaServiceDiscovery.CHANNEL_PHONE_STATUS, AaStatusLog.MSG_PHONE_STATUS, MadeUpCall.status(*calls))

    private fun bodies(channelId: Int, id: Int) = got.filter { it.channel == channelId && it.id == id }.map { it.body }
    private fun field(body: ByteArray, number: Int) = AaProtobuf.parse(body).first { it.number == number }

    /** What the app said about the screen: 1 is "Android Auto keeps it", 2 is "the car takes it". */
    fun screenAnswers(): List<Long> =
        bodies(AaServiceDiscovery.CHANNEL_MEDIA_SINK_VIDEO, AaFraming.MSG_MEDIA_VIDEO_FOCUS_NOTIFICATION).map { field(it, 1).varint }

    /** The keys that the app sent, as "code down" and "code up". */
    fun keys(): List<String> = bodies(AaServiceDiscovery.CHANNEL_INPUT_SOURCE, AaFraming.MSG_INPUT_REPORT)
        .mapNotNull { body -> AaProtobuf.parse(body).firstOrNull { it.number == 4 }?.bytes }
        .map { keyEvent ->
            val key = field(keyEvent, 1).bytes!!
            "${field(key, 1).varint} ${if (field(key, 2).varint == 1L) "down" else "up"}"
        }

    /** What the app said about the night: true for night. */
    fun nights(): List<Boolean> = bodies(AaServiceDiscovery.CHANNEL_SENSOR, AaFraming.MSG_SENSOR_EVENT)
        .mapNotNull { body -> AaProtobuf.parse(body).firstOrNull { it.number == 10 }?.bytes }
        .map { field(it, 1).varint == 1L }

    fun end() {
        ended = true
        if (::session.isInitialized) session.stop()
        // The app says goodbye first.
        SystemClock.sleep(500)
        server.close()
    }
}
