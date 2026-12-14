package io.github.mohammedelsayedahmed.hopscreen.usage

/** What one prop or field may hold. [checked] drops an event when a value breaks its rule. */
internal sealed class Rule {

    abstract fun accepts(value: Any?): Boolean

    /** One text of a fixed list. */
    class OneOf(vararg values: String) : Rule() {
        val values: List<String> = values.toList()
        override fun accepts(value: Any?) = value is String && value in values
    }

    /** A whole number from [min] to [max]. A text, a fraction or a Long does not pass. */
    class Number(val min: Int, val max: Int) : Rule() {
        override fun accepts(value: Any?) = value is Int && value in min..max
    }

    /** true or false. */
    object YesNo : Rule() {
        override fun accepts(value: Any?) = value is Boolean
    }

    /**
     * A text that passes [check], or one of [words] (such as `none` and `other`). [check] is the test of the function
     * in [UsagePatterns] that makes the value; [pattern] is its main pattern. By default [check] matches [pattern].
     */
    class Shape(
        val pattern: Regex,
        vararg words: String,
        private val check: (String) -> Boolean = { pattern.matches(it) },
    ) : Rule() {
        val words: List<String> = words.toList()
        override fun accepts(value: Any?) = value is String && (value in words || check(value))
    }
}

/**
 * The counts of `week_summary`, with the highest value of each. The phone adds to them during an ISO week (UTC).
 * `days_used` is not here: the store keeps the days of use as bits and [UsageTables.weekSummary] counts them.
 */
enum class WeekCount(val prop: String, val max: Int) {
    STARTS("starts", 10_000),
    SESSIONS("sessions", 10_000),
    SESSIONS_CABLE("sessions_cable", 10_000),
    SESSIONS_WIRELESS("sessions_wireless", 10_000),
    SESSIONS_CARBITLINK("sessions_carbitlink", 10_000),
    SESSIONS_QDLINK("sessions_qdlink", 10_000),
    SESSIONS_PICTURE("sessions_picture", 10_000),
    MINUTES("minutes", 20_160),
    TO_STREAM_0_9("to_stream_0_9", 10_000),
    TO_STREAM_10_29("to_stream_10_29", 10_000),
    TO_STREAM_30_59("to_stream_30_59", 10_000),
    TO_STREAM_60_PLUS("to_stream_60_plus", 10_000),
    LINK_FAILURES("link_failures", 10_000),
    RECONNECTS("reconnects", 10_000),
    WIRELESS_NOT_FOUND("wireless_not_found", 10_000),
    AA_NOT_RESPONDING("aa_not_responding", 10_000),
    CRASHES("crashes", 10_000),
    ANRS("anrs", 10_000),
    NATIVE_CRASHES("native_crashes", 10_000),
    LOG_SHARES("log_shares", 10_000),
    LOG_UPLOADS("log_uploads", 10_000),
    UPDATE_INSTALLS("update_installs", 10_000),
}

/**
 * The five usage events and the fields of every event, as docs/agdr/AgDR-0019-usage-counts-aptabase.md decides
 * them. An event must hold each prop of its table and nothing else. A value that is not in these tables has no
 * field, so it never leaves the phone.
 */
internal object UsageTables {

    /** The `sdkVersion` of every event. */
    const val SDK_VERSION = "hopscreen-usage@1"

    /** The most events that wait on the phone. The oldest event goes first. */
    const val MAX_QUEUE = 100

    /** The most `crash` events that enter the queue in one ISO week (UTC). */
    const val MAX_CRASHES = 3

    const val INSTALL = "install"
    const val ACTIVE_MONTH = "active_month"
    const val WEEK_SUMMARY = "week_summary"
    const val CRASH = "crash"
    const val CAR_MONTH = "car_month"

    private val FLAG = Rule.Number(0, 1)
    private val TEXT =
        Rule.Shape(UsagePatterns.TEXT, UsagePatterns.NONE, UsagePatterns.OTHER, check = UsagePatterns::isText)
    private val CODE = Rule.Shape(UsagePatterns.CODE, UsagePatterns.NONE, check = UsagePatterns::isCode)
    private val MONTH = Rule.Shape(UsagePatterns.MONTH)

    /** Calendar months since the install, as a range. */
    val INSTALL_AGE = Rule.OneOf("0", "1", "2", "3-5", "6-11", "12+")

    /** The fields of every event (`systemProps`). The app sends no `deviceModel` and no `appBuildNumber`. */
    val SYSTEM: Map<String, Rule> = linkedMapOf(
        "osName" to Rule.OneOf("Android"),
        "osVersion" to Rule.Shape(UsagePatterns.OS_VERSION),
        "locale" to Rule.Shape(UsagePatterns.LOCALE),
        "appVersion" to Rule.Shape(UsagePatterns.APP_VERSION),
        "engineName" to Rule.OneOf("android-sdk"),
        "engineVersion" to Rule.Shape(UsagePatterns.SDK_LEVEL),
        "sdkVersion" to Rule.OneOf(SDK_VERSION),
        "isDebug" to Rule.YesNo,
    )

