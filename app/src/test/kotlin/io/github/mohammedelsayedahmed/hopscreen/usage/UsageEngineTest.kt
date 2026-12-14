package io.github.mohammedelsayedahmed.hopscreen.usage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

class UsageEngineTest {

    @get:org.junit.Rule
    val folder = TemporaryFolder()

    private val file: File get() = File(folder.root, "usage.json")

    /** The switch: null before the notice, then true or false. */
    private var switch: Boolean? = null

    private fun engine() = UsageEngine(UsageStore(file)) { switch == true }

    private fun at(text: String): Instant = Instant.parse(text)

    private val system = UsageSamples.system
    private val facts = UsageSamples.monthFacts

    private fun names(state: UsageState) = state.queue.map { it.name }

    @Test
    fun `before the notice nothing is counted or queued and no file is written`() {
        val e = engine()
        e.count(at("2026-12-13T10:00:00Z"), WeekCount.STARTS)
        e.add(UsageSamples.crash(1))
        assertEquals(0, e.tick(at("2026-12-13T10:00:20Z"), system, facts))
        e.forget()
        assertEquals(UsageState(), e.state)
        assertFalse(file.exists())
    }

    @Test
    fun `with the switch off nothing is counted or queued`() {
        switch = false
        val e = engine()
        e.count(at("2026-12-13T10:00:00Z"), WeekCount.STARTS)
        e.add(UsageSamples.crash(1))
        assertEquals(0, e.tick(at("2026-12-13T10:00:20Z"), system, facts))
        assertEquals(UsageState(), e.state)
    }

    @Test
    fun `the first tick queues the install and this month, once`() {
        switch = true
        val e = engine()
        assertEquals(2, e.tick(at("2026-12-13T10:00:20Z"), system, facts))
        assertEquals(listOf("install", "active_month"), names(e.state))
        assertEquals("2026-12-13", e.state.install)
        assertEquals("2026-12", e.state.month)
        val month = e.state.queue[1].props
        assertEquals("2026-12", month["month"])
        assertEquals("0", month["install_age"])
        assertEquals(0, e.tick(at("2026-12-20T10:00:00Z"), system, facts))
        assertEquals(2, e.state.queue.size)
    }

    @Test
    fun `the state survives a new engine on the same file`() {
        switch = true
        engine().tick(at("2026-12-13T10:00:20Z"), system, facts)
        val again = engine()
        assertEquals(0, again.tick(at("2026-12-14T10:00:00Z"), system, facts))
        assertEquals(listOf("install", "active_month"), names(again.state))
    }

    @Test
    fun `without month facts the month waits for a later tick`() {
        switch = true
        val e = engine()
        assertEquals(1, e.tick(at("2026-12-13T10:00:20Z"), system, null))
        assertNull(e.state.month)
        assertEquals(1, e.tick(at("2026-12-13T11:00:00Z"), system, facts))
        assertEquals(listOf("install", "active_month"), names(e.state))
    }

    @Test
    fun `a new month queues active_month with the install age`() {
        switch = true
        val e = engine()
        e.tick(at("2026-12-13T10:00:00Z"), system, facts)
        assertEquals(1, e.tick(at("2027-01-01T00:00:00Z"), system, facts))
        val last = e.state.queue.last()
        assertEquals("active_month", last.name)
        assertEquals("2027-01", last.props["month"])
        assertEquals("1", last.props["install_age"])
        assertEquals(1, e.state.queue.count { it.name == "install" })
    }

    @Test
    fun `an active_month that fails the check is not queued and the month counts as done`() {
        switch = true
        val e = engine()
        assertEquals(1, e.tick(at("2026-12-13T10:00:00Z"), system, facts + ("phone" to "iphone")))
        assertEquals(listOf("install"), names(e.state))
        assertEquals("2026-12", e.state.month)
    }

    @Test
    fun `counts go to the week of the moment and mark its day`() {
        switch = true
        val e = engine()
        e.count(at("2026-12-13T08:00:00Z"), WeekCount.STARTS) // Sunday of 2026-W50
        e.count(at("2026-12-13T09:00:00Z"), WeekCount.STARTS)
        e.count(at("2026-12-14T08:00:00Z"), WeekCount.STARTS) // Monday of 2026-W51
        e.count(at("2026-12-15T08:00:00Z"), WeekCount.MINUTES, 42)
        assertEquals(WeekCounts(64, mapOf("starts" to 2)), e.state.weeks["2026-W50"])
        assertEquals(WeekCounts(3, mapOf("starts" to 1, "minutes" to 42)), e.state.weeks["2026-W51"])
    }

    @Test
    fun `a count that is not a day of use leaves the days as they are`() {
        switch = true
        val e = engine()
        e.count(at("2026-12-14T08:00:00Z"), WeekCount.UPDATE_INSTALLS, dayOfUse = false) // Monday
        assertEquals(WeekCounts(0, mapOf("update_installs" to 1)), e.state.weeks["2026-W51"])
        e.count(at("2026-12-15T08:00:00Z"), WeekCount.STARTS) // Tuesday
        assertEquals(WeekCounts(2, mapOf("update_installs" to 1, "starts" to 1)), e.state.weeks["2026-W51"])
    }

    @Test
    fun `a count stops at its highest value and a count of 0 or less is ignored`() {
        switch = true
        val e = engine()
        val now = at("2026-12-14T08:00:00Z")
        e.count(now, WeekCount.MINUTES, 20_000)
        e.count(now, WeekCount.MINUTES, 20_000)
        e.count(now, WeekCount.STARTS, Int.MAX_VALUE)
        e.count(now, WeekCount.STARTS, Int.MAX_VALUE)
        e.count(now, WeekCount.RECONNECTS, 0)
        e.count(now, WeekCount.RECONNECTS, -5)
        assertEquals(mapOf("minutes" to 20_160, "starts" to 10_000), e.state.weeks.getValue("2026-W51").counts)
    }

