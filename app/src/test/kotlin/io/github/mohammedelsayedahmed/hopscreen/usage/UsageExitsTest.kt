package io.github.mohammedelsayedahmed.hopscreen.usage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

/** The exit counts (crashes, ANRs, native crashes) and the kept values of the engine. */
class UsageExitsTest {

    @get:org.junit.Rule
    val folder = TemporaryFolder()

    private val file: File get() = File(folder.root, "usage.json")
    private var switch: Boolean? = true

    private fun engine() = UsageEngine(UsageStore(file)) { switch == true }

    private val now: Instant = Instant.parse("2026-12-14T09:00:00Z")

    // The values of ApplicationExitInfo.REASON_CRASH, REASON_CRASH_NATIVE, REASON_ANR and REASON_USER_REQUESTED.
    private val crash = 4
    private val native = 5
    private val anr = 6
    private val userRequested = 10

    private fun counts(e: UsageEngine) = e.state.weeks.values.singleOrNull()?.counts ?: emptyMap()

    @Test
    fun `the first look keeps the newest exit and counts nothing`() {
        val e = engine()
        e.countExits(now, listOf(AppExit(1_000, crash), AppExit(2_000, anr)))
        assertEquals(2_000L, e.state.exitsSeen)
        assertTrue(e.state.weeks.isEmpty())
    }

    @Test
    fun `a first look with no exits keeps 0, so the next crash counts`() {
        val e = engine()
        e.countExits(now, emptyList())
        assertEquals(0L, e.state.exitsSeen)
        e.countExits(now, listOf(AppExit(5_000, crash)))
        assertEquals(mapOf("crashes" to 1), counts(e))
    }

    @Test
    fun `a later look counts only newer crashes, ANRs and native crashes`() {
        val e = engine()
        e.countExits(now, listOf(AppExit(1_000, crash)))
        e.countExits(
            now,
            listOf(
                AppExit(1_000, crash), AppExit(3_000, crash), AppExit(4_000, crash), AppExit(5_000, anr),
                AppExit(6_000, native), AppExit(7_000, userRequested),
            ),
        )
        assertEquals(mapOf("crashes" to 2, "anrs" to 1, "native_crashes" to 1), counts(e))
        assertEquals(7_000L, e.state.exitsSeen)
        // The same exits a second time count nothing more.
        e.countExits(now, listOf(AppExit(5_000, anr), AppExit(7_000, userRequested)))
        assertEquals(mapOf("crashes" to 2, "anrs" to 1, "native_crashes" to 1), counts(e))
    }

    @Test
    fun `before the notice no file is written`() {
        switch = null
        val e = engine()
        e.countExits(now, listOf(AppExit(1_000, crash)))
        assertNull(e.state.exitsSeen)
        assertFalse(file.exists())
    }

    @Test
    fun `a look while the counts are not allowed is not done, and the first allowed look keeps the time`() {
        switch = null
        val e = engine()
        assertFalse(e.countExits(now, listOf(AppExit(1_000, crash))))
        // "OK" on the notice: the look runs again, counts nothing and keeps the newest exit.
        switch = true
        assertTrue(e.countExits(now, listOf(AppExit(1_000, crash))))
        assertEquals(1_000L, e.state.exitsSeen)
        assertTrue(e.state.weeks.isEmpty())
        // A crash after "OK" is counted at the next start.
        assertTrue(e.countExits(now, listOf(AppExit(1_000, crash), AppExit(3_000, crash))))
        assertEquals(mapOf("crashes" to 1), counts(e))
    }

    @Test
    fun `with the switch off the time moves on, so a later switch-on counts no old crash`() {
        val e = engine()
        e.countExits(now, listOf(AppExit(1_000, crash)))
        switch = false
        e.countExits(now, listOf(AppExit(2_000, crash)))
        assertEquals(2_000L, e.state.exitsSeen)
        assertTrue(e.state.weeks.isEmpty())
        switch = true
        e.countExits(now, listOf(AppExit(2_000, crash)))
        assertTrue(e.state.weeks.isEmpty())
    }

    @Test
    fun `the exit time and the picture size stay through a tick, forget and a new start`() {
        val e = engine()
        e.countExits(now, listOf(AppExit(1_000, crash)))
        e.noteAaResolution("720p")
        e.tick(now, UsageSamples.system, UsageSamples.monthFacts)
        e.forget()
        val again = engine()
        assertEquals(1_000L, again.state.exitsSeen)
        assertEquals("720p", again.state.aaResolution)
    }

    @Test
    fun `only a picture size of the table is kept, and only with the counts on`() {
        val e = engine()
        e.noteAaResolution("1080p")
        e.noteAaResolution("4K")
        assertEquals("1080p", e.state.aaResolution)
        switch = false
        e.noteAaResolution("480p")
        assertEquals("1080p", e.state.aaResolution)
    }

    @Test
    fun `active_month is due once in each month`() {
        val e = engine()
        assertTrue(e.monthDue(now))
        e.tick(now, UsageSamples.system, UsageSamples.monthFacts)
        assertFalse(e.monthDue(now))
        assertTrue(e.monthDue(Instant.parse("2027-01-01T00:00:00Z")))
    }
}
