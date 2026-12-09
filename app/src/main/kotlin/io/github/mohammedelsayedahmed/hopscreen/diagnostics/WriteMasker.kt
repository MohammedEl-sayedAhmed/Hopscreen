package io.github.mohammedelsayedahmed.hopscreen.diagnostics

/**
 * Masks IDs and secrets in a text before it is written to the log, with the rules of [LogMasker].
 * The log holds car request bodies (see PxcLogText) and the JSON commands of a QDLink car (see
 * QdTransport), and a log file stays on the phone, so the values are hidden when the line is
 * written, not only when the logs are exported.
 *
 * One [LogMasker] lives as long as the process, which is one session, so the same value gets the
 * same placeholder in every line of the session. The placeholder is `<pxc-SESSION-N>`: it carries
 * the session id, so it cannot be mixed up with the same number in another session, or with the
 * `<id-N>` placeholders of the export.
 */
internal class WriteMasker(session: String) {
    private val masker = LogMasker("pxc-$session")

    /** [text] with every ID and secret in it replaced. Safe to call from any thread. */
    @Synchronized
    fun mask(text: String): String = masker.collectAndMask(text)

    companion object {
        /** The masker of the running session. */
        val session = WriteMasker(DiagnosticLogger.sessionId)
    }
}
