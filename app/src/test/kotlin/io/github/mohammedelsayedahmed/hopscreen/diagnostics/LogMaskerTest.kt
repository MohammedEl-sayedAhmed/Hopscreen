package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogMaskerTest {

    // The shape of the CAR_INFO message from the 2026-12-04 car test, with made-up values.
    private val carInfo = """QD RX type=0: {"CMD":"CAR_INFO","PARA":{"Version":"2.0","ProjectID":"FD5BF72C0000","CarUUID":"999999X12345678",""" +
        """"CarName":"Family car","CarType":"2CC","CarFactory":"003","HUFactory":"107","VIN":"LVVDB11B0AD000001","CarWidth":1760}}"""

    private fun masked(vararg lines: String): List<String> {
        val m = LogMasker()
        lines.forEach(m::collect)
        return lines.map(m::mask)
    }

    @Test
    fun `unique ids and the chassis number are masked`() {
        val out = masked(carInfo)[0]
        assertFalse(out.contains("999999X12345678"))
        assertFalse(out.contains("LVVDB11B0AD000001"))
        assertTrue(out.contains("\"CarUUID\":\"<id-1>\""))
    }

    @Test
    fun `car model, type, factory and name are kept`() {
        val out = masked(carInfo)[0]
        listOf("\"ProjectID\":\"FD5BF72C0000\"", "\"CarName\":\"Family car\"", "\"CarType\":\"2CC\"", "\"CarFactory\":\"003\"", "\"HUFactory\":\"107\"")
            .forEach { assertTrue(it, out.contains(it)) }
    }

    @Test
    fun `a value is masked on every line, with the same placeholder`() {
        val out = masked(carInfo, "later: car 999999X12345678 again")
        assertEquals("later: car <id-1> again", out[1])
    }

    @Test
    fun `the value is masked inside a hex dump too`() {
        val hex = "999999X12345678".toByteArray().joinToString(" ") { "%02X".format(it) }
        val out = masked(carInfo, "QD RX raw #1 (512 bytes): 7B $hex 22 | {999999X12345678\"")[1]
        assertFalse(out.contains(hex))
        assertFalse(out.contains("999999X12345678"))
        assertTrue(out.contains("7B 2A 2A 2A"))
    }

    @Test
    fun `phone name, serial, ssid, password and mac address are masked`() {
        val out = masked(
            """{"PhoneUUID":"abcd-1234","PhoneName":"Sara's phone","PhoneModel":"2407FPN8EG"}""",
            "QD accessory: manufacturer=Neusoft model=QDriveLink serial=201400000000001",
            "wifi ssid=HomeNet-5G password=hunter22 peer 9a:bc:de:f0:12:34",
        )
        listOf("abcd-1234", "Sara's phone", "201400000000001", "HomeNet-5G", "hunter22", "9a:bc:de:f0:12:34")
            .forEach { v -> assertTrue(v, out.none { it.contains(v) }) }
        assertTrue(out[0].contains("\"PhoneModel\":\"2407FPN8EG\""))
        assertTrue(out[1].contains("manufacturer=Neusoft model=QDriveLink"))
    }

    @Test
    fun `link ip addresses and android placeholder macs stay`() {
        val out = masked("group owner address=192.168.49.1 mac=02:00:00:00:00:00")[0]
        assertEquals("group owner address=192.168.49.1 mac=02:00:00:00:00:00", out)
    }

    @Test
    fun `a line with nothing personal is unchanged`() {
        assertEquals("tap home.connect_wireless", masked(carInfo, "tap home.connect_wireless")[1])
    }

    @Test
    fun `a short value does not cut into a longer id or a number`() {
        val out = masked(
            """{"CarUUID":"AB12CD","ProjectID":"FD5BF72CAB12CD9"}""",
            "+1234.567 car AB12CD-2 ok",
        )
        assertTrue(out[0], out[0].contains("\"ProjectID\":\"FD5BF72CAB12CD9\""))
        assertTrue(out[0], out[0].contains("\"CarUUID\":\"<id-1>\""))
        assertEquals("+1234.567 car <id-1>-2 ok", out[1])
    }

    @Test
    fun `short numbers, protocol counters and placeholders are not ids`() {
        val lines = listOf(
            """{"SN":"1234","Elapsed":"+1234.567"}""",
            "AA RX ch=0 serial=0x1b len=12",
            "wifi ssid=<unknown ssid> rssi=-60",
        )
        assertEquals(lines, masked(*lines.toTypedArray()))
    }

    @Test
    fun `a car name equal to a masked device name is masked only as a whole value`() {
        val out = masked("""{"DeviceName":"Sara's phone","CarName":"Family car"}""")[0]
        assertTrue(out, out.contains("\"CarName\":\"Family car\""))
        assertFalse(out, out.contains("Sara's phone"))
    }

    @Test
    fun `secrets are masked at any length and in any form`() {
        val lines = listOf(
            """{"Password":"1234","PhoneName":"Al","SSID":"<home>"}""",
            "wifi passphrase=<secret99> ssid=Net",
            "joined WIFI:S:Net;P:1234;; and xNet-hunterhunter22y",
            "wifi password=hunterhunter22",
        )
        val out = masked(*lines.toTypedArray())
        listOf("\"1234\"", "\"Al\"", "<home>", "<secret99>", "ssid=Net", "P:1234;", "hunterhunter22").forEach { v ->
            assertTrue(v, out.none { it.contains(v) })
        }
    }

    @Test
    fun `a mac address after a label with a colon is masked, a longer hex run is not`() {
        val out = masked(
            "p2p addr:5e:11:22:33:44:55 mac:5E:66:77:88:99:AA up",
            "fp=0F:1E:2D:3C:4B:5A:69:78 done",
            "sha256=AA:BB:CC:DD:EE:FF:00:11:22:33:44:55",
            "bssid 5e:aa:bb:cc:dd:ee:added",
        )
        assertEquals("p2p addr:<id-1> mac:<id-2> up", out[0])
        assertEquals("fp=0F:1E:2D:3C:4B:5A:69:78 done", out[1])
        assertEquals("sha256=AA:BB:CC:DD:EE:FF:00:11:22:33:44:55", out[2])
        assertEquals("bssid <id-3>:added", out[3])
    }

    // The shapes of the CarbitLink request bodies in docs/CarbitLink-Protocol.md, with made-up values.
    private val pxcBodies = listOf(
        """{"HUID":"HU-7F3A9C21D4E5","HUName":"Android_6f01","bluetoothPolicy":0,"btAddress":"AA:BB:CC:00:11:22","btName":"Ali's car","btPin":"4821","carBrand":"Geely","carConfig":"cfg1","channel":"37204"}""",
        """{"port":11021,"pwd":"ftp-secret-77","userName":"carbit_ec_ftp_user9"}""",
        """{"client_set":"easy_conn","sn":"SN0099887766"}""",
        """{"key":"content","value":"QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVowMTIzNDU2Nzg5YWJjZGVmZ2hpams="}""",
        """{"address":"","name":"","pin":"9035"}""",
        """{"token":"tok-5566778899","pxcVersion":"1.0.2"}""",
    )

    @Test
    fun `car request body ids, secrets and blobs are masked, what describes the car stays`() {
        val out = masked(*pxcBodies.toTypedArray()).joinToString("\n")
        listOf(
            "HU-7F3A9C21D4E5", "AA:BB:CC:00:11:22", "Ali's car", "4821", "ftp-secret-77", "carbit_ec_ftp_user9",
            "SN0099887766", "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVowMTIzNDU2Nzg5YWJjZGVmZ2hpams=", "9035", "tok-5566778899",
        ).forEach { assertFalse(it, out.contains(it)) }
        listOf("\"HUName\":\"Android_6f01\"", "\"carBrand\":\"Geely\"", "\"client_set\":\"easy_conn\"", "\"pxcVersion\":\"1.0.2\"", "\"port\":11021")
            .forEach { assertTrue(it, out.contains(it)) }
    }

    @Test
    fun `a masker with a prefix writes that prefix, and a placeholder is never masked again`() {
        val m = LogMasker("pxc-a1b2c3")
        val first = m.collectAndMask("""{"HUID":"HU-7F3A9C21D4E5"}""")
        assertEquals("""{"HUID":"<pxc-a1b2c3-1>"}""", first)
        // The export meets the placeholder as a value of the same key; it must not become a new value.
        val export = LogMasker()
        export.collect(first)
        assertEquals(0, export.size)
        assertEquals(first, export.mask(first))
    }

    @Test
    fun `a certificate-like or id-like value shorter than a blob is not taken for one`() {
        val out = masked("""{"ProjectID":"FD5BF72C0000D488992351820082000C","CarType":"2CC"}""")[0]
        assertTrue(out, out.contains("FD5BF72C0000D488992351820082000C"))
    }
}
