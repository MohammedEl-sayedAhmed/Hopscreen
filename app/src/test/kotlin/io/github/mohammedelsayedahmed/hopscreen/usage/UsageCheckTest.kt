package io.github.mohammedelsayedahmed.hopscreen.usage

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageCheckTest {

    private val events = UsageTables.EVENTS.keys

    /** The event [name] with [key] set to [value]. */
    private fun with(name: String, key: String, value: Any): UsageEvent =
        UsageSamples.event(name).let { it.copy(props = it.props + (key to value)) }

    private fun withSystem(name: String, key: String, value: Any): UsageEvent =
        UsageSamples.event(name).let { it.copy(system = it.system + (key to value)) }

    @Test
    fun `a valid event of each kind passes as it is`() {
        for (name in events) {
            val event = UsageSamples.event(name)
            assertEquals(name, event, checked(event))
        }
    }

    @Test
    fun `the copy holds the values in the order of the tables`() {
        for (name in events) {
            val event = UsageSamples.event(name)
            val shuffled = event.copy(props = event.props.entries.reversed().associate { it.key to it.value })
            val out = checked(shuffled)
            assertNotNull(name, out)
            assertEquals(name, UsageTables.EVENTS.getValue(name).keys.toList(), out!!.props.keys.toList())
            assertEquals(name, UsageTables.SYSTEM.keys.toList(), out.system.keys.toList())
        }
    }

    /**
     * Each value of "Never sent" in AgDR-0019, as the name of a prop. No table has a field for it, so each event that
     * holds it drops, whatever the value.
     */
    private val neverSent = listOf(
        "HUID", "huid", "CarUUID", "car_uuid", "ProjectID", "project_id", "key", "car_key", "id_hash",
        "CarName", "car_name", "own_name", "usb_manufacturer", "usb_model", "usb_serial", "usb_description",
        "latitude", "longitude", "location", "speed", "heading", "altitude", "time_zone", "timezone",
        "app_name", "media_title", "navigation_target", "contact", "call_number", "call_state",
        "exception_message", "message", "stack_trace", "log_line", "session_start", "session_length", "session_time",
        "phone_name", "bt_address", "wifi_name", "android_id", "install_id",
    )

    @Test
    fun `every value of Never sent drops the event, as a prop of any event`() {
        for (name in events) {
            for (key in neverSent) {
                assertNull("$name.$key", checked(with(name, key, "x")))
                assertNull("$name.$key as a number", checked(with(name, key, 1)))
            }
        }
    }

    @Test
    fun `a field of the phone outside systemProps drops the event`() {
        for (name in events) {
            for (key in listOf("deviceModel", "appBuildNumber", "isDebugBuild", "osBuild", "model")) {
                assertNull("$name.$key", checked(withSystem(name, key, "x")))
            }
        }
    }

    /**
     * Raw values of the kinds that never leave, put into a text prop as the car or the phone gives them. None of
     * them fits a pattern, so the event drops. The crash `frame` is not among these props: its pattern takes any
     * name of letters and digits, and only the crash handler fills it, from a class name of Hopscreen.
     */
    private val rawNeverSent = listOf(
        "HU-7F3A9C21D4E5", // the HUID of a CarbitLink car
        "8f14e45fceea167a5a36dedd4bea2543", // a QDLink ProjectID: 32 hex digits
        "000000X00000001", // a QDLink CarUUID
        "550e8400-e29b-41d4-a716-446655440000", // a UUID
        "a1b2c3d4e5f6", // CarCodes.idHash: 12 hex digits of a SHA-256
        "003/2CC/107#a1b2c3d4e5f6", // CarCodes.key
        "SN0099887766", // a serial number
        "0100 123 4567", // a phone number
        "LSVAU2180N2012345", // a VIN
        "Ahmed's Emgrand", // a car name that the driver typed
        "جيلي امجراند", // a name in another script
        "30.044420,31.235712", // a position
        "Attempt to invoke virtual method on a null object reference", // an exception message
        "at io.github.mohammedelsayedahmed.hopscreen.link.CarSession.start(CarSession.kt:120)", // a stack frame line
        "2026-12-13 10:00:00.123 I/Hopscreen: link up", // a log line
        "00:1A:7D:DA:71:13", // a Bluetooth address
    )

    @Test
    fun `a raw value of Never sent in a text prop drops the event`() {
        val textProps = listOf(
            UsageTables.ACTIVE_MONTH to "phone_model",
            UsageTables.CAR_MONTH to "brand_text",
            UsageTables.CAR_MONTH to "model_text",
            UsageTables.CAR_MONTH to "hu_name",
            UsageTables.CAR_MONTH to "car_sw",
            UsageTables.CAR_MONTH to "maker_code",
            UsageTables.CAR_MONTH to "project",
        )
        for ((name, key) in textProps) {
            for (raw in rawNeverSent) {
                assertNull("$name.$key = $raw", checked(with(name, key, raw)))
            }
        }
    }

    @Test
    fun `a raw value of Never sent becomes none or other through the patterns`() {
        for (raw in rawNeverSent) {
            assertTrue(raw, UsagePatterns.text(raw) in setOf(UsagePatterns.NONE, UsagePatterns.OTHER))
            assertEquals(raw, UsagePatterns.NONE, UsagePatterns.code(raw))
            assertEquals(raw, UsagePatterns.NONE, UsagePatterns.project(raw))
            assertTrue(raw, UsagePatterns.version(raw) in setOf(UsagePatterns.NONE, UsagePatterns.OTHER))
        }
    }

    // ---- values outside the tables -------------------------------------------------------------

    /** Strings that no [Rule.Shape] lets through. */
    private val badForEveryShape: List<Any> =
        listOf("", "مرحبا", "x".repeat(200), "A\nB", 5, true, JSONObject.NULL)

    /** For each pattern of the tables, values that look close but break it. */
    private val badForPattern: Map<String, List<String>> = mapOf(
        UsagePatterns.TEXT.pattern to listOf(
            "LSV12345", "geely", "A".repeat(25), "+GEELY", " GEELY", "GEELY/EC7", "0100 123 4567", "HU-7F3A9C21D4E5",
            "A1B2C3D4E5F6", "HU7F3A9C21D4E5", "X7F3A9C21D4E5Z",
        ),
        UsagePatterns.CODE.pattern to listOf("abc", "123456789", "00-3", " 003", "7F3A9C21", "SN099887"),
        UsagePatterns.PROJECT.pattern to listOf(
            "SS11-A1", "1234567890123", "ss11", "A1B2C3D4E5F6", "SN0099887766", "HU7F3A9C21",
        ),
        UsagePatterns.VERSION.pattern to listOf("v2.0", "A".repeat(17), ".2", "2.0 ", "20231108153012", "HU-7F3A9C21D4E5"),
        UsagePatterns.FRAME.pattern to listOf(
            "Class.method(File.kt:1)", "x".repeat(121), "a b", "<init>", "Foo.<linit>", "Foo.<init>x",
        ),
        UsagePatterns.MONTH.pattern to listOf("2026-13", "2026-00", "2026-1", "26-12", "2026-12-01"),
        UsagePatterns.WEEK.pattern to listOf("2026-W54", "2026-W00", "2026-W5", "2026W50", "2026-w50"),
        UsagePatterns.OS_VERSION.pattern to listOf("A14", "14.0.0.0.0.0", ".14"),
        UsagePatterns.LOCALE.pattern to listOf("ar_EG", "AR", "ar-eg", "zh-Hans-CN", "arab"),
        UsagePatterns.APP_VERSION.pattern to listOf("1.1", "1.1.0-beta.1", "1.1.0-preview.100", "100.0.0", "v1.1.0"),
        UsagePatterns.SDK_LEVEL.pattern to listOf("9", "1000", "34a"),
    )

    /** Values that [rule] must refuse. */
    private fun outside(rule: Rule): List<Any> = when (rule) {
        is Rule.OneOf -> listOf(
            "not-a-value", rule.values.first().uppercase(), rule.values.first() + " ", " " + rule.values.first(), 1,
            JSONObject.NULL,
        ).filter { it !in rule.values }
        is Rule.Number -> listOf(
            rule.min - 1, rule.max + 1, Int.MIN_VALUE, Int.MAX_VALUE, rule.min.toString(), rule.min.toLong(),
            rule.min.toDouble(), true, JSONObject.NULL,
        )
        Rule.YesNo -> listOf("true", "false", 1, 0, JSONObject.NULL)
        is Rule.Shape -> badForEveryShape + badForPattern.getValue(rule.pattern.pattern)
    }

    @Test
    fun `the tests know every pattern of the tables`() {
        val used = (UsageTables.EVENTS.values.flatMap { it.values } + UsageTables.SYSTEM.values)
            .filterIsInstance<Rule.Shape>().map { it.pattern.pattern }.toSet()
        assertEquals(used, badForPattern.keys)
    }

    @Test
    fun `each value outside the tables drops the event`() {
        var tried = 0
        for (name in events) {
            for ((key, rule) in UsageTables.EVENTS.getValue(name)) {
                for (value in outside(rule)) {
                    assertNull("$name.$key = $value", checked(with(name, key, value)))
                    tried++
                }
            }
            for ((key, rule) in UsageTables.SYSTEM) {
                for (value in outside(rule)) {
                    assertNull("$name systemProps.$key = $value", checked(withSystem(name, key, value)))
                    tried++
                }
            }
        }
        assertTrue("tried $tried values", tried > 500)
    }

    @Test
    fun `each value inside the fixed lists passes`() {
        for (name in events) {
            for ((key, rule) in UsageTables.EVENTS.getValue(name)) {
                val values: List<Any> = when (rule) {
                    is Rule.OneOf -> rule.values
                    is Rule.Number -> listOf(rule.min, rule.max)
                    is Rule.Shape -> rule.words
                    Rule.YesNo -> listOf(true, false)
                }
                for (value in values) assertNotNull("$name.$key = $value", checked(with(name, key, value)))
            }
        }
    }

    @Test
    fun `a missing prop drops the event`() {
        for (name in events) {
            for (key in UsageTables.EVENTS.getValue(name).keys) {
                val event = UsageSamples.event(name)
                assertNull("$name without $key", checked(event.copy(props = event.props - key)))
            }
            for (key in UsageTables.SYSTEM.keys) {
                val event = UsageSamples.event(name)
                assertNull("$name without systemProps.$key", checked(event.copy(system = event.system - key)))
            }
        }
    }

    @Test
    fun `an event that is not one of the five drops`() {
        for (name in listOf("session", "Install", "install ", "", "error", "page_view", "download", "car_week")) {
            assertNull(name, checked(UsageEvent(name, emptyMap(), UsageSamples.system)))
        }
    }

    @Test
    fun `systemProps come from the phone in the shapes of the tables`() {
        val system = systemProps(" 8.1.0 ", java.util.Locale.forLanguageTag("es-419"), "1.1.0-preview.4", 27, true)
        assertEquals("8.1.0", system["osVersion"])
        assertEquals("es", system["locale"])
        assertEquals(true, system["isDebug"])
        assertNotNull(checked(UsageEvent(UsageTables.INSTALL, emptyMap(), system)))
        assertEquals("ar-EG", UsageSamples.system["locale"])
        assertEquals("34", UsageSamples.system["engineVersion"])
        assertEquals(UsageTables.SDK_VERSION, UsageSamples.system["sdkVersion"])
    }

    @Test
    fun `an app version outside the pattern drops every event`() {
        val system = systemProps("14", java.util.Locale.US, "1.1.0-dev", 34, false)
        assertNull(checked(UsageEvent(UsageTables.INSTALL, emptyMap(), system)))
    }
}
