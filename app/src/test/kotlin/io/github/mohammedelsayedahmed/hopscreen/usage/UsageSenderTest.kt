package io.github.mohammedelsayedahmed.hopscreen.usage

import io.github.mohammedelsayedahmed.hopscreen.usage.LoopbackServer.Reply
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.time.Instant
import java.util.Random

class UsageSenderTest {

    @get:org.junit.Rule
    val folder = TemporaryFolder()

    private val key = UsageSamples.APP_KEY
    private val now: Instant = Instant.parse("2026-12-13T17:41:05.250Z")
    private val servers = mutableListOf<LoopbackServer>()

    @After
    fun close() = servers.forEach { it.close() }

    private fun server(vararg replies: Reply) = LoopbackServer(*replies).also { servers += it }

    private fun sender(server: LoopbackServer, timeoutMs: Int = 2_000, log: (String) -> Unit = {}) =
        UsageSender(key, HttpTransport(server.url, timeoutMs), Random(7), log)

    private fun events(n: Int): List<UsageEvent> = List(n) { UsageSamples.crash(it) }

    private fun bodyOf(request: LoopbackServer.Request) = JSONArray(request.body)

    // ---- the request ----

    @Test
    fun `a request posts the events as a JSON array with the three headers`() {
        val s = server()
        assertEquals(Outcome.SENT, sender(s).send(events(3), now))
        val request = s.requests.single()
        assertEquals("POST", request.method)
        assertEquals("/api/v0/events", request.path)
        assertEquals(key, request.headers["app-key"])
        assertEquals("application/json", request.headers["content-type"])
        assertEquals("Android/14 Hopscreen/1.1.0 ar-EG", request.headers["user-agent"])
        assertEquals(3, bodyOf(request).length())
    }

    @Test
    fun `each event has the five fields in the form Aptabase reads`() {
        val s = server()
        val all = UsageSamples.props.keys.map { UsageSamples.event(it) }
        sender(s).send(all, now)
        val body = bodyOf(s.requests.single())
        val ids = mutableSetOf<String>()
        for (i in 0 until body.length()) {
            val event = body.getJSONObject(i)
            assertEquals(setOf("timestamp", "sessionId", "eventName", "systemProps", "props"), names(event))
            assertEquals("2026-12-13T17:41:05.250Z", event.getString("timestamp"))
            assertTrue(UsageWire.STAMP.matches(event.getString("timestamp")))
            // The session id is a text of digits: the seconds of now, then 8 random digits.
            val id = event.get("sessionId")
            assertTrue(id is String)
            assertTrue(UsageWire.SESSION.matches(id as String))
            assertEquals(now.epochSecond.toString(), id.dropLast(8))
            ids += id
            assertEquals(all[i].name, event.getString("eventName"))
            val system = event.getJSONObject("systemProps")
            assertEquals(UsageSamples.system.keys, names(system))
            for ((k, v) in UsageSamples.system) assertEquals(k, v, system.get(k))
            assertTrue(system.get("isDebug") is Boolean)
            val props = event.getJSONObject("props")
            assertEquals(all[i].props.keys, names(props))
            for ((k, v) in all[i].props) assertEquals(k, v, props.get(k))
        }
        assertEquals("no two events share a session id", body.length(), ids.size)
    }

    @Test
    fun `the session id stays inside the window Aptabase accepts`() {
        val random = Random(1)
        repeat(1000) {
            val id = UsageWire.sessionId(now, random).toLong()
            assertTrue(id >= now.epochSecond * 100_000_000L)
            assertTrue(id < (now.epochSecond + 1) * 100_000_000L)
        }
        assertEquals("1797183665" + "00000000", UsageWire.sessionId(now, FixedRandom(0)))
        assertEquals("1797183665" + "99999999", UsageWire.sessionId(now, FixedRandom(99_999_999)))
    }

    @Test
    fun `the user agent keeps only printable ASCII`() {
        val system = UsageSamples.system + mapOf("osVersion" to "14\u0000", "locale" to "ar-EG")
        assertEquals("Android/14? Hopscreen/1.1.0 ar-EG", UsageWire.userAgent(system))
    }

    @Test
    fun `one request holds at most 25 events`() {
        val s = server()
        assertThrows(IllegalArgumentException::class.java) { sender(s).send(events(26), now) }
        assertTrue(s.requests.isEmpty())
        assertEquals(Outcome.SENT, sender(s).send(events(25), now))
        assertEquals(25, bodyOf(s.requests.single()).length())
    }

    @Test
    fun `the queue goes out in requests of 25, the oldest first`() {
        val s = server()
        val engine = UsageEngine(UsageStore(File(folder.root, "usage.json"))) { true }
        events(60).forEach(engine::add)
        val again = engine.flush { batch -> sender(s).send(batch, now) }
        assertFalse(again)
        assertEquals(listOf(25, 25, 10), s.requests.map { bodyOf(it).length() })
        val lines = s.requests.flatMap { r -> bodyOf(r).let { b -> (0 until b.length()).map { b.getJSONObject(it).getJSONObject("props").getInt("line") } } }
        assertEquals((0 until 60).toList(), lines)
        assertTrue(engine.state.queue.isEmpty())
    }

    @Test
    fun `an event that fails the check does not leave the phone`() {
        val s = server()
        val bad = UsageEvent(UsageTables.CRASH, UsageSamples.crash(1).props + ("frame" to "John Smith's phone"), UsageSamples.system)
        assertEquals(Outcome.SENT, sender(s).send(listOf(UsageSamples.crash(1), bad, UsageSamples.crash(2)), now))
        assertEquals(2, bodyOf(s.requests.single()).length())
        assertFalse(s.requests.single().body.contains("Smith"))
    }

