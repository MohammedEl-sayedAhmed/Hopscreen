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
            val key = it.groupValues[2]
            val cls = keyClass(key)
            val string = it.groups[3]?.value
            val scalar = it.groups[4]?.value
            when {
                string != null -> collectField(key, cls, string)
                scalar != null && cls != null -> collectScalar(cls, scalar)
            }
        }
        // Values at any depth under a sensitive key, of any type: valid JSON only.
        if (hasSensitiveKey(line)) {
            JsonLeaves.find(line, ::keyClass).forEach {
                val text = line.substring(it.start, it.end)
                if (it.isString) collectString(it.keyClass, text.substring(1, text.length - 1)) else collectScalar(it.keyClass, text)
            }
        }
        KEY_VALUE.findAll(line).forEach {
            if (SECRET_KEY.matches(it.groupValues[1])) addSecret(it.groupValues[2]) else addId(it.groupValues[2], MIN_LENGTH_KEY_VALUE)
        }
        if (mayHoldHardwareAddress(line)) HW_ADDRESS.findAll(line).forEach { addId(it.value, MIN_LENGTH) }
    }

    /** A cheap test that is true for every line with six colon-separated bytes (five colons, three characters apart), so the regex runs on few lines. */
    private fun mayHoldHardwareAddress(line: String): Boolean {
        var i = line.indexOf(':')
        while (i >= 0 && i + 12 < line.length) {
            if (line[i + 3] == ':' && line[i + 6] == ':' && line[i + 9] == ':' && line[i + 12] == ':') return true
            i = line.indexOf(':', i + 1)
        }
        return false
    }

    fun mask(line: String): String {
        var out = maskScalars(line)
        if (placeholders.isNotEmpty()) {
            for (m in maskedValues()) {
                if (m.value in out) out = m.wholeToken?.replace(out, Regex.escapeReplacement(m.placeholder)) ?: out.replace(m.value, m.placeholder)
                if (m.hex in out) out = m.hexRegex.replace(out, m.hexMask)
            }
        }
        for (m in shortValues()) {
            if (m.hex != null && m.hex in out) out = m.hexRegex!!.replace(out, m.hexMask)
            if ("://" in out && '@' in out) out = m.userInfo.replace(out) { it.groupValues[1] + placeholderOf(m.slot) }
        }
        return out
    }

    /**
     * A number, `true`, `false` or `null` under a sensitive key is replaced where it stands, as a
     * string (`"<id-3>"` when the number is a known value, else `"<masked>"`), so the line stays valid
     * JSON. A secret string that is too common to replace by value (`"true"`, `"1"`) is replaced in
     * place the same way. A boolean or a short value must not be replaced by value: that would hit
     * every other `true` or `1` in the log.
     */
    private fun maskScalars(line: String): String {
        if (':' !in line || !hasSensitiveKey(line)) return line
        var out = line
        if ('{' in out || '[' in out) {
            JsonLeaves.find(out, ::keyClass).filter { inPlace(out, it) }.sortedByDescending { it.start }.forEach {
                out = out.replaceRange(it.start, it.end, scalarPlaceholder(out.substring(it.start, it.end)))
            }
        }
        // Text that is not valid JSON, for example a body cut in the middle.
        return JSON_FIELD.replace(out) {
            val cls = keyClass(it.groupValues[2])
            val string = it.groups[3]?.value
            val scalar = it.groups[4]?.value
            when {
                cls == null -> it.value
                scalar != null -> it.groupValues[1] + scalarPlaceholder(scalar)
                string != null && cls != KeyClass.PERSONAL && isCommon(JsonLeaves.unescape(string)) -> it.groupValues[1] + "\"" + MASKED + "\""
                else -> it.value
            }
        }
    }

    /** A leaf that is replaced in place: any non-string, or a common secret string. */
    private fun inPlace(text: String, leaf: JsonLeaves.Leaf): Boolean {
        if (!leaf.isString) return true
        val plain = JsonLeaves.unescape(text.substring(leaf.start + 1, leaf.end - 1))
        return leaf.keyClass != KeyClass.PERSONAL && plain.isNotEmpty() && isCommon(plain)
    }

    /** A value that appears all over a log by chance: it is never replaced by value. */
    private fun isCommon(plain: String) = plain.length < MIN_LENGTH || plain.lowercase() in COMMON_WORDS

    private fun scalarPlaceholder(text: String) = "\"" + (placeholders[text] ?: MASKED) + "\""

    /** True when [line] holds a key of a sensitive class. The class of each key is remembered, so a log of the same few keys costs one lookup per key. */
    private fun hasSensitiveKey(line: String): Boolean = KEY_ONLY.findAll(line).any { keyClass(JsonLeaves.unescape(it.groupValues[1])) != null }

    /** The class of each key seen so far; a key with no class is stored as null, so it is not worked out again. */
    private val keyClasses = HashMap<String, KeyClass?>()

    private fun keyClass(key: String): KeyClass? {
        if (keyClasses.size > MAX_KEYS) keyClasses.clear()
        if (key in keyClasses) return keyClasses[key]
        val cls = when {
            SECRET_KEY.matches(key) -> KeyClass.SECRET
            PIN_KEY.matches(key) -> KeyClass.PIN
            PERSONAL_KEY.matches(key) -> KeyClass.PERSONAL
            else -> null
        }
        keyClasses[key] = cls
        return cls
    }

    /** A string under any key: a blob, or an address of the hardware, is a secret; else by the class of the key. */
    private fun collectField(key: String, cls: KeyClass?, raw: String) {
        val plain = JsonLeaves.unescape(raw)
        val forms = listOf(raw, plain).distinct()
        when {
            OPAQUE_BLOB.matches(plain) -> add(forms)
            cls != null -> collectString(cls, raw)
            ADDRESS_KEY.matches(key) && HW_PLAIN.matches(plain) -> add(forms)
        }
    }

    /** A string value under a key of [cls]. [raw] is the text as the line has it, with JSON escapes. */
    private fun collectString(cls: KeyClass, raw: String) {
        val plain = JsonLeaves.unescape(raw)
        val forms = listOf(raw, plain).distinct()
        when (cls) {
            KeyClass.SECRET, KeyClass.PIN -> if (isCommon(plain)) addShort(forms) else add(forms)
            KeyClass.PERSONAL -> if (plain.length >= MIN_LENGTH && !(plain.all { it.isDigit() } && plain.length < MIN_LENGTH_NUMBER)) add(forms)
        }
    }

    /** A number, `true`, `false` or `null` under a key of [cls]: by value only when it is long enough to be an ID. */
    private fun collectScalar(cls: KeyClass, text: String) {
        if (text[0] != '-' && !text[0].isDigit()) return
        val digits = text.count { it.isDigit() }
        val min = if (cls == KeyClass.PERSONAL) MIN_LENGTH_NUMBER else MIN_LENGTH
        if (digits >= min) add(listOf(text)) else if (cls != KeyClass.PERSONAL) addShort(listOf(text))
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

    /**
     * A secret that is too short or too common to replace as a word (`482`, `true`) is still masked
     * in the two places where a match is no false hit: bytes of it in a hex dump (from 3 characters
     * on) and URL user info (`scheme://user:SECRET@host`, `scheme://SECRET@host`).
     */
    private val shortSecrets = LinkedHashMap<String, Slot>()
    private var shortOrdered: List<ShortMasked>? = null

    /** The placeholder of a short secret, numbered at its first use, so a value that is never found does not take a number. */
    private class Slot(var placeholder: String? = null)

    private class ShortMasked(val value: String, val slot: Slot) {
        val hex: String? = if (value.length >= MIN_HEX_CHARS) value.toByteArray().joinToString(" ") { String.format(java.util.Locale.US, "%02X", it) } else null
        val hexRegex: Regex? = hex?.let { Regex("(?<![0-9A-Fa-f])" + Regex.escape(it) + "(?![0-9A-Fa-f])") }
        val hexMask: String = value.toByteArray().joinToString(" ") { "2A" }
        val userInfo = Regex("(://(?:[^/@\\s]*:)?)" + Regex.escape(value) + "(?=@)")
    }

    private fun addShort(forms: List<String>) {
        val first = forms[0]
        if (first.isEmpty() || first in IGNORED || PLACEHOLDER.matches(first)) return
        val slot = forms.firstNotNullOfOrNull { shortSecrets[it] } ?: Slot(forms.firstNotNullOfOrNull { placeholders[it] })
        forms.forEach { if (it.isNotEmpty() && it !in shortSecrets) shortSecrets[it] = slot }
        shortOrdered = null
    }

    private fun shortValues(): List<ShortMasked> = shortOrdered ?: shortSecrets.entries
        .map { (value, slot) -> ShortMasked(value, slot) }
        .also { shortOrdered = it }

    private fun placeholderOf(slot: Slot): String = slot.placeholder ?: "<$prefix-${++count}>".also { slot.placeholder = it }

    /** Longest first, so a value that contains another one is replaced whole. */
    private fun maskedValues(): List<Masked> = ordered ?: placeholders.entries
        .sortedByDescending { it.key.length }
        .map { (value, placeholder) -> Masked(value, placeholder, hexOf(value), hexMask(value)) }
        .also { ordered = it }

    private fun hexOf(value: String) = value.toByteArray().joinToString(" ") { String.format(java.util.Locale.US, "%02X", it) }

    private fun hexMask(value: String) = value.toByteArray().joinToString(" ") { "2A" }

    private companion object {
        const val WHOLE_TOKEN_BELOW = 8
        const val MIN_HEX_CHARS = 3
        const val MIN_LENGTH = 4
        /** `serial=0x1b` in a protocol dump is a counter, not an ID; real serials are long. */
        const val MIN_LENGTH_KEY_VALUE = 6
        const val MIN_LENGTH_NUMBER = 6
        /**
         * `"key": value` with a string value (escaped quotes allowed, group 3) or an unquoted one
         * (a number, `true`, `false` or `null`, group 4). Group 1 is the key and the colon, group 2
         * the key. The string part is an unrolled loop, so a long value cannot overflow the regex stack.
         */
        val JSON_FIELD = Regex("(\"(\\w+)\"\\s*:\\s*)(?:\"([^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+)\"|(true|false|null|-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)(?![\\w.]))")
        /**
         * A quoted text followed by a colon, with JSON escapes inside (`"\u0070wd":`). It is the gate in
         * front of [JsonLeaves], which unescapes keys, so it must see every key that the scanner sees. It
         * may also match a value that is followed by a colon, which only costs a scan.
         */
        val KEY_ONLY = Regex("\"([^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+)\"\\s*:")
        const val MASKED = "<masked>"
        const val MAX_KEYS = 10_000
        /** Words that are too common in a log to replace by value. */
        val COMMON_WORDS = setOf("true", "false", "null", "yes", "none")
        /** Keys of an address. A hardware address under one is masked in any spelling. */
        val ADDRESS_KEY = Regex("(?i)\\w*addr(ess)?")
        /** Six bytes of hex with colons, with dashes, or with nothing between them. */
        val HW_PLAIN = Regex("(?i)[0-9a-f]{12}|(?:[0-9a-f]{2}-){5}[0-9a-f]{2}|(?:[0-9a-f]{2}:){5}[0-9a-f]{2}")
        /** JSON keys whose value is personal or identifies one unit. Model and type keys are not here on purpose. */
        val PERSONAL_KEY = Regex(
            "(?i)\\w*uuid|vin|\\w*chassis\\w*|\\w*serial\\w*|sn|\\w*imei\\w*|\\w*(mobile|phone)(num|number)\\w*|" +
                "\\w*email\\w*|bluetoothaddr|\\w*macaddr\\w*|mac|\\w*ssid|\\w*password|\\w*passphrase|phonename|devicename|ownername|username|" +
                // Keys of the CarbitLink request bodies (docs/CarbitLink-Protocol.md): the head unit's ID, the Bluetooth
                // name, address and PIN, the FTP-style user name and password, and any token.
                "huid|\\w*pwd|bt(name|address|addr)|\\w*token(?!_?(?:type|ttl|lifetime)$|_?expir)\\w*",
        )
        /** Keys whose value is secret or names a person: masked at any length. */
        val SECRET_KEY = Regex(
            "(?i)\\w*ssid|\\w*password|\\w*passphrase|\\w*email\\w*|\\w*(mobile|phone)(num|number)\\w*|phonename|devicename|ownername|username|" +
                "\\w*pwd|btname|\\w*token(?!_?(?:type|ttl|lifetime)$|_?expir)\\w*",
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
