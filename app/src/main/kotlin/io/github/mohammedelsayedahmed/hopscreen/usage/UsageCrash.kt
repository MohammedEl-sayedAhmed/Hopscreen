package io.github.mohammedelsayedahmed.hopscreen.usage

import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * The props of the `crash` event of AgDR-0019, from a crash: the kind of error, its place in Hopscreen's own code,
 * the kind of thread and whether a car session was on. The exception message and the stack trace never go into them.
 */
internal object UsageCrash {

    /** The package of Hopscreen's own code. [frame] removes it from the class name. */
    const val PACKAGE = "io.github.mohammedelsayedahmed.hopscreen."

    /**
     * The `type` of each exception class, by its full name. A class that is not here takes the `type` of its
     * nearest parent class that is (`java.net.ConnectException` is a `SocketException`).
     */
    val TYPES: Map<String, String> = mapOf(
        "java.lang.NullPointerException" to "NullPointerException",
        "java.lang.IllegalStateException" to "IllegalStateException",
        "java.lang.IllegalArgumentException" to "IllegalArgumentException",
        "java.lang.IndexOutOfBoundsException" to "IndexOutOfBoundsException",
        "java.lang.ClassCastException" to "ClassCastException",
        "java.util.ConcurrentModificationException" to "ConcurrentModificationException",
        "java.lang.ArithmeticException" to "ArithmeticException",
        "java.lang.NumberFormatException" to "NumberFormatException",
        "java.lang.SecurityException" to "SecurityException",
        "java.io.IOException" to "IOException",
        "java.net.SocketException" to "SocketException",
        "java.net.SocketTimeoutException" to "SocketTimeoutException",
        "javax.net.ssl.SSLException" to "SSLException",
        "java.io.EOFException" to "EOFException",
        "java.io.FileNotFoundException" to "FileNotFoundException",
        "java.lang.OutOfMemoryError" to "OutOfMemoryError",
        "java.lang.StackOverflowError" to "StackOverflowError",
        "java.util.concurrent.TimeoutException" to "TimeoutException",
        "android.os.RemoteException" to "RemoteException",
    )

    /** The exceptions of `android.media.MediaCodec`, such as `MediaCodec.CodecException`, are `MediaCodecException`. */
    private const val MEDIA_CODEC = "android.media.MediaCodec$"

    /**
     * The `thread` kind of the app's own threads, by the name they get in the code. A name matches when it is the
     * same, or starts with it and a hyphen (`QDLink-reader`). `job` is the update job and the `usage` thread, which
     * runs job 3602.
     */
    val THREADS: List<Pair<String, String>> = listOf(
        "CarVideoEncoder" to "video",
        "AaVideoDecoder" to "video",
        "AdbTransport" to "link",
        "PxcHeartbeat" to "link",
        "QDLink" to "link",
        "SocketTransport" to "link",
        "car-hello" to "link",
        "car-name" to "link",
        "AaSessionProbe" to "aa",
        "AaTlsReceiver" to "aa",
        "AaMicCapture" to "aa",
        "AaVersionProbe" to "aa",
        "AndroidAuto-server" to "aa",
        "UpdateJob" to "job",
        Usage.THREAD to "job",
    )

    /**
     * The five props of the `crash` event for [throwable] on the thread [threadName]. [inSession] is true when a car
     * session was on. Only [throwable]'s own class and stack frames count, not its cause.
     */
    fun props(throwable: Throwable, threadName: String, inSession: Boolean): Map<String, Any> {
        val (frame, line) = place(throwable)
        return linkedMapOf(
            "type" to type(throwable),
            "frame" to frame,
            "line" to line,
            "thread" to thread(threadName),
            "in_session" to if (inSession) 1 else 0,
        )
    }

    /** The `type` of [throwable]: its class, or its nearest parent class, in the list, else `other`. */
    fun type(throwable: Throwable): String =
        type(generateSequence<Class<*>>(throwable.javaClass) { it.superclass }.map { it.name })

    /** The `type` of the first class name of [names] (a class, then its parent classes) that is in the list. */
    fun type(names: Sequence<String>): String {
        for (name in names) {
            if (name.startsWith(MEDIA_CODEC)) return "MediaCodecException"
            TYPES[name]?.let { return it }
        }
        return UsagePatterns.OTHER
    }

    /**
     * The `frame` and `line` of [throwable]: the top stack frame of a class in [PACKAGE], as `Class.method` without
     * [PACKAGE], and its line (0 when the line is not known). `none` and 0 when no frame is in Hopscreen's code, or
     * when that frame does not fit [UsagePatterns.FRAME].
     */
    fun place(throwable: Throwable): Pair<String, Int> {
        val top = throwable.stackTrace.firstOrNull { it.className.startsWith(PACKAGE) }
            ?: return UsagePatterns.NONE to 0
        val frame = top.className.removePrefix(PACKAGE) + "." + top.methodName
        if (!UsagePatterns.FRAME.matches(frame)) return UsagePatterns.NONE to 0
        return frame to top.lineNumber.coerceIn(0, 99_999)
    }

    /** The `thread` kind of the thread [name]: `main`, a kind of [THREADS], else `other`. */
    fun thread(name: String): String {
        if (name == "main") return "main"
        return THREADS.firstOrNull { (prefix, _) -> name == prefix || name.startsWith("$prefix-") }?.second
            ?: UsagePatterns.OTHER
    }
}

/**
 * `filesDir/usage-crash.json`: the props of the `crash` event, from the crash handler to the next start. It holds one
 * crash, the last one.
 */
internal class CrashFile(private val file: File) {

    /**
     * Writes [props]. The crash handler calls it on the crashing thread, so it does one small write and no more. A
     * write that the process death cuts short leaves a broken file, and [take] drops it.
     */
    fun write(props: Map<String, Any>) {
        file.writeText(JSONObject(props).toString())
    }

    /** The props that [write] left, or null when there are none or the file is broken. The file is deleted. */
    fun take(): Map<String, Any>? {
        if (!file.exists()) return null
        return try {
            val json = JSONObject(file.readText())
            json.keys().asSequence().associateWith { json.get(it) }
        } catch (e: IOException) {
            null
        } catch (e: JSONException) {
            null
        } finally {
            file.delete()
        }
    }
}
