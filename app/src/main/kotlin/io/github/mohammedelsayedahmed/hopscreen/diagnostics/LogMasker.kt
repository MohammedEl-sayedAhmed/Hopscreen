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
 * A value under a sensitive key is masked whatever its type: a string (also with escaped quotes), a
 * number, `true`, `false`, `null`, or an object or array with everything inside it ([JsonLeaves] reads
 * valid JSON at any depth). A number, boolean or null is replaced in place by `"<masked>"` (or by the
 * placeholder of a long number), because replacing `true` or `1` by value would hit the rest of the log.
 * Text that is not valid JSON, for example a body that was cut, is covered by a regex for the
 * values that sit right after a key.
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
    private var count = 0
    private var ordered: List<Masked>? = null

    fun collect(line: String) {
        // Values under a key, at the top of the text: a string (with escapes), a number, true, false or null.
        JSON_FIELD.findAll(line).forEach {
            val cls = keyClass(it.groupValues[1])
            val string = it.groups[2]?.value
            val scalar = it.groups[3]?.value
            when {
                string != null -> if (OPAQUE_BLOB.matches(string)) addSecret(string) else if (cls != null) collectString(cls, string)
                scalar != null && cls != null -> collectScalar(cls, scalar)
            }
        }
        // Values at any depth under a sensitive key, of any type: valid JSON only.
        if ('{' in line || '[' in line) {
            JsonLeaves.find(line, ::keyClass).forEach {
                val text = line.substring(it.start, it.end)
                if (it.isString) collectString(it.keyClass, text.substring(1, text.length - 1)) else collectScalar(it.keyClass, text)
            }
        }
        KEY_VALUE.findAll(line).forEach {
            if (SECRET_KEY.matches(it.groupValues[1])) addSecret(it.groupValues[2]) else addId(it.groupValues[2], MIN_LENGTH_KEY_VALUE)
        }
        HW_ADDRESS.findAll(line).forEach { addId(it.value, MIN_LENGTH) }
    }

    fun mask(line: String): String {
        var out = maskScalars(line)
        if (placeholders.isEmpty()) return out
        for (m in maskedValues()) {
            if (m.value in out) out = m.wholeToken?.replace(out, Regex.escapeReplacement(m.placeholder)) ?: out.replace(m.value, m.placeholder)
            if (m.hex in out) out = m.hexRegex.replace(out, m.hexMask)
        }
        return out
    }

    /**
     * A number, `true`, `false` or `null` under a sensitive key is replaced where it stands, as a
     * string (`"<id-3>"` when the number is a known value, else `"<masked>"`), so the line stays valid
     * JSON. A boolean or a short number must not be replaced by value: that would hit every other
     * `true` or `1` in the log.
     */
    private fun maskScalars(line: String): String {
        if (':' !in line) return line
        var out = line
        if ('{' in out || '[' in out) {
            JsonLeaves.find(out, ::keyClass).filter { !it.isString }.sortedByDescending { it.start }.forEach {
                out = out.replaceRange(it.start, it.end, scalarPlaceholder(out.substring(it.start, it.end)))
            }
        }
        // Text that is not valid JSON, for example a body cut in the middle.
        return SCALAR_FIELD.replace(out) {
            if (keyClass(it.groupValues[2]) == null) it.value else it.groupValues[1] + scalarPlaceholder(it.groupValues[3])
        }
    }

    private fun scalarPlaceholder(text: String) = "\"" + (placeholders[text] ?: MASKED) + "\""

    private fun keyClass(key: String): KeyClass? = when {
        SECRET_KEY.matches(key) -> KeyClass.SECRET
        PIN_KEY.matches(key) -> KeyClass.PIN
        PERSONAL_KEY.matches(key) -> KeyClass.PERSONAL
        else -> null
    }

    /** A string value under a key of [cls]. [raw] is the text as the line has it, with JSON escapes. */
    private fun collectString(cls: KeyClass, raw: String) {
        val plain = JsonLeaves.unescape(raw)
        val forms = listOf(raw, plain).distinct()
        when (cls) {
            KeyClass.SECRET -> add(forms)
            KeyClass.PIN -> if (plain.length >= MIN_LENGTH) add(forms)
            KeyClass.PERSONAL -> if (plain.length >= MIN_LENGTH && !(plain.all { it.isDigit() } && plain.length < MIN_LENGTH_NUMBER)) add(forms)
        }
    }

    /** A number, `true`, `false` or `null` under a key of [cls]: by value only when it is long enough to be an ID. */
    private fun collectScalar(cls: KeyClass, text: String) {
        if (text[0] != '-' && !text[0].isDigit()) return
        val digits = text.count { it.isDigit() }
        val min = if (cls == KeyClass.PERSONAL) MIN_LENGTH_NUMBER else MIN_LENGTH
        if (digits >= min) add(listOf(text))
    }

    /** Collects the values in [line], then masks it: for a line that is written once and never seen again. */
    fun collectAndMask(line: String): String {
        collect(line)
        return mask(line)
    }

    /** How many different values are masked. */
    val size: Int get() = count

    /** A unique ID: a short number is a counter, not an ID, and it also shows up in times. */
    private fun addId(value: String, minLength: Int) {
        if (value.length < minLength || (value.all { it.isDigit() } && value.length < MIN_LENGTH_NUMBER)) return
        add(listOf(value))
    }

    /** A secret or a personal value: masked at any length. */
    private fun addSecret(value: String) = add(listOf(value))

    /** One value, written in one or more forms (with and without JSON escapes): all forms share one placeholder. */
    private fun add(forms: List<String>) {
        val known = forms.firstNotNullOfOrNull { placeholders[it] }
        val placeholder = known ?: run {
            val first = forms[0]
            if (first.isEmpty() || first in IGNORED || PLACEHOLDER.matches(first)) return
            "<$prefix-${++count}>"
        }
        forms.forEach { if (it.isNotEmpty() && it !in placeholders) placeholders[it] = placeholder }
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
        /**
         * `"key": value` with a string value (escaped quotes allowed, group 2) or an unquoted one
         * (a number, `true`, `false` or `null`, group 3). The string part is an unrolled loop, so a
         * long value cannot overflow the regex stack.
         */
        val JSON_FIELD = Regex("\"(\\w+)\"\\s*:\\s*(?:\"([^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+)\"|(true|false|null|-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)(?![\\w.]))")
        /** An unquoted value under a key, for replacing in place (group 1 is the key and the colon, 2 the key, 3 the value). */
        val SCALAR_FIELD = Regex("(\"(\\w+)\"\\s*:\\s*)(true|false|null|-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)(?![\\w.])")
        const val MASKED = "<masked>"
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
        val IGNORED = setOf("00:00:00:00:00:00", "02:00:00:00:00:00", "null", "unknown", "<unknown ssid>", MASKED)
    }
}
