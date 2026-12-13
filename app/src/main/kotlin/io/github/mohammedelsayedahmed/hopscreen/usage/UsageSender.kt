package io.github.mohammedelsayedahmed.hopscreen.usage

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Random

/** What a request to Aptabase gave: the HTTP status and the answer's text, or a null status when nothing came back. */
internal data class Answer(val status: Int?, val body: String? = null)

/** What became of the events of one request. */
internal enum class Outcome {
    /** Aptabase took the request. The events leave the queue. */
    SENT,

    /** Aptabase refused it, and a resend changes nothing. The events leave the queue. */
    DROPPED,

    /** No answer, or an answer that asks for a later try. The events stay in the queue. */
    KEPT,
}

/**
 * What became of a request, from its answer (AgDR-0019):
 * - HTTP 200 without `error`: sent;
 * - no answer, 408, 429 or 5xx: kept for the retry;
 * - HTTP 200 with `error` (for example a key that Aptabase does not know), and every other answer: dropped.
 */
internal fun outcome(answer: Answer): Outcome {
    val status = answer.status ?: return Outcome.KEPT
    return when {
        status == 408 || status == 429 || status >= 500 -> Outcome.KEPT
        status == 200 -> if (hasError(answer.body)) Outcome.DROPPED else Outcome.SENT
        else -> Outcome.DROPPED
    }
}

/** True when an answer is a JSON object with an `error` that is not null, empty or false. */
private fun hasError(body: String?): Boolean {
    if (body.isNullOrBlank()) return false
    val answer = try {
        JSONTokener(body).nextValue()
    } catch (e: Exception) {
        return false
    }
    if (answer !is JSONObject || !answer.has("error")) return false
    val error = answer.opt("error")
    return error != null && error != JSONObject.NULL && error != false && error != ""
}

/** Posts one request. The real one goes to Aptabase. A unit test uses a stand-in on the loopback address. */
internal fun interface Transport {
    fun post(body: ByteArray, headers: Map<String, String>): Answer
}

/**
 * Posts with [HttpURLConnection] to [url], an `https` address. It follows no redirect: a redirect is an answer like
 * any other, and is dropped. Only a unit test may give an `http` address, and only one on this computer.
 */
internal class HttpTransport(private val url: URL, private val timeoutMs: Int = UsageWire.TIMEOUT_MS) : Transport {

    init {
        require(url.protocol == "https" || (url.protocol == "http" && isLoopback(url.host))) {
            "usage events go over https only"
        }
    }

    override fun post(body: ByteArray, headers: Map<String, String>): Answer {
        val connection = try {
            url.openConnection() as HttpURLConnection
        } catch (e: IOException) {
            return Answer(null)
        }
        return try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.useCaches = false
            connection.requestMethod = "POST"
            connection.doOutput = true
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            val stream = if (status >= 400) connection.errorStream else connection.inputStream
            Answer(status, stream?.use { readLimited(it) })
        } catch (e: IOException) {
            Answer(null)
        } finally {
            connection.disconnect()
        }
    }

    /** At most [UsageWire.ANSWER_LIMIT] bytes. `InputStream.readNBytes` needs Android 13, so this reads by hand. */
    private fun readLimited(stream: InputStream): String {
        val buffer = ByteArray(UsageWire.ANSWER_LIMIT)
        var size = 0
        while (size < buffer.size) {
            val n = stream.read(buffer, size, buffer.size - size)
            if (n < 0) break
            size += n
        }
        return String(buffer, 0, size, Charsets.UTF_8)
    }

    private fun isLoopback(host: String): Boolean = host == "127.0.0.1" || host == "localhost" || host == "[::1]" || host == "::1"
}

/** The form of a request to Aptabase's `v0` event API. */
internal object UsageWire {
    const val URL = "https://eu.aptabase.com/api/v0/events"

    /** Events in one request, at most. */
    const val BATCH = 25

    /** The connect and the read timeout, each. */
    const val TIMEOUT_MS = 10_000

    /** The most bytes of an answer that the sender reads. */
    const val ANSWER_LIMIT = 65_536

    /** An event's `timestamp`: UTC with milliseconds, such as `2026-12-13T17:41:00.000Z`. */
    val STAMP = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}\\.[0-9]{3}Z")

    /** A numeric `sessionId`: the seconds since 1970 (10 digits) and 8 more digits. */
    val SESSION = Regex("[1-9][0-9]{17}")

    private val STAMP_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    fun stamp(now: Instant): String = STAMP_FORMAT.format(now)

    /**
     * A new numeric `sessionId`: the seconds since 1970 times 100,000,000, plus a random part below 100,000,000.
     * Aptabase refuses one that starts more than 7 days ago or more than 10 minutes ahead.
     */
    fun sessionId(now: Instant, random: Random): String = (now.epochSecond * 100_000_000L + random.nextInt(100_000_000)).toString()

    /**
     * The `User-Agent`: `Android/{osVersion} Hopscreen/{appVersion} {locale}`, in printable ASCII. Aptabase makes the
     * day's anonymous user from it and the IP address, and keeps neither.
     */
    fun userAgent(system: Map<String, Any>): String {
        val text = "Android/${system["osVersion"]} Hopscreen/${system["appVersion"]} ${system["locale"]}".trim()
        return text.map { if (it in ' '..'~') it else '?' }.joinToString("")
    }
}

/**
 * Sends a batch of queued events to Aptabase with [key]. Each event goes through [checked] once more on its way out,
 * and gets its `timestamp` and a new `sessionId` now, so no two events share an id. The sender writes one log line for
 * each request: the number of events, the status and the outcome, and nothing else.
 */
internal class UsageSender(
    private val key: String,
    private val transport: Transport,
    private val random: Random = SecureRandom(),
    private val log: (String) -> Unit = {},
) {

    init {
        require(UsageKey.PATTERN.matches(key)) { "not an EU usage key" }
    }

    /** Posts [events], at most [UsageWire.BATCH] of them, with the time [now]. */
    fun send(events: List<UsageEvent>, now: Instant): Outcome {
        require(events.size <= UsageWire.BATCH) { "at most ${UsageWire.BATCH} events in one request" }
        val out = events.mapNotNull(::checked)
        if (out.isEmpty()) {
            log("usage send: 0 of ${events.size} events passed the check, dropped")
            return Outcome.DROPPED
        }
        val answer = transport.post(body(out, now), headers(out.first().system))
        val result = outcome(answer)
        log("usage send: ${out.size} events, status ${answer.status ?: "none"}, ${result.name.lowercase()}")
        return result
    }

    /** The JSON array of a request. */
    fun body(events: List<UsageEvent>, now: Instant): ByteArray {
        val stamp = UsageWire.stamp(now)
        val array = JSONArray()
        for (event in events) {
            array.put(
                JSONObject()
                    .put("timestamp", stamp)
                    .put("sessionId", UsageWire.sessionId(now, random))
                    .put("eventName", event.name)
                    .put("systemProps", JSONObject(event.system))
                    .put("props", JSONObject(event.props)),
            )
        }
        return array.toString().toByteArray(Charsets.UTF_8)
    }

    /** The headers of a request. */
    fun headers(system: Map<String, Any>): Map<String, String> = linkedMapOf(
        "App-Key" to key,
        "Content-Type" to "application/json",
        "User-Agent" to UsageWire.userAgent(system),
    )
}
