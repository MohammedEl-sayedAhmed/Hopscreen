package io.github.mohammedelsayedahmed.hopscreen.usage

/**
 * The Aptabase key of a build (AgDR-0019). A build has the counts only when it has a key that it may send with.
 * Without one, it counts nothing, sends nothing, and shows no notice and no switch.
 */
internal object UsageKey {

    /** An Aptabase key of the EU region. Every other value turns the counts off. */
    val PATTERN = Regex("A-EU-[A-Za-z0-9]{1,64}")

    /**
     * The key that this build sends with, or null when it must send nothing.
     * - A release build sends with [key], the key of its flavor (`-PusageKeyGithub` or `-PusageKeyPlay`).
     * - A debug build never sends with [key]. It sends only with [testKey] (`-PusageTestKey`), and its events say
     *   `isDebug: true`, so Aptabase keeps them apart.
     */
    fun sendKey(debug: Boolean, key: String, testKey: String): String? =
        (if (debug) testKey else key).trim().takeIf { PATTERN.matches(it) }
}