    private val ACTIVE_MONTH_PROPS: Map<String, Rule> = linkedMapOf(
        "month" to MONTH,
        "install_age" to INSTALL_AGE,
        "flavor" to Rule.OneOf("github", "play"),
        "build" to Rule.OneOf("release", "preview"),
        "update_check" to Rule.OneOf("on", "off", "none"),
        "update_channel" to Rule.OneOf("stable", "preview", "none"),
        "phone" to Rule.OneOf(
            "samsung", "xiaomi", "oppo", "vivo", "realme", "honor", "huawei", "google", "oneplus", "motorola",
            "nokia", "tecno", "infinix", "other",
        ),
        "phone_model" to TEXT,
        "chip" to Rule.OneOf("qualcomm", "mediatek", "samsung", "google", "hisilicon", "unisoc", "other", "unknown"),
        "aa_major" to Rule.Number(0, 99),
        "aa_minor" to Rule.Number(0, 99),
        "audio_route" to Rule.OneOf("bt_preferred", "device_only", "phone_direct"),
        "resolution" to Rule.OneOf("auto", "custom"),
        "custom_width" to Rule.Number(0, 4_096),
        "custom_height" to Rule.Number(0, 4_096),
        "aa_resolution" to Rule.OneOf("480p", "720p", "1080p", "other"),
        "fps_setting" to Rule.OneOf("30", "60", "other"),
        "encoder" to Rule.OneOf("qcom", "exynos", "mtk", "google-sw", "hisi", "unisoc", "other"),
        "send_location" to Rule.OneOf("on", "off"),
        "cars_saved" to Rule.OneOf("0", "1", "2", "3+"),
    )

    private val WEEK_SUMMARY_PROPS: Map<String, Rule> = linkedMapOf<String, Rule>(
        "week" to Rule.Shape(UsagePatterns.WEEK),
        "days_used" to Rule.Number(0, 7),
    ).apply { WeekCount.entries.forEach { put(it.prop, Rule.Number(0, it.max)) } }

    private val CRASH_PROPS: Map<String, Rule> = linkedMapOf(
        "type" to Rule.OneOf(
            "NullPointerException", "IllegalStateException", "IllegalArgumentException", "IndexOutOfBoundsException",
            "ClassCastException", "ConcurrentModificationException", "ArithmeticException", "NumberFormatException",
            "SecurityException", "IOException", "SocketException", "SocketTimeoutException", "SSLException",
            "EOFException", "FileNotFoundException", "MediaCodecException", "OutOfMemoryError", "StackOverflowError",
            "TimeoutException", "RemoteException", "other",
        ),
        "frame" to Rule.Shape(UsagePatterns.FRAME, UsagePatterns.NONE),
        "line" to Rule.Number(0, 99_999),
        "thread" to Rule.OneOf("main", "link", "aa", "video", "job", "other"),
        "in_session" to FLAG,
    )

    /** The most `car_month` events of one month: the cars with the most sessions. */
    const val MAX_CARS = 5

    /** The values of `car_month.make`. */
    val CAR_MAKES = Rule.OneOf(
        "chery", "changan", "geely", "faw", "saic-gm-wuling", "baic", "gac", "qoros", "dongfeng",
        "dongfeng-forthing", "brilliance", "proton", "vinfast", "maxus", "leapmotor", "jetour", "jac", "livan",
        "other",
    )

    /** The values of `car_month.sessions`: the sessions of the car in the month, as a range. */
    val CAR_SESSIONS = Rule.OneOf("1", "2-5", "6-20", "21+")

    /** The values of `car_month.screen`: the long side first. */
    val CAR_SCREENS =
        Rule.OneOf("800x480", "1024x600", "1280x480", "1280x720", "1920x720", "1920x1080", "other", "none")

    /**
     * The props of `car_month` that tell which car it is. The phone keeps them for each car and month
     * ([CarMonth.facts]); the other props come from the car's sessions.
     */
    val CAR_FACTS = listOf(
        "protocol", "make", "maker_code", "type_code", "hu_code", "project", "brand_text", "model_text", "hu_name",
        "car_sw",
    )

    private val CAR_MONTH_PROPS: Map<String, Rule> = linkedMapOf(
        "month" to MONTH,
        "protocol" to Rule.OneOf("carbitlink", "qdlink"),
        "make" to CAR_MAKES,
        "maker_code" to CODE,
        "type_code" to CODE,
        "hu_code" to CODE,
        "project" to Rule.Shape(UsagePatterns.PROJECT, UsagePatterns.NONE, check = UsagePatterns::isProject),
        "brand_text" to TEXT,
        "model_text" to TEXT,
        "hu_name" to TEXT,
        "car_sw" to
            Rule.Shape(UsagePatterns.VERSION, UsagePatterns.NONE, UsagePatterns.OTHER, check = UsagePatterns::isVersion),
        "cable" to FLAG,
        "wireless" to FLAG,
        "sessions" to CAR_SESSIONS,
        "result" to Rule.OneOf("picture", "streamed", "failed"),
        "screen" to CAR_SCREENS,
        "portrait" to FLAG,
    )

    /** Each event and the rule of each of its props. */
    val EVENTS: Map<String, Map<String, Rule>> = linkedMapOf(
        INSTALL to emptyMap(),
        ACTIVE_MONTH to ACTIVE_MONTH_PROPS,
        WEEK_SUMMARY to WEEK_SUMMARY_PROPS,
        CRASH to CRASH_PROPS,
        CAR_MONTH to CAR_MONTH_PROPS,
    )

    /**
     * The props of `week_summary` for [week] from that week's [counts]: every count of [WeekCount], 0 when the week
     * has none, and `days_used` from the bits of [days] (Monday is bit 0).
     */
    fun weekSummary(week: String, days: Int, counts: Map<String, Int>): Map<String, Any> =
        linkedMapOf<String, Any>("week" to week, "days_used" to Integer.bitCount(days and 0x7F)).apply {
            WeekCount.entries.forEach { put(it.prop, (counts[it.prop] ?: 0).coerceIn(0, it.max)) }
        }
}
