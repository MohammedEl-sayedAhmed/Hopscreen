package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.FakeSharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.`when`

/** The car test checklist (#219): the table of tests, and the stored answers. */
class CarTestsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val wheel = CarTests.ALL.first { it.id == "wheel-hold-locked" }
    private val music = CarTests.ALL.first { it.id == "music-bluetooth" }

    @Test
    fun `the tests keep their order and their ids`() {
        assertEquals(
            listOf(
                "aa-page-buttons", "aa-home-key", "aa-call-buttons", "aa-call-card",
                "wheel-hold-no-cable", "wheel-hold-cable", "wheel-hold-locked", "wheel-hold-home",
                "hey-google-number", "maps-search", "music-bluetooth",
            ),
            CarTests.ALL.map { it.id },
        )
    }

    @Test
    fun `no test uses the id of an old one so an old answer never shows`() {
        val old = setOf("phone-settings", "setting-always", "wheel-unlocked", "wheel-locked", "hey-google-locked", "plug-locked")
        assertEquals(emptySet<String>(), CarTests.ALL.map { it.id }.toSet() intersect old)
    }

    @Test
    fun `every id is unique and every test has at least two results`() {
        assertEquals(CarTests.ALL.size, CarTests.ALL.map { it.id }.toSet().size)
        for (test in CarTests.ALL) {
            assertTrue(test.id, test.results.size >= 2)
            assertEquals(test.id, test.results.size, test.results.map { it.id }.toSet().size)
            assertEquals("${test.id}: two results have the same text", test.results.size, test.results.map { it.text }.toSet().size)
        }
    }

    @Test
    fun `an answer is stored for its own test only and a new pick replaces it`() {
        val context = FakeSharedPreferences().context()
        assertNull(CarTests.answer(context, wheel))
        CarTests.setAnswer(context, wheel, wheel.results[0])
        assertEquals("worked", CarTests.answer(context, wheel))
        assertNull(CarTests.answer(context, music))
        CarTests.setAnswer(context, wheel, wheel.results[1])
        assertEquals("heard-not", CarTests.answer(context, wheel))
    }

    @Test
    fun `clear removes every answer and no other setting`() {
        val prefs = FakeSharedPreferences(mapOf("debug_overlay" to true, "car_test_an-old-test" to "worked"))
        val context = prefs.context()
        CarTests.ALL.forEach { CarTests.setAnswer(context, it, it.results.last()) }
        assertEquals(CarTests.ALL.size + 2, prefs.all.size)
        CarTests.clear(context)
        assertEquals(setOf("debug_overlay"), prefs.all.keys)
    }

    @Test
    fun `the settings log leaves an answer to the tap line and still logs other settings`() {
        val context = FakeSharedPreferences().context()
        `when`(context.getExternalFilesDir(null)).thenReturn(tmp.root)
        DiagnosticLogger.clearAll(context)
        SettingsLog.start(context)
        CarTests.setAnswer(context, wheel, wheel.results[0])
        AppSettings.putBoolean(context, "debug_overlay", true)
        val lines = DiagnosticLogger(context, "test").latestLogFile().readLines()
        assertEquals(1, lines.count { "debug_overlay = true (set)" in it })
        assertEquals(emptyList<String>(), lines.filter { "wheel-hold-locked" in it })
    }
}
