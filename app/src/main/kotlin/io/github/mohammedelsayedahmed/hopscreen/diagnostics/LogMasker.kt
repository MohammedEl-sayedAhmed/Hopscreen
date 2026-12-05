package io.github.mohammedelsayedahmed.hopscreen.diagnostics

/**
 * Hides personal data and unique IDs in exported logs, so a log can be shared or kept as test data.
 *
 * Masked: the chassis number (VIN), unique IDs such as `CarUUID` and `PhoneUUID`, serial numbers,
 * hardware (MAC) addresses, the phone's own name (it often holds the owner's name), phone numbers,
 * e-mail addresses, and Wi-Fi names and passwords.
 * Kept: what describes the car or phone, such as car type and model, factory codes, `ProjectID`,
 * `CarName`, phone brand and model, versions, and IP addresses on the car link.
 *
 * Pass 1 ([collect]) reads every line and finds the values. Pass 2 ([mask]) replaces each value
 * everywhere: as text with a placeholder (`<id-1>`, the same value gives the same placeholder),
 * and inside hex dumps with `2A` bytes, so raw protocol dumps do not leak it.
 *
 * Secrets and personal values (passwords, Wi-Fi names, names, e-mail addresses, phone numbers) are
 * masked at any length. Only for ID keys are short numbers skipped, because they are counters and
 * also show up in times. A value shorter than [WHOLE_TOKEN_BELOW] is replaced only as a whole
 * token, so it cannot cut into a longer ID or a number; a longer value is replaced wherever it is.
 */