    @Test
    fun `a batch where no event passes the check makes no request`() {
        val s = server()
        val bad = UsageEvent(UsageTables.CRASH, UsageSamples.crash(1).props + ("line" to -1), UsageSamples.system)
        assertEquals(Outcome.DROPPED, sender(s).send(listOf(bad), now))
        assertTrue(s.requests.isEmpty())
    }

    @Test
    fun `the log line holds the counts and the status only`() {
        val s = server(Reply(429))
        val lines = mutableListOf<String>()
        sender(s, log = { lines += it }).send(events(2), now)
        assertEquals(listOf("usage send: 2 events, status 429, kept"), lines)
    }

    // ---- the outcomes, from a real answer ----

    private fun outcomeOf(reply: Reply, timeoutMs: Int = 2_000): Outcome = sender(server(reply), timeoutMs).send(events(1), now)

    @Test
    fun `HTTP 200 without error is sent`() {
        assertEquals(Outcome.SENT, outcomeOf(Reply(200, "{}")))
        assertEquals(Outcome.SENT, outcomeOf(Reply(200, "")))
        assertEquals(Outcome.SENT, outcomeOf(Reply(200, "{\"error\":null}")))
        assertEquals(Outcome.SENT, outcomeOf(Reply(200, "not json")))
    }

    @Test
    fun `HTTP 200 with error and other 4xx answers are dropped`() {
        assertEquals(Outcome.DROPPED, outcomeOf(Reply(200, "{\"error\":\"app not found\"}")))
        for (status in listOf(400, 401, 403, 404, 413)) assertEquals("$status", Outcome.DROPPED, outcomeOf(Reply(status)))
    }

    @Test
    fun `no answer, 408, 429 and 5xx are kept`() {
        for (status in listOf(408, 429, 500, 502, 503)) assertEquals("$status", Outcome.KEPT, outcomeOf(Reply(status)))
        assertEquals(Outcome.KEPT, outcomeOf(Reply(close = true)))
        assertEquals(Outcome.KEPT, outcomeOf(Reply(delayMs = 1_500), timeoutMs = 300))
    }

    @Test
    fun `no server is no answer, and kept`() {
        // A socket that is bound but not listening holds the port for the whole test (#182): no other socket can
        // listen on it, so the connection is refused. A closed server would free its port for another test's server.
        Socket().use { holder ->
            holder.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
            val url = URL("http://127.0.0.1:${holder.localPort}/api/v0/events")
            val sender = UsageSender(key, HttpTransport(url, 2_000), Random(7)) {}
            assertEquals(Outcome.KEPT, sender.send(events(1), now))
        }
    }

    @Test
    fun `the sender follows no redirect`() {
        val s = server()
        val target = URL(s.url, "/other").toString()
        val r = server(Reply(301, headers = mapOf("Location" to target)))
        assertEquals(Outcome.DROPPED, sender(r).send(events(1), now))
        assertEquals(1, r.requests.size)
        assertTrue(s.requests.isEmpty())
    }

    @Test
    fun `the outcome rules without a network`() {
        assertEquals(Outcome.KEPT, outcome(Answer(null)))
        assertEquals(Outcome.SENT, outcome(Answer(200, "{}")))
        assertEquals(Outcome.SENT, outcome(Answer(200, "[]")))
        assertEquals(Outcome.SENT, outcome(Answer(200, "{\"error\":false}")))
        assertEquals(Outcome.SENT, outcome(Answer(200, "{\"error\":\"\"}")))
        assertEquals(Outcome.DROPPED, outcome(Answer(200, "{\"error\":{\"code\":1}}")))
        assertEquals(Outcome.DROPPED, outcome(Answer(204)))
        assertEquals(Outcome.DROPPED, outcome(Answer(302)))
        assertEquals(Outcome.KEPT, outcome(Answer(599)))
    }

    // ---- the guards ----

    @Test
    fun `the transport goes over https, or plain http only on this computer`() {
        HttpTransport(URL(UsageWire.URL))
        HttpTransport(URL("http://127.0.0.1:9/x"))
        HttpTransport(URL("http://localhost:9/x"))
        assertThrows(IllegalArgumentException::class.java) { HttpTransport(URL("http://eu.aptabase.com/api/v0/events")) }
        assertThrows(IllegalArgumentException::class.java) { HttpTransport(URL("http://10.0.0.2/x")) }
    }

    @Test
    fun `the address is the EU events API`() {
        val url = URL(UsageWire.URL)
        assertEquals("https", url.protocol)
        assertEquals("eu.aptabase.com", url.host)
        assertEquals("/api/v0/events", url.path)
        assertEquals(10_000, UsageWire.TIMEOUT_MS)
        assertEquals(25, UsageWire.BATCH)
    }

    @Test
    fun `a sender needs an EU key`() {
        val t = Transport { _, _ -> Answer(200) }
        for (bad in listOf("", "A-US-123", "A-SH-123", "A-EU-", "A-EU-12 34", "A-EU-" + "1".repeat(65))) {
            assertThrows(bad, IllegalArgumentException::class.java) { UsageSender(bad, t) }
        }
        UsageSender("A-EU-" + "1".repeat(64), t)
    }

    @Test
    fun `the JSON of the systemProps keeps the types`() {
        val json = JSONObject(UsageSamples.system)
        assertEquals("34", json.get("engineVersion"))
        assertEquals(false, json.get("isDebug"))
        assertNull(json.opt("appBuildNumber"))
    }

    /** The names in [o]. The Android stubs that the tests compile against have no `keySet`. */
    private fun names(o: JSONObject): Set<String> = o.keys().asSequence().toSet()

    /** A Random whose nextInt gives [value], to pin the ends of the session id. */
    private class FixedRandom(private val value: Int) : Random() {
        override fun nextInt(bound: Int): Int = value
    }
}
