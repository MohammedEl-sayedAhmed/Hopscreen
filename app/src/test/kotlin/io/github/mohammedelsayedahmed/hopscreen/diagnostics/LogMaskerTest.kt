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
        """{"HUID":"HU-7F3A9C21D4E5","HUName":"Android_0000","bluetoothPolicy":0,"btAddress":"AA:BB:CC:00:11:22","btName":"Ali's car","btPin":"4821","carBrand":"Geely","carConfig":"cfg1","channel":"10000"}""",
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
        listOf("\"HUName\":\"Android_0000\"", "\"carBrand\":\"Geely\"", "\"client_set\":\"easy_conn\"", "\"pxcVersion\":\"1.0.2\"", "\"port\":11021")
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

    // Value types and shapes that a quoted-string rule alone misses. Every value here is made up.

    @Test
    fun `a number under a sensitive key is masked, long by value and short in place`() {
        val out = masked("""{"pin":123456,"HUName":"Android_0000"}""", """{"pin":42}""", "later 123456 again")
        assertEquals("""{"pin":"<id-1>","HUName":"Android_0000"}""", out[0])
        assertEquals("""{"pin":"<masked>"}""", out[1])
        assertEquals("later <id-1> again", out[2])
    }

    @Test
    fun `a boolean or null under a sensitive key is masked in place, the same words elsewhere stay`() {
        val out = masked("""{"pwd":true,"music":true,"token":null,"tts":false}""")[0]
        assertEquals("""{"pwd":"<masked>","music":true,"token":"<masked>","tts":false}""", out)
    }

    @Test
    fun `everything inside an object or array under a sensitive key is masked, other keys stay`() {
        val out = masked("""{"auth":{"x":1},"pwd":{"user":"carlos-99","list":["alpha-secret",5,false,{"deep":"inner-value"}]},"carBrand":"Geely"}""")[0]
        listOf("carlos-99", "alpha-secret", "inner-value").forEach { assertFalse(it, out.contains(it)) }
        assertEquals(
            """{"auth":{"x":1},"pwd":{"user":"<id-1>","list":["<id-2>","<masked>","<masked>",{"deep":"<id-3>"}]},"carBrand":"Geely"}""",
            out,
        )
    }

    @Test
    fun `a string value with an escaped quote is masked whole`() {
        val line = """{"pwd":"a\"bcd-77","HUName":"Android_0000"}"""
        val out = masked(line, """plain text with a"bcd-77 in it""")
        assertFalse(out[0], out[0].contains("bcd-77"))
        assertEquals("""{"pwd":"<id-1>","HUName":"Android_0000"}""", out[0])
        // The plain form of the same value has the same placeholder.
        assertEquals("plain text with <id-1> in it", out[1])
    }

    @Test
    fun `a long token in an array inside other objects is masked`() {
        val token = "t.0.k.e.n." + "ab.cd.".repeat(10)
        val out = masked("""{"sessions":[{"id":7,"info":{"token":"$token","name":"x"}}]}""")[0]
        assertFalse(out, out.contains("ab.cd."))
        assertTrue(out, out.contains("\"id\":7") && out.contains("\"name\":\"x\""))
    }

    @Test
    fun `the car fields that stay clear stay clear next to masked ones`() {
        val out = masked("""{"CarType":"2CC","CarFactory":"003","HUFactory":"107","ProjectID":"FD5BF72C0000D488992351820082000C","CarName":"Family car","CarWidth":1760,"VIN":"LVVDB11B0AD000001","CarUUID":98765432101}""")[0]
        listOf(
            "\"CarType\":\"2CC\"", "\"CarFactory\":\"003\"", "\"HUFactory\":\"107\"", "\"ProjectID\":\"FD5BF72C0000D488992351820082000C\"",
            "\"CarName\":\"Family car\"", "\"CarWidth\":1760",
        ).forEach { assertTrue(it, out.contains(it)) }
        assertFalse(out.contains("LVVDB11B0AD000001"))
        assertFalse(out.contains("98765432101"))
    }

    @Test
    fun `text that is not valid json still gets its numbers, booleans and escaped strings masked`() {
        // A body cut in the middle: the end of the object is missing.
        val out = masked("""QD RX {"pin":1234567,"pwd":true,"password":"x\"yz-12","CarType":"2CC","next":""")[0]
        assertFalse(out, out.contains("1234567"))
        assertFalse(out, out.contains("yz-12"))
        assertTrue(out, out.contains("\"pwd\":\"<masked>\""))
        assertTrue(out, out.contains("\"CarType\":\"2CC\""))
    }

    @Test
    fun `a line that is already masked is not masked again`() {
        val first = LogMasker("pxc-a1b2c3").collectAndMask("""{"pin":123456,"pwd":true,"HUID":"HU-7F3A9C21D4E5"}""")
        val export = LogMasker()
        export.collect(first)
        assertEquals(0, export.size)
        assertEquals(first, export.mask(first))
    }

    @Test
    fun `a very long string value does not overflow the regex`() {
        val long = "a b ".repeat(50_000)
        val out = masked("""{"note":"$long","pin":"9035"}""")[0]
        assertFalse(out.contains("9035"))
    }

    @Test
    fun `the Bluetooth info shape is masked when its values are not empty`() {
        val out = masked(
            """{"address":"A1:B2:C3:D4:E5:F6","name":"Sara's car","pin":"1234"}""",
            """{"address":"A1B2C3D4E5F7","name":"Omar's van","pin":"9876"}""",
            """{"address":"A1-B2-C3-D4-E5-F8","name":"Nour Auto","pin":""}""",
        )
        listOf("A1:B2:C3:D4:E5:F6", "Sara's car", "1234", "A1B2C3D4E5F7", "Omar's van", "9876", "A1-B2-C3-D4-E5-F8", "Nour Auto").forEach { v ->
            assertTrue(v, out.none { it.contains(v) })
        }
        assertTrue(out[0], out[0].startsWith("""{"address":"<id-"""))
    }

    @Test
    fun `name and address stay when the object has no pin, and a hardware address under an address key is masked in any spelling`() {
        val keep = """{"name":"maps","address":"nowhere","ipAddress":"192.168.49.1"}"""
        assertEquals(keep, masked(keep)[0])
        val out = masked("""{"btAddress":"A1B2C3D4E5F9"}""", """{"address":"a1-b2-c3-d4-e5-fa"}""", """{"macAddress":"A1:B2:C3:D4:E5:FB"}""")
        listOf("A1B2C3D4E5F9", "a1-b2-c3-d4-e5-fa", "A1:B2:C3:D4:E5:FB").forEach { v -> assertTrue(v, out.none { it.contains(v) }) }
    }

    @Test
    fun `a blob with escaped slashes is masked, in both forms with one placeholder`() {
        val plainBlob = "QUJDREVGR0hJSktM/U5PUFFSU1RVVldYWVow/TIzNDU2Nzg5YWJjZGVm/Z2hpams="
        val escaped = plainBlob.replace("/", "\\/")
        val out = masked("""{"key":"content","value":"$escaped"}""", """later {"value":"$plainBlob"} and again $plainBlob""")
        assertFalse(out[0], out[0].contains("QUJDREVG"))
        assertFalse(out[1], out[1].contains("QUJDREVG"))
        assertEquals("""{"key":"content","value":"<id-1>"}""", out[0])
        assertEquals("""later {"value":"<id-1>"} and again <id-1>""", out[1])
    }

    @Test
    fun `token type and token lifetime are not secrets, the token is`() {
        val out = masked("""{"tokenType":"Bearer-kind","tokenTtl":3600,"token":"tok-5566778899","tokens":["tok-1122334455"]}""")[0]
        assertEquals("""{"tokenType":"Bearer-kind","tokenTtl":3600,"token":"<id-1>","tokens":["<id-2>"]}""", out)
    }

    @Test
    fun `a common secret value is masked in place and never as a word in other lines`() {
        val out = masked("""{"pwd":"true","music":true,"n":1}""", """{"pwd":"1","n":1}""", "tts true and 1 in text", """{"pwd":"false"}""", """x "pwd":"true", cut""")
        assertEquals("""{"pwd":"<masked>","music":true,"n":1}""", out[0])
        assertEquals("""{"pwd":"<masked>","n":1}""", out[1])
        assertEquals("tts true and 1 in text", out[2])
        assertEquals("""{"pwd":"<masked>"}""", out[3])
        assertEquals("""x "pwd":"<masked>", cut""", out[4])
    }

    @Test
    fun `a sensitive key written with unicode escapes is found, at export and at write time`() {
        // "\u0070wd" is pwd, "bt\u004eame" is btName, "\u0070in" is pin, "tok\u0065n" is token.
        val lines = listOf(
            """{"\u0070wd":"secret-77x","bt\u004eame":"Sara's car","k":1}""",
            """{"data":{"\u0070wd":true,"\u0070in":123456,"tok\u0065n":["tok-5566778899"]}}""",
            """{"\u0070wd":{"user":"carlos-99"}}""",
        )
        val forbidden = listOf("secret-77x", "Sara's car", "123456", "tok-5566778899", "carlos-99", "true")
        val export = masked(*lines.toTypedArray()).joinToString("\n")
        forbidden.forEach { assertFalse("export: $it", export.contains(it)) }
        val writeTime = LogMasker("pxc-a1b2c3").let { m -> lines.joinToString("\n") { m.collectAndMask(it) } }
        forbidden.forEach { assertFalse("write time: $it", writeTime.contains(it)) }
        assertTrue(export, export.contains("\"k\":1"))
    }

    @Test
    fun `a short secret is masked in place, in a hex dump and in url user info, never as a word elsewhere`() {
        val out = masked(
            """{"pwd":"482","CarWidth":482}""",
            "RX (6 bytes): 00 01 34 38 32 7F | ..482.",
            "open https://admin:482@car.local/path and ftp://482@host and the 482 stays",
            """{"CarWidth":482,"count":482}""",
            "width 482 height 482",
        )
        assertEquals("""{"pwd":"<masked>","CarWidth":482}""", out[0])
        assertEquals("RX (6 bytes): 00 01 2A 2A 2A 7F | ..482.", out[1])
        assertEquals("open https://admin:<id-1>@car.local/path and ftp://<id-1>@host and the 482 stays", out[2])
        assertEquals("""{"CarWidth":482,"count":482}""", out[3])
        assertEquals("width 482 height 482", out[4])
    }

    @Test
    fun `a secret of one or two characters is not looked for in hex dumps`() {
        val out = masked("""{"pwd":"1"}""", "dump 31 32 33 and 31")
        assertEquals("dump 31 32 33 and 31", out[1])
    }

    @Test
    fun `token keys are secrets, except the type and the lifetime of a token`() {
        val line = """{"tokenValue":"v-11223344","accessToken":"a-55667788","refresh_token":"r-99001122","tokenSecret":"s-33445566",""" +
            """"tokenType":"Bearer-kind","tokenTtl":3600,"tokenExpiry":"2026-12-05","token_type":"Bearer-kind","tokenExpiresIn":3600}"""
        val out = masked(line)[0]
        listOf("v-11223344", "a-55667788", "r-99001122", "s-33445566").forEach { assertFalse(it, out.contains(it)) }
        listOf(
            "\"tokenType\":\"Bearer-kind\"", "\"tokenTtl\":3600", "\"tokenExpiry\":\"2026-12-05\"", "\"token_type\":\"Bearer-kind\"", "\"tokenExpiresIn\":3600",
        ).forEach { assertTrue(it, out.contains(it)) }
    }
}