    @Test
    fun `a week that ended becomes one week_summary with every count`() {
        switch = true
        val e = engine()
        e.tick(at("2026-12-07T10:00:00Z"), system, facts)
        e.count(at("2026-12-08T10:00:00Z"), WeekCount.SESSIONS, 2)
        e.count(at("2026-12-10T10:00:00Z"), WeekCount.SESSIONS_PICTURE)
        e.count(at("2026-12-14T10:00:00Z"), WeekCount.STARTS)
        assertEquals(1, e.tick(at("2026-12-14T10:00:20Z"), system, facts))
        val summary = e.state.queue.last()
        assertEquals("week_summary", summary.name)
        assertEquals("2026-W50", summary.props["week"])
        assertEquals(2, summary.props["days_used"])
        assertEquals(2, summary.props["sessions"])
        assertEquals(1, summary.props["sessions_picture"])
        assertEquals(0, summary.props["starts"])
        assertEquals(UsageTables.EVENTS.getValue("week_summary").keys, summary.props.keys)
        assertEquals(setOf("2026-W51"), e.state.weeks.keys)
    }

    @Test
    fun `week 53 is sent in 2027`() {
        switch = true
        val e = engine()
        e.tick(at("2026-12-28T10:00:00Z"), system, facts)
        e.count(at("2026-12-31T23:30:00Z"), WeekCount.STARTS)
        e.count(at("2027-01-03T23:59:59Z"), WeekCount.STARTS)
        assertEquals(0, e.tick(at("2027-01-03T23:59:59Z"), system, null))
        assertTrue(e.state.queue.none { it.name == "week_summary" })
        assertEquals(1, e.tick(at("2027-01-04T00:00:00Z"), system, null))
        val summary = e.state.queue.last()
        assertEquals("2026-W53", summary.props["week"])
        assertEquals(2, summary.props["starts"])
        assertEquals(2, summary.props["days_used"])
    }

    @Test
    fun `a past week with no count sends nothing and goes`() {
        switch = true
        UsageStore(file).write(UsageState(install = "2026-12-01", month = "2026-12", weeks = mapOf("2026-W49" to WeekCounts(1))))
        val e = engine()
        assertEquals(0, e.tick(at("2026-12-14T10:00:00Z"), system, facts))
        assertTrue(e.state.weeks.isEmpty())
        assertTrue(e.state.queue.isEmpty())
    }

    @Test
    fun `add queues an event that passes the check and drops one that fails`() {
        switch = true
        val e = engine()
        e.add(UsageSamples.crash(12))
        e.add(UsageSamples.crash(12).let { it.copy(props = it.props + ("message" to "boom")) })
        e.add(UsageSamples.crash(100_000))
        assertEquals(listOf(12), e.state.queue.map { it.props["line"] })
    }

    @Test
    fun `the queue keeps at most 100 events and the oldest go first`() {
        switch = true
        val e = engine()
        for (i in 1..105) e.add(UsageSamples.crash(i))
        assertEquals(UsageTables.MAX_QUEUE, e.state.queue.size)
        assertEquals(6, e.state.queue.first().props["line"])
        e.tick(at("2026-12-13T10:00:00Z"), system, facts)
        assertEquals(UsageTables.MAX_QUEUE, e.state.queue.size)
        assertEquals(listOf("install", "active_month"), names(e.state).takeLast(2))
        assertEquals(8, e.state.queue.first().props["line"])
    }

    @Test
    fun `forget empties the queue and the week counts and keeps the install day`() {
        switch = true
        val e = engine()
        e.tick(at("2026-12-13T10:00:00Z"), system, facts)
        e.count(at("2026-12-13T11:00:00Z"), WeekCount.STARTS)
        e.add(UsageSamples.crash(3))
        e.forget()
        val expected = UsageState(install = "2026-12-13", month = "2026-12")
        assertEquals(expected, e.state)
        assertEquals(expected, UsageStore(file).read())
    }

    @Test
    fun `a switch-on after forget counts no second install`() {
        switch = true
        val e = engine()
        e.tick(at("2026-12-13T10:00:00Z"), system, facts)
        switch = false
        e.forget()
        switch = true
        assertEquals(0, e.tick(at("2026-12-20T10:00:00Z"), system, facts))
        assertTrue(e.state.queue.isEmpty())
        assertEquals(1, e.tick(at("2027-01-02T10:00:00Z"), system, facts))
        assertEquals(listOf("active_month"), names(e.state))
    }

    @Test
    fun `a tick with the switch off forgets what was kept`() {
        switch = true
        val e = engine()
        e.tick(at("2026-12-13T10:00:00Z"), system, facts)
        e.count(at("2026-12-13T11:00:00Z"), WeekCount.STARTS)
        switch = false
        assertEquals(0, e.tick(at("2026-12-13T12:00:00Z"), system, facts))
        assertEquals(UsageState(install = "2026-12-13", month = "2026-12"), e.state)
    }

    @Test
    fun `a file that cannot be written keeps the state in memory`() {
        switch = true
        File(folder.root, "usage.json.tmp").mkdir()
        val e = engine()
        e.count(at("2026-12-13T11:00:00Z"), WeekCount.STARTS)
        assertEquals(mapOf("starts" to 1), e.state.weeks.getValue("2026-W50").counts)
        assertFalse(file.exists())
    }
}
