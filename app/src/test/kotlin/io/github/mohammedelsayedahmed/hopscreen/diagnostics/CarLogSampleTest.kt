package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Runs the export masker on a car-test log in the real line shapes (test resource
 * `diagnostics/car-log-sample.log`, made-up IDs), the same check that was first run by hand on
 * the 2026-12-04 car log. A new line shape from a car test belongs in that file.
 */
class CarLogSampleTest {

    private val lines = javaClass.getResourceAsStream("/diagnostics/car-log-sample.log")!!
        .bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("#") }

    private val out: List<String> = LogMasker().let { m ->
        lines.forEach(m::collect)
        lines.map(m::mask)
    }
    private val text = out.joinToString("\n")

    private fun hexOf(value: String) = value.toByteArray().joinToString(" ") { "%02X".format(it) }

    @Test
    fun `every line stays, with its time, session and category`() {
        assertEquals(lines.size, out.size)
        lines.indices.forEach { i ->
            assertEquals(lines[i].split(" ").take(5), out[i].split(" ").take(5))
        }
    }

    @Test
    fun `ids, addresses and wi-fi names are gone, as text and as hex`() {
        listOf(
            "Q1F00000000042X", "888888Z87654321", "LVVDB11B0AD000002", "C0:FF:EE:12:34:56",
            "de:ad:be:ef:00:01", "9a:bc:de:f0:12:34", "5e:11:22:33:44:55", "DemoHome-5G",
        ).forEach { assertFalse(it, text.contains(it)) }
        listOf("888888Z87654321", "LVVDB11B0AD000002").forEach { assertFalse(it, text.contains(hexOf(it))) }
        // Independent of the masker: drop the fingerprints, then any six colon-separated hex bytes left.
        val mac = Regex("(?<![0-9A-Fa-f])[0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5}(?![0-9A-Fa-f])")
        val left = out.map { it.replace(Regex("sha256=\\S+"), "") }
            .flatMap { l -> mac.findAll(l).map { it.value }.toList() } - setOf("02:00:00:00:00:00", "00:00:00:00:00:00")
        assertTrue("MAC addresses left: $left", left.isEmpty())
    }

    @Test
    fun `what describes the car, the phone and the link stays`() {
        listOf(
            "\"ProjectID\":\"FD5BF72C0000D488992351820082000C\"", "\"CarName\":\"Family car\"", "\"CarType\":\"2CC\"",
            "\"CarFactory\":\"003\"", "\"HUFactory\":\"107\"", "manufacturer=Neusoft model=QDriveLink", "'QDLink-Demo'",
            "phone: Xiaomi 2107113SG, Android 12", "owner=192.168.49.1", "ssid=<unknown ssid>", "serial=0x1b",
            "(by CarSession.onDataStreamOpen:464)", "traffic 1.002s: video-tx 30x 812345B",
        ).forEach { assertTrue(it, text.contains(it)) }
    }

    @Test
    fun `certificate fingerprints are not taken for mac addresses`() {
        val fingerprints = lines.mapNotNull { Regex("sha256=(\\S+)").find(it)?.groupValues?.get(1) }
        assertEquals(2, fingerprints.size)
        fingerprints.forEach { assertTrue(it, text.contains("sha256=$it")) }
    }
}
