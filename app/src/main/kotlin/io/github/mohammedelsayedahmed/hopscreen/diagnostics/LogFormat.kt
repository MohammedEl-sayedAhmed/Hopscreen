package io.github.mohammedelsayedahmed.hopscreen.diagnostics

/** What part of the app a log line comes from. Every line in the timeline has one. */
enum class LogCategory { UI, SETTING, APP, SYSTEM, SERVICE, LINK, CAR, AA, VIDEO, AUDIO, TOUCH, ERROR }

/** The timeline line format, kept free of Android calls so it can be unit-tested. */
internal object LogFormat {

    /** The category of a logger tag that was in use before the timeline existed. */
    fun categoryFor(tag: String): LogCategory = when {
        tag == "ui" -> LogCategory.UI
        tag == "settings" || tag == "car-profiles" -> LogCategory.SETTING
        tag == "aa-audio" || tag == "aa-mic" -> LogCategory.AUDIO
        tag == "aa-touch" -> LogCategory.TOUCH
        tag.startsWith("aa-") -> LogCategory.AA
        tag == "car-session" -> LogCategory.CAR
        tag == "car-display" -> LogCategory.VIDEO
        tag == "wireless" || tag == "link" || tag == "usb-sniff" || tag == "adb-probe" -> LogCategory.LINK
        tag == "phone" || tag == "system" -> LogCategory.SYSTEM
        tag == "service" -> LogCategory.SERVICE
        else -> LogCategory.APP
    }

    /**
     * `<wall time> +<seconds since the session started> s=<session> <CATEGORY> [<tag>] <message>`.
     * Lines after the first one of a multi-line message (split at a line feed, a carriage return or both) are indented, so every line that starts
     * at column 0 is one event.
     */
    fun line(wallTime: String, sinceStartMs: Long, session: String, category: LogCategory, tag: String, message: String): String {
        val seconds = String.format(java.util.Locale.US, "%d.%03d", sinceStartMs / 1000, sinceStartMs % 1000)
        // A bare carriage return also ends a line for a reader, so it is indented like a line feed.
        val body = message.replace("\r\n", "\n").replace('\r', '\n').replace("\n", "\n    ")
        return "$wallTime +$seconds s=$session ${category.name.padEnd(7)} [$tag] $body"
    }

    /** The tag of the line that marks a session as crashed. */
    const val CRASH_TAG = "crash"

    /** The text a crash mark starts with. */
    const val CRASH_MARK = "session crashed"

    private val timeAndSession = Regex("""^(\S+) \+\d+\.\d{3} s=(\w+) """)
    private val crashMark = Regex("""^\S+ \+\d+\.\d{3} s=(\w+) ERROR +\[$CRASH_TAG] $CRASH_MARK""")

    /** The wall time and the session id of a timeline line; null for an indented line or one in another shape. */
    fun timeAndSession(line: String): Pair<String, String>? =
        timeAndSession.find(line)?.let { it.groupValues[1] to it.groupValues[2] }

    /** The session id when [line] is a crash mark, else null. */
    fun crashedSession(line: String): String? = crashMark.find(line)?.groupValues?.get(1)
}
