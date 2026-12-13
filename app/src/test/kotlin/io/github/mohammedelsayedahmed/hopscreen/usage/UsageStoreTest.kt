package io.github.mohammedelsayedahmed.hopscreen.usage

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UsageStoreTest {

    @get:org.junit.Rule
    val folder = TemporaryFolder()

    private val file: File get() = File(folder.root, "usage.json")
    private val store: UsageStore get() = UsageStore(file)

    private fun queued(e: UsageEvent) = JSONObject()
        .put("eventName", e.name).put("props", JSONObject(e.props)).put("systemProps", JSONObject(e.system))

    @Test
    fun `no file reads as a fresh state`() {
        assertEquals(UsageState(), store.read())
    }

    @Test
    fun `a state comes back as it was written`() {
        val state = UsageState(
            install = "2026-12-13",
            month = "2026-12",
            weeks = mapOf("2026-W50" to WeekCounts(0b1000001, mapOf("starts" to 2, "minutes" to 30))),
            queue = UsageTables.EVENTS.keys.map(UsageSamples::event),
            exitsSeen = 1_765_000_000_000L,
            aaResolution = "1080p",
        )
        store.write(state)
        assertEquals(state, store.read())
    }

    @Test
    fun `an exit time or a picture size that is not valid reads as unknown`() {
        file.writeText("""{"install":"2026-12-13","exitsSeen":-5,"aaResolution":"4K"}""")
        assertNull(store.read().exitsSeen)
        assertNull(store.read().aaResolution)
        file.writeText("""{"install":"2026-12-13","exitsSeen":"soon","aaResolution":7}""")
        assertNull(store.read().exitsSeen)
        assertNull(store.read().aaResolution)
    }

    @Test
    fun `a write leaves no temp file and replaces the old file`() {
        store.write(UsageState(install = "2026-12-13"))
        store.write(UsageState(install = "2026-12-14"))
        assertEquals("2026-12-14", store.read().install)
        assertEquals(listOf("usage.json"), folder.root.list()!!.toList())
    }

    @Test
    fun `a broken file reads as a fresh state`() {
        file.writeText("{not json")
        assertEquals(UsageState(), store.read())
        file.writeText("[1, 2]")
        assertEquals(UsageState(), store.read())
    }

    @Test
    fun `a file that cannot be read gives a fresh state`() {
        store.write(UsageState(install = "2026-12-13"))
        assumeTrue("needs a user that file modes stop", file.setReadable(false) && !file.canRead())
        try {
            assertEquals(UsageState(), store.read())
        } finally {
            file.setReadable(true)
        }
    }

    @Test
    fun `each broken part is left out`() {
        val good = UsageSamples.crash(7)
        val badProp = UsageSamples.event(UsageTables.CAR_MONTH).let { it.copy(props = it.props + ("brand_text" to "LSV12345")) }
        val json = JSONObject()
            .put("install", "13-12-2026")
            .put("month", "2026-13")
            .put("weeks", JSONObject()
                .put("2026-W54", JSONObject().put("starts", 1))
                .put("2026-W50", JSONObject()
                    .put("days", 0x1FF)
                    .put("starts", 3)
                    .put("unknown", 4)
                    .put("reconnects", -2)
                    .put("minutes", 99_999)
                    .put("sessions", "5"))
                .put("2026-W51", "not an object"))
            .put("queue", JSONArray()
                .put(queued(good))
                .put(queued(badProp))
                .put("not an object")
                .put(JSONObject().put("eventName", "install"))
                .put(JSONObject().put("eventName", 5).put("props", JSONObject()).put("systemProps", JSONObject())))
        file.writeText(json.toString())
        val state = store.read()
        assertNull(state.install)
        assertNull(state.month)
        assertEquals(mapOf("2026-W50" to WeekCounts(0x7F, mapOf("starts" to 3, "minutes" to 20_160))), state.weeks)
        assertEquals(listOf(good), state.queue)
    }

    @Test
    fun `a queue longer than the limit keeps the newest events`() {
        val queue = JSONArray()
        for (i in 1..130) queue.put(queued(UsageSamples.crash(i)))
        file.writeText(JSONObject().put("queue", queue).toString())
        val read = store.read().queue
        assertEquals(UsageTables.MAX_QUEUE, read.size)
        assertEquals(31, read.first().props["line"])
        assertEquals(130, read.last().props["line"])
    }

    @Test
    fun `a week with no count stays with its days`() {
        store.write(UsageState(weeks = mapOf("2026-W50" to WeekCounts(days = 1))))
        val week = store.read().weeks.getValue("2026-W50")
        assertEquals(1, week.days)
        assertFalse(week.hasCounts())
        assertTrue(WeekCounts(0, mapOf("starts" to 1)).hasCounts())
    }
}
