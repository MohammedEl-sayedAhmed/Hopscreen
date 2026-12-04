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
    private class Masked(val value: String, val placeholder: String, val hex: String, val hexMask: String)

    private val placeholders = LinkedHashMap<String, String>()
    private var ordered: List<Masked>? = null

    fun collect(line: String) {
        JSON_FIELD.findAll(line).forEach { if (PERSONAL_KEY.matches(it.groupValues[1])) add(it.groupValues[2]) }
        KEY_VALUE.findAll(line).forEach { add(it.groupValues[2]) }
        HW_ADDRESS.findAll(line).forEach { add(it.value) }
    }

    fun mask(line: String): String {
        if (placeholders.isEmpty()) return line
        var out = line
        for (m in maskedValues()) {
            if (m.value in out) out = out.replace(m.value, m.placeholder)
            if (m.hex in out) out = out.replace(m.hex, m.hexMask)
        }
        return out
    }

    /** How many different values are masked. */
    val size: Int get() = placeholders.size

    private fun add(value: String) {
        if (value.length < MIN_LENGTH || value in IGNORED || value in placeholders) return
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
