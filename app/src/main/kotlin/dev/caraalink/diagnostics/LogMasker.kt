package dev.caraalink.diagnostics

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
 */
class LogMasker {
    private class Masked(val value: String, val placeholder: String, val hex: String, val hexMask: String) {
        // Whole tokens only, so a short value cannot cut into a longer ID or a number.
        val text = Regex("(?<![A-Za-z0-9])" + Regex.escape(value) + "(?![A-Za-z0-9])")
        val hexRegex = Regex("(?<![0-9A-Fa-f])" + Regex.escape(hex) + "(?![0-9A-Fa-f])")
    }

    private val placeholders = LinkedHashMap<String, String>()
    private var ordered: List<Masked>? = null

    fun collect(line: String) {
        JSON_FIELD.findAll(line).forEach { if (PERSONAL_KEY.matches(it.groupValues[1])) add(it.groupValues[2], MIN_LENGTH) }
        KEY_VALUE.findAll(line).forEach { add(it.groupValues[2], MIN_LENGTH_KEY_VALUE) }
        HW_ADDRESS.findAll(line).forEach { add(it.value, MIN_LENGTH) }
    }

    fun mask(line: String): String {
        if (placeholders.isEmpty()) return line
        var out = line
        for (m in maskedValues()) {
            if (m.value in out) out = m.text.replace(out, Regex.escapeReplacement(m.placeholder))
            if (m.hex in out) out = m.hexRegex.replace(out, m.hexMask)
        }
        return out
    }

    /** How many different values are masked. */
    val size: Int get() = placeholders.size

    private fun add(value: String, minLength: Int) {
        if (value.length < minLength || value in IGNORED || value in placeholders) return
        // A placeholder such as `<unknown ssid>`, or a short number that also shows up in times and counters.
        if (value.startsWith("<") || (value.all { it.isDigit() } && value.length < MIN_LENGTH_NUMBER)) return
        placeholders[value] = "<id-${placeholders.size + 1}>"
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
        const val MIN_LENGTH = 4
        /** `serial=0x1b` in a protocol dump is a counter, not an ID; real serials are long. */
        const val MIN_LENGTH_KEY_VALUE = 6
        const val MIN_LENGTH_NUMBER = 6
        val JSON_FIELD = Regex("\"(\\w+)\"\\s*:\\s*\"([^\"]+)\"")
        /** JSON keys whose value is personal or identifies one unit. Model and type keys are not here on purpose. */
        val PERSONAL_KEY = Regex(
            "(?i)\\w*uuid|vin|\\w*chassis\\w*|\\w*serial\\w*|sn|\\w*imei\\w*|\\w*(mobile|phone)(num|number)\\w*|" +
                "\\w*email\\w*|bluetoothaddr|\\w*macaddr\\w*|mac|\\w*ssid|\\w*password|\\w*passphrase|phonename|devicename|ownername|username",
        )
        val KEY_VALUE = Regex("(?i)\\b(serial|vin|ssid|bssid|passphrase|password)=['\"]?([^\\s,'\")}\\]]+)")
        val HW_ADDRESS = Regex("\\b[0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5}\\b")
        // Android's placeholder addresses carry nothing personal.
        val IGNORED = setOf("00:00:00:00:00:00", "02:00:00:00:00:00", "null", "unknown")
    }
}
