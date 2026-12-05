package io.github.mohammedelsayedahmed.hopscreen.link

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.WriteMasker

/**
 * The text a PXC request body gets in the log: the part after `len=N`.
 *
 * Default: a text body is shown with its IDs and secrets masked (see [WriteMasker]); a body that
 * is not text is not shown at all, only its length, which the caller logs. Text is valid UTF-8 with no control character. Verbose logging
 * (Settings > Debug) shows the raw body, as text or as the first bytes in hex.
 */
internal object PxcLogText {
    private const val MAX_CHARS = 300
    private const val MAX_HEX_BYTES = 48
    /** What the log shows when the mask fails: a fault in the mask must never break the link or leak the body. */
    private const val NOT_LOGGED = " (body not logged)"

    fun preview(body: ByteArray, verbose: Boolean, mask: (String) -> String = WriteMasker.session::mask): String {
        if (body.isEmpty()) return ""
        val text = String(body, Charsets.UTF_8)
        // Valid UTF-8 with no control character is text, also with non-ASCII letters (a car brand, a name).
        val isText = '\uFFFD' !in text && text.all { it == '\n' || it == '\r' || it == '\t' || !it.isISOControl() }
        return when {
            isText -> " " + oneLine(if (verbose) text else (runCatching { mask(text) }.getOrNull() ?: return NOT_LOGGED))
            verbose -> " hex=" + body.take(MAX_HEX_BYTES).joinToString("") { "%02X".format(it) }
            else -> " (binary body not logged)"
        }
    }

    // Masking runs on the whole body and the cut comes after it, so a cut never leaves half of a value.
    private fun oneLine(text: String) = text.replace(Regex("\\s+"), " ").take(MAX_CHARS)
}
