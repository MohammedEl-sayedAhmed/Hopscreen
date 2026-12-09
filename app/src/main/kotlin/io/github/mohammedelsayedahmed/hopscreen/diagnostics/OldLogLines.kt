package io.github.mohammedelsayedahmed.hopscreen.diagnostics

/**
 * Rewrites, in the log export, the line shapes that versions before #134 wrote with personal data.
 * The log files of those versions stay on the phone and go into each export, so their lines get
 * the form that the current code writes:
 *
 * - `  device_name='NAME'` (the discovery request, at each Android Auto session) becomes
 *   `  device_name: N chars` or `  device_name: empty`.
 * - `MESSAGE on ch14|ch15|ch17 ... (NB) [hex]` and `MESSAGE on ch13 MEDIA_CONFIG (NB) [hex]`
 *   (message 0x8003, the song data) get [OMITTED] in place of the hex preview.
 * - `QD RX raw #N (n bytes): HEX | ASCII` and `QD RX junk (n bytes): HEX | ASCII` keep only the
 *   length; `QD RX type=T format=F size=S (n bytes): HEX | ASCII` keeps only the size.
 *
 * Every other line stays as it is, so old logs stay usable for car checks.
 */
internal object OldLogLines {

    /** The same text as `AaMessageLine.OMITTED`. */
    const val OMITTED = "[hex omitted: personal data]"

    /** Written in place of the bytes of an old QDLink dump. */
    const val BYTES_OMITTED = "[bytes omitted]"

    /** The closing quote is missing when the name held a line break; the rest of the name is then on the next line. */
    private val DEVICE_NAME = Regex("(  device_name)='(.*?)'?$")

    /** The names that message 0x8003 had in old lines on ch13. */
    private const val SONG_DATA_NAMES = "MEDIA_CONFIG|msg#32771"

    private val PERSONAL_MESSAGE = Regex(
        "(MESSAGE on (?:ch14|ch15|ch17) \\S+ \\(\\d+B\\)|MESSAGE on ch13 (?:$SONG_DATA_NAMES) \\(\\d+B\\)) \\[[^\\]]*\\]$",
    )

    private val RAW_OR_JUNK = Regex("(QD RX (?:raw #\\d+|junk) \\(\\d+ bytes\\)): (?!no frame start$).*$")

    private val UNKNOWN_PAYLOAD = Regex("(QD RX type=\\d+ format=\\d+ size=\\d+) \\(\\d+ bytes\\): .*$")

    /** [line] in its current form, or [line] itself when it has none of the old shapes. */
    fun rewrite(line: String): String = when {
        "device_name='" in line -> DEVICE_NAME.replace(line) {
            val name = it.groupValues[2]
            it.groupValues[1] + if (name.isEmpty()) ": empty" else ": ${name.length} chars"
        }
        "MESSAGE on ch1" in line -> PERSONAL_MESSAGE.replace(line) { it.groupValues[1] + " " + OMITTED }
        "QD RX " in line -> {
            val dump = RAW_OR_JUNK.replace(line) { it.groupValues[1] + ": " + BYTES_OMITTED }
            UNKNOWN_PAYLOAD.replace(dump) { it.groupValues[1] }
        }
        else -> line
    }
}
