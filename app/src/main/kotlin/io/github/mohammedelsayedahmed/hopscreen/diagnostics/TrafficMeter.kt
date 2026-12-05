package io.github.mohammedelsayedahmed.hopscreen.diagnostics

/**
 * Counts frequent messages (video and audio frames, touch moves, heartbeats, pings) and writes
 * one line per second in place of one line per message, for example
 * `traffic 1.002s: video-tx 30x 812345B | heartbeat-rx 1x 20B`.
 *
 * A window ends at the first [add] or [flushIfDue] one second after it started, so a quiet
 * second writes nothing and the line names the real length of its window. Call [flush] when
 * the session ends. Safe to call from several threads.
 */
class TrafficMeter(
    private val emit: (String) -> Unit,
    private val windowMs: Long = 1000,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Count(var messages: Int = 0, var bytes: Long = 0)

    private val counts = LinkedHashMap<String, Count>()
    private var windowStart = -1L

    @Synchronized
    fun add(kind: String, bytes: Int) {
        val now = clock()
        if (windowStart < 0) windowStart = now else if (now - windowStart >= windowMs) flushAt(now)
        counts.getOrPut(kind) { Count() }.apply {
            messages++
            this.bytes += bytes
        }
    }

    /** For a timer: ends the window when it is a second old, also when no message came. */
    @Synchronized
    fun flushIfDue() {
        val now = clock()
        if (windowStart >= 0 && now - windowStart >= windowMs) flushAt(now)
    }

    @Synchronized
    fun flush() = flushAt(clock())

    private fun flushAt(now: Long) {
        if (counts.isNotEmpty()) emit(line(now - windowStart, counts.map { (kind, c) -> Triple(kind, c.messages, c.bytes) }))
        counts.clear()
        windowStart = now
    }

    internal companion object {
        fun line(windowMs: Long, counts: List<Triple<String, Int, Long>>): String =
            String.format(java.util.Locale.US, "traffic %d.%03ds: ", windowMs / 1000, windowMs % 1000) +
                counts.joinToString(" | ") { (kind, messages, bytes) -> "$kind ${messages}x ${bytes}B" }
    }
}
