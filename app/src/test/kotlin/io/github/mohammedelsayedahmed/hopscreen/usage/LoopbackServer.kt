package io.github.mohammedelsayedahmed.hopscreen.usage

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A small HTTP server on the loopback address, the stand-in for Aptabase in the unit tests. It answers each request
 * with the next [Reply], or with HTTP 200 and `{}` when none is left, and keeps every request it got.
 */
internal class LoopbackServer(vararg replies: Reply) : Closeable {

    /** One answer. [close] closes the connection without an answer. [delayMs] waits before it answers. */
    data class Reply(
        val status: Int = 200,
        val body: String = "{}",
        val headers: Map<String, String> = emptyMap(),
        val delayMs: Long = 0,
        val close: Boolean = false,
    )

    /** One request as it came. Header names are in lower case. */
    data class Request(val method: String, val path: String, val headers: Map<String, String>, val body: String)

    private val replies = ConcurrentLinkedQueue(replies.toList())
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val requests: MutableList<Request> = CopyOnWriteArrayList()

    val url: URL get() = URL("http://127.0.0.1:${socket.localPort}/api/v0/events")

    init {
        Thread({ serve() }, "loopback-server").apply { isDaemon = true }.start()
    }

    private fun serve() {
        while (!socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (e: IOException) {
                return
            }
            try {
                client.use { handle(it) }
            } catch (e: Exception) {
                // The client went away, for example after its timeout.
            }
        }
    }

    private fun handle(client: Socket) {
        val input = client.getInputStream()
        val head = readHead(input).split("\r\n")
        val (method, path) = head.first().split(" ").let { it[0] to it[1] }
        val headers = head.drop(1).filter { it.contains(':') }.associate {
            it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim()
        }
        val length = headers["content-length"]?.toInt() ?: 0
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(body, read, length - read)
            if (n < 0) break
            read += n
        }
        requests += Request(method, path, headers, String(body, 0, read, Charsets.UTF_8))
        val reply = replies.poll() ?: Reply()
        if (reply.delayMs > 0) Thread.sleep(reply.delayMs)
        if (reply.close) return
        val bytes = reply.body.toByteArray(Charsets.UTF_8)
        val extra = reply.headers.entries.joinToString("") { "${it.key}: ${it.value}\r\n" }
        val out = client.getOutputStream()
        out.write(
            ("HTTP/1.1 ${reply.status} Answer\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\n" +
                "Connection: close\r\n$extra\r\n").toByteArray(Charsets.US_ASCII),
        )
        out.write(bytes)
        out.flush()
    }

    private fun readHead(input: InputStream): String {
        val head = ByteArrayOutputStream()
        var last4 = 0
        while (true) {
            val b = input.read()
            if (b < 0) break
            head.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) break
        }
        return head.toString(Charsets.US_ASCII.name()).trimEnd()
    }

    override fun close() = socket.close()
}