class LogMasker(
    /**
     * Placeholders read `<prefix-N>`. The export uses `id`. The write-time mask for car request
     * bodies uses a prefix with the session id (see [WriteMasker]), so a value masked while the
     * line was written never shares a placeholder with a different value masked at export.
     */
    private val prefix: String = "id",
) {
    private class Masked(val value: String, val placeholder: String, val hex: String, val hexMask: String) {
        val wholeToken = if (value.length >= WHOLE_TOKEN_BELOW) null else Regex("(?<![A-Za-z0-9])" + Regex.escape(value) + "(?![A-Za-z0-9])")
        // Hex dumps put a space between bytes, so this keeps the match on byte edges.
        val hexRegex = Regex("(?<![0-9A-Fa-f])" + Regex.escape(hex) + "(?![0-9A-Fa-f])")
    }

    private val placeholders = LinkedHashMap<String, String>()
    private var ordered: List<Masked>? = null

    fun collect(line: String) {
        JSON_FIELD.findAll(line).forEach {
            val key = it.groupValues[1]
            val value = it.groupValues[2]
            when {
                SECRET_KEY.matches(key) || OPAQUE_BLOB.matches(value) -> addSecret(value)
                PIN_KEY.matches(key) -> if (value.length >= MIN_LENGTH) add(value)
                PERSONAL_KEY.matches(key) -> addId(value, MIN_LENGTH)
            }
        }
        KEY_VALUE.findAll(line).forEach {
            if (SECRET_KEY.matches(it.groupValues[1])) addSecret(it.groupValues[2]) else addId(it.groupValues[2], MIN_LENGTH_KEY_VALUE)
        }
        HW_ADDRESS.findAll(line).forEach { addId(it.value, MIN_LENGTH) }
    }

    fun mask(line: String): String {
        if (placeholders.isEmpty()) return line
        var out = line
        for (m in maskedValues()) {
            if (m.value in out) out = m.wholeToken?.replace(out, Regex.escapeReplacement(m.placeholder)) ?: out.replace(m.value, m.placeholder)
            if (m.hex in out) out = m.hexRegex.replace(out, m.hexMask)
        }
        return out
    }

    /** Collects the values in [line], then masks it: for a line that is written once and never seen again. */
    fun collectAndMask(line: String): String {
        collect(line)
        return mask(line)
    }

    /** How many different values are masked. */
    val size: Int get() = placeholders.size

    /** A unique ID: a short number is a counter, not an ID, and it also shows up in times. */
    private fun addId(value: String, minLength: Int) {
        if (value.length < minLength || (value.all { it.isDigit() } && value.length < MIN_LENGTH_NUMBER)) return
        add(value)
    }

    /** A secret or a personal value: masked at any length. */
    private fun addSecret(value: String) = add(value)

    private fun add(value: String) {
        if (value.isEmpty() || value in IGNORED || value in placeholders || PLACEHOLDER.matches(value)) return
        placeholders[value] = "<$prefix-${placeholders.size + 1}>"
        ordered = null
    }

    /** Longest first, so a value that contains another one is replaced whole. */
    private fun maskedValues(): List<Masked> = ordered ?: placeholders.entries
        .sortedByDescending { it.key.length }
        .map { (value, placeholder) -> Masked(value, placeholder, hexOf(value), hexMask(value)) }
        .also { ordered = it }

    private fun hexOf(value: String) = value.toByteArray().joinToString(" ") { String.format(java.util.Locale.US, "%02X", it) }

    private fun hexMask(value: String) = value.toByteArray().joinToString(" ") { "2A" }

    private companion object {
        const val WHOLE_TOKEN_BELOW = 8
        const val MIN_LENGTH = 4
        /** `serial=0x1b` in a protocol dump is a counter, not an ID; real serials are long. */
        const val MIN_LENGTH_KEY_VALUE = 6
        const val MIN_LENGTH_NUMBER = 6
        val JSON_FIELD = Regex("\"(\\w+)\"\\s*:\\s*\"([^\"]+)\"")
        /** JSON keys whose value is personal or identifies one unit. Model and type keys are not here on purpose. */
        val PERSONAL_KEY = Regex(
            "(?i)\\w*uuid|vin|\\w*chassis\\w*|\\w*serial\\w*|sn|\\w*imei\\w*|\\w*(mobile|phone)(num|number)\\w*|" +
                "\\w*email\\w*|bluetoothaddr|\\w*macaddr\\w*|mac|\\w*ssid|\\w*password|\\w*passphrase|phonename|devicename|ownername|username|" +
                // Keys of the CarbitLink request bodies (docs/CarbitLink-Protocol.md): the head unit's ID, the Bluetooth
                // name, address and PIN, the FTP-style user name and password, and any token.
                "huid|\\w*pwd|bt(name|address|addr)|\\w*token\\w*",
        )
        /** Keys whose value is secret or names a person: masked at any length. */
        val SECRET_KEY = Regex(
            "(?i)\\w*ssid|\\w*password|\\w*passphrase|\\w*email\\w*|\\w*(mobile|phone)(num|number)\\w*|phonename|devicename|ownername|username|" +
                "\\w*pwd|btname|\\w*token\\w*",
        )
        /** Keys of a PIN. A PIN is a short number, so it is masked from [MIN_LENGTH] on, which the ID rule would skip. */
        val PIN_KEY = Regex("(?i)\\w*pin")
        /** A long value with no spaces and only base64, hex or URL-safe characters: an opaque blob, possibly a credential. */
        val OPAQUE_BLOB = Regex("[A-Za-z0-9+/=_-]{48,}")
        /** A placeholder this class wrote: it is already masked and is never masked again. */
        val PLACEHOLDER = Regex("<[a-z]+(?:-[0-9a-f]+)*-\\d+>")
        val KEY_VALUE = Regex("(?i)\\b(serial|vin|ssid|bssid|passphrase|password)=['\"]?(<unknown ssid>|[^\\s,'\")}\\]]+)")
        /**
         * Six colon-separated hex bytes: a MAC address, also after a label such as `addr:` or `mac:`.
         * Six bytes next to a further byte (a separate two-digit token joined by a colon) are part of
         * a longer run, such as a certificate fingerprint, and are not one.
         */
        val HW_ADDRESS = Regex(
            "(?<![0-9A-Fa-f])(?<!(?<![0-9A-Za-z])[0-9A-Fa-f]{2}:)" +
                "[0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5}" +
                "(?![0-9A-Fa-f])(?!:[0-9A-Fa-f]{2}(?![0-9A-Za-z]))",
        )
        // Android's placeholder addresses carry nothing personal.
        val IGNORED = setOf("00:00:00:00:00:00", "02:00:00:00:00:00", "null", "unknown", "<unknown ssid>")
    }
}
