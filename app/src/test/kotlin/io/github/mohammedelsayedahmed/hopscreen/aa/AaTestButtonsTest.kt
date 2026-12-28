package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.FakeSharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The test buttons over Android Auto (#239): the declared keys, a tap, and the width of Android Auto's bar. */
class AaTestButtonsTest {

    private fun declaredKeys(config: AaServiceDiscovery.Config): List<Long> {
        val services = AaProtobuf.parse(AaServiceDiscovery.build(config)).filter { it.number == 1 }.map { AaProtobuf.parse(it.bytes!!) }
        val input = services.single { s -> s.any { it.number == 1 && it.varint == AaServiceDiscovery.CHANNEL_INPUT_SOURCE.toLong() } }
        return AaProtobuf.varints(AaProtobuf.parse(input.first { it.number == 4 }.bytes!!), 1)
    }

    @Test
    fun `the switch is off by default`() {
        val prefs = FakeSharedPreferences()
        assertFalse(AppSettings.aaTestButtons(prefs.context()))
        AppSettings.putBoolean(prefs.context(), AppSettings.KEY_AA_TEST_BUTTONS, true)
        assertTrue(AppSettings.aaTestButtons(prefs.context()))
    }

    @Test
    fun `with the switch on the reply declares the keys of the buttons, and changes nothing else`() {
        val off = AaServiceDiscovery.Config()
        val on = AaServiceDiscovery.Config(testButtons = true)
        assertEquals(listOf(84L), declaredKeys(off))
        assertEquals(listOf(3L, 5L, 6L, 84L, 65537L, 65538L, 65540L), declaredKeys(on))

        // Two bytes of length and six keys more: 3 of one byte and 3 of three bytes.
        assertEquals(AaServiceDiscovery.build(off).size + 12, AaServiceDiscovery.build(on).size)
        assertEquals(AaServiceDiscovery.describe(off) + ", keys=3, 5, 6, 84, 65537, 65538, 65540", AaServiceDiscovery.describe(on))
    }

    @Test
    fun `Android Auto takes the key of every button`() {
        AaTestButton.entries.forEach { assertTrue(it.log, it.keycode in AaKeys.SUPPORTED_WITH_TEST_BUTTONS) }
        assertTrue(AaKeys.KEYCODE_SEARCH in AaKeys.SUPPORTED_WITH_TEST_BUTTONS)
    }

    @Test
    fun `a tap sends one press and one release, and gives one line with the name and the key code`() {
        val lines = AaTestButton.entries.map { button ->
            val sent = mutableListOf<Pair<Int, Boolean>>()
            val line = button.press { code, down -> sent += code to down; true }
            assertEquals(button.log, listOf(button.keycode to true, button.keycode to false), sent)
            line
        }
        assertEquals(
            listOf(
                "test button home: key 3 down+up sent",
                "test button maps: key 65538 down+up sent",
                "test button music: key 65537 down+up sent",
                "test button phone: key 65540 down+up sent",
                "test button answer: key 5 down+up sent",
                "test button hang up: key 6 down+up sent",
            ),
            lines,
        )
    }

    @Test
    fun `a tap without a session or on a session that ends says so`() {
        assertEquals("test button maps: key 65538 not sent, no Android Auto session that takes it", AaTestButton.MAPS.press(null))
        val sent = mutableListOf<Boolean>()
        assertEquals("test button maps: key 65538 send failed", AaTestButton.MAPS.press { _, down -> sent += down; false })
        assertEquals("no release after a press that did not go out", listOf(true), sent)
    }

    // --- the bar ---

    private val black = 0xFF000000.toInt()
    private val lightMap = 0xFFE0E0E0.toInt()
    /** The background of a dark map: dark, but not black. */
    private val darkMap = 0xFF1F2226.toInt()

    private fun row(blackPixels: Int, rest: Int = lightMap, width: Int = 880) = IntArray(width) { if (it < blackPixels) black else rest }

    @Test
    fun `the bar is the most common black run, not the longer ones at the round corners`() {
        val rows = List(30) { row(102) } + List(6) { row(20) } + listOf(row(118), row(109), row(118), row(109))
        assertEquals(
            "Android Auto's own bar: 102 px (30 of 40 rows, longest 118 px), picture 1760 px wide, density 177",
            AaBlackBar.line(rows, 1760, 177),
        )
    }

    @Test
    fun `a dark map ends the bar`() {
        assertTrue(AaBlackBar.line(List(40) { row(102, darkMap) }, 1760, 177).startsWith("Android Auto's own bar: 102 px (40 of 40 rows"))
    }

    @Test
    fun `the noise of the video still counts as black`() {
        val noisy = IntArray(880) { if (it < 102) (0xFF000000 or listOf(0x030303L, 0x000800L, 0x050006L)[it % 3]).toInt() else darkMap }
        assertEquals(102, AaBlackBar.run(noisy))
        assertEquals(0, AaBlackBar.run(IntArray(4) { 0xFF090000.toInt() }))
    }

    @Test
    fun `a row that is black to its end does not count`() {
        val rows = List(25) { row(880) } + List(15) { row(102) }
        assertTrue(AaBlackBar.line(rows, 1760, 177).startsWith("Android Auto's own bar: 102 px (15 of 40 rows, longest 102 px)"))
    }

    @Test
    fun `a picture without a black bar says so`() {
        val none = "Android Auto's own bar: no black bar at the left edge (longest black run"
        assertEquals("$none 0 px), picture 1080 px wide, density 420", AaBlackBar.line(List(40) { row(0) }, 1080, 420))
        // Less than 40 dp is an edge, not a bar.
        assertEquals("$none 43 px), picture 1760 px wide, density 177", AaBlackBar.line(List(40) { row(43) }, 1760, 177))
        assertEquals("$none 0 px), picture 1760 px wide, density 177", AaBlackBar.line(List(40) { row(880) }, 1760, 177))
    }
}
