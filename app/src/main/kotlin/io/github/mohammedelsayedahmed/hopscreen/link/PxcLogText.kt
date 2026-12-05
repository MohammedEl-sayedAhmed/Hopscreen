package io.github.mohammedelsayedahmed.hopscreen.link

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.WriteMasker

/**
 * The text a PXC request body gets in the log: the part after `len=N`.
 *
 * Default: a text body is shown with its IDs and secrets masked (see [WriteMasker]); a body that
 * is not text is not shown at all, only its length, which the caller logs. Verbose logging
 * (Settings > Debug) shows the raw body, as text or as the first bytes in hex.
 */
internal object PxcLogText {
    private const val MAX_CHARS = 300
    private const val MAX_HEX_BYTES = 48

    fun preview(body: ByteArray, verbose: Boolean, mask: (String) -> String = WriteMasker.session::mask): String {
        if (body.isEmpty()) return ""
        val text = String(body, Charsets.UTF_8)
        val isText = text.all { it == '\n' || it == '\r' || it == '\t' || it.code in 32..126 }
        return when {
            isText -> " " + oneLine(if (verbose) text else mask(text))
            verbose -> " hex=" + body.take(MAX_HEX_BYTES).joinToString("") { "%02X".format(it) }
            else -> " (binary body not logged)"
        }
    }

    // Masking runs on the whole body and the cut comes after it, so a cut never leaves half of a value.
    private fun oneLine(text: String) = text.replace(Regex("\\s+"), " ").take(MAX_CHARS)
}
