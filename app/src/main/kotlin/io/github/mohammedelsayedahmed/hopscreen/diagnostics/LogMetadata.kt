package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import android.content.Context
import io.github.mohammedelsayedahmed.hopscreen.car.CarFacts
import io.github.mohammedelsayedahmed.hopscreen.car.CarNameStore
import java.io.File

/** What the phone and the app can say about themselves, without any unique ID. */
internal data class DeviceFacts(
    val phoneMaker: String,
    val phoneModel: String,
    val androidVersion: String,
    val sdk: Int,
    /** `<version name> (<version code>)`, or `not installed`. */
    val androidAuto: String,
    /** The last car that said who it is, or null when no car did. */
    val car: CarFacts?,
) {
    companion object {
        private const val ANDROID_AUTO_PACKAGE = "com.google.android.projection.gearhead"

        fun read(context: Context) = DeviceFacts(
            phoneMaker = android.os.Build.MANUFACTURER,
            phoneModel = android.os.Build.MODEL,
            androidVersion = android.os.Build.VERSION.RELEASE,
            sdk = android.os.Build.VERSION.SDK_INT,
            androidAuto = androidAuto(context),
            car = runCatching { CarNameStore.lastCar(context) }.getOrNull(),
        )

        fun androidAuto(context: Context): String = runCatching {
            context.packageManager.getPackageInfo(ANDROID_AUTO_PACKAGE, 0).let { "${it.versionName} (${it.longVersionCode})" }
        }.getOrDefault("not installed")
    }
}

/** What a scan of the kept log files found. [from] and [to] are the wall times as the lines write them. */
internal data class LogScan(
    val files: Int,
    val bytes: Long,
    val from: String?,
    val to: String?,
    /** Every session that has a line in the files, oldest first. */
    val sessions: List<String>,
    /** The sessions that have a crash mark. */
    val crashed: List<String>,
)

/**
 * The `metadata.json` in the zip of "Send logs": which build, phone, Android, Android Auto and car
 * the logs come from, which time they cover, and which sessions crashed. A later tool (the replay
 * of #42) reads it, so [SCHEMA] goes up when a field changes its meaning.
 *
 * It holds no unique ID: no serial number, no hardware address, no UUID, no Wi-Fi name. Session
 * ids are random numbers of one app run. The car fields are what the car or the car tables call
 * the car, never a name the driver typed.
 */
internal object LogMetadata {
    const val SCHEMA = 1
    const val FILE_NAME = "metadata.json"

    /** Reads [files] once. The order of the files does not matter. */
    fun scan(files: List<File>): LogScan {
        var from: String? = null
        var to: String? = null
        val sessions = LinkedHashSet<String>()
        val crashed = LinkedHashSet<String>()
        files.forEach { f ->
            f.useLines { lines ->
                lines.forEach { line ->
                    val (time, session) = LogFormat.timeAndSession(line) ?: return@forEach
                    // The times have one fixed format, so the text order is the time order.
                    if (from == null || time < from!!) from = time
                    if (to == null || time > to!!) to = time
                    sessions += session
                    LogFormat.crashedSession(line)?.let { crashed += it }
                }
            }
        }
        return LogScan(files.size, files.sumOf { it.length() }, from, to, sessions.toList(), crashed.toList())
    }

    /** The JSON text. [build] is the build line of [BuildIdentity.line]. */
    fun json(build: String, facts: DeviceFacts, scan: LogScan, timeZone: String): String {
        val car = facts.car
        return obj(
            "schema" to SCHEMA.toString(),
            "build" to str(build),
            "phone" to obj("maker" to str(facts.phoneMaker), "model" to str(facts.phoneModel)),
            "android" to obj("version" to str(facts.androidVersion), "sdk" to facts.sdk.toString()),
            "androidAuto" to str(facts.androidAuto),
            "car" to obj(
                "make" to str(car?.make ?: UNKNOWN),
                "name" to str(car?.name ?: UNKNOWN),
                "project" to str(car?.project ?: UNKNOWN),
            ),
            "logs" to obj(
                "from" to str(scan.from ?: UNKNOWN),
                "to" to str(scan.to ?: UNKNOWN),
                "timeZone" to str(timeZone),
                "files" to scan.files.toString(),
                "bytes" to scan.bytes.toString(),
            ),
            "sessions" to array(scan.sessions),
            "crashedSessions" to array(scan.crashed),
        ) + "\n"
    }

    private const val UNKNOWN = "unknown"

    private fun str(value: String): String {
        val sb = StringBuilder("\"")
        value.forEach { c ->
            when {
                c == '"' -> sb.append("\\\"")
                c == '\\' -> sb.append("\\\\")
                c == '\n' -> sb.append("\\n")
                c == '\r' -> sb.append("\\r")
                c == '\t' -> sb.append("\\t")
                c.code < 0x20 -> sb.append(String.format(java.util.Locale.US, "\\u%04x", c.code))
                else -> sb.append(c)
            }
        }
        return sb.append('"').toString()
    }

    private fun array(values: List<String>) = values.joinToString(", ", "[", "]") { str(it) }

    /** An object with one member per line; a nested object is indented one more level. */
    private fun obj(vararg members: Pair<String, String>): String =
        members.joinToString(",\n", "{\n", "\n}") { (key, value) -> "  ${str(key)}: ${value.replace("\n", "\n  ")}" }
}
