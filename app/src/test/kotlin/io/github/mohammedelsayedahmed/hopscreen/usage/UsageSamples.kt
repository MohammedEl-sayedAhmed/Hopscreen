package io.github.mohammedelsayedahmed.hopscreen.usage

import java.util.Locale

/** One valid event of each kind, as the tables of AgDR-0019 allow it. Tests change one value at a time. */
internal object UsageSamples {

    /**
     * Made-up Aptabase keys for the tests. Each is built from two parts: a whole key in one string, next to a name
     * with "key" in it, looks like a real secret to the secret scan.
     */
    const val APP_KEY = "A-EU-" + "1234567890"
    const val TEST_APP_KEY = "A-EU-" + "TEST0987"

    val system: Map<String, Any> = systemProps("14", Locale.forLanguageTag("ar-EG"), "1.1.0", 34, false)

    /** The props of `active_month` that the counting code gives; the engine adds `month` and `install_age`. */
    val monthFacts: Map<String, Any> = linkedMapOf(
        "flavor" to "github",
        "build" to "release",
        "update_check" to "on",
        "update_channel" to "stable",
        "phone" to "xiaomi",
        "phone_model" to "POCO F5",
        "chip" to "qualcomm",
        "aa_major" to 15,
        "aa_minor" to 3,
        "audio_route" to "phone_direct",
        "resolution" to "auto",
        "custom_width" to 0,
        "custom_height" to 0,
        "aa_resolution" to "1080p",
        "fps_setting" to "30",
        "encoder" to "qcom",
        "send_location" to "off",
        "cars_saved" to "1",
    )

    val props: Map<String, Map<String, Any>> = linkedMapOf(
        UsageTables.INSTALL to emptyMap(),
        UsageTables.ACTIVE_MONTH to linkedMapOf<String, Any>("month" to "2026-12", "install_age" to "0") + monthFacts,
        UsageTables.WEEK_SUMMARY to UsageTables.weekSummary(
            "2026-W50", 0b0000101, mapOf("starts" to 3, "sessions" to 2, "minutes" to 45),
        ),
        UsageTables.CRASH to linkedMapOf(
            "type" to "IllegalStateException",
            "frame" to "link.CarSession.start",
            "line" to 120,
            "thread" to "link",
            "in_session" to 1,
        ),
        UsageTables.CAR_MONTH to linkedMapOf(
            "month" to "2026-11",
            "protocol" to "qdlink",
            "make" to "geely",
            "maker_code" to "003",
            "type_code" to "0A1",
            "hu_code" to "12",
            "project" to "SS11",
            "brand_text" to "none",
            "model_text" to "none",
            "hu_name" to "none",
            "car_sw" to "2.0",
            "cable" to 1,
            "wireless" to 0,
            "sessions" to "6-20",
            "result" to "picture",
            "screen" to "1920x720",
            "portrait" to 0,
        ),
    )

    fun event(name: String): UsageEvent = UsageEvent(name, props.getValue(name), system)

    fun crash(line: Int): UsageEvent =
        UsageEvent(UsageTables.CRASH, props.getValue(UsageTables.CRASH) + ("line" to line), system)
}
