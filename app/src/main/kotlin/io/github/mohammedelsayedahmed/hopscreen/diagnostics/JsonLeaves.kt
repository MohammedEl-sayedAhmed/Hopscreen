package io.github.mohammedelsayedahmed.hopscreen.diagnostics

/** What kind of key a value sits under, which says how [LogMasker] treats the value. */
internal enum class KeyClass { SECRET, PIN, PERSONAL }

/**
 * Finds the values under sensitive keys in the JSON that a line holds, at any depth and of any type.
 *
 * Android's `org.json` is a stub in plain JVM unit tests, and a dependency for this is not worth it,
 * so this is a small scanner for JSON text. It reports the place of each value, not a parsed copy,
 * so a caller can replace the value inside the line and keep everything else as it was.
 *
 * An object that has a PIN key is a Bluetooth info object: its `name` and `address` values are reported too.
 *
 * A value under a sensitive key is reported whatever its type. For an object or an array, every
 * value inside is reported, with the class of the outer key. Text that is not valid JSON is
 * skipped; [LogMasker] has a regex fallback for it.
 */
internal object JsonLeaves {
    /** A string (with its quotes) or a number, `true`, `false` or `null`, at [start] until [end] of the line. */
    class Leaf(val start: Int, val end: Int, val isString: Boolean, val keyClass: KeyClass)

    private const val MAX_DEPTH = 64
    private const val MAX_LENGTH = 2_000_000
    private val BLUETOOTH_KEYS = setOf("name", "address", "addr")
    private val NUMBER = Regex("-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?")

    /** The leaves under sensitive keys in every top-level JSON object or array found in [text]. [classify] names a key's class, or null. */
    fun find(text: String, classify: (String) -> KeyClass?): List<Leaf> {
        if (text.length > MAX_LENGTH) return emptyList()
        val out = ArrayList<Leaf>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '{' || c == '[') {
                val found = ArrayList<Leaf>()
                val end = Scanner(text, classify, found).parseValue(i, null, 0)
                if (end > 0) {
                    out += found
                    i = end
                    continue
                }
            }
            i++
        }
        return out
    }

    /** The text of a JSON string without its quotes and escapes. */
    fun unescape(raw: String): String {
        if ('\\' !in raw) return raw
        val sb = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val c = raw[i++]
            if (c != '\\' || i >= raw.length) { sb.append(c); continue }
            when (val e = raw[i++]) {
                'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t')
                'b' -> sb.append('\b'); 'f' -> sb.append('\u000c')
                'u' -> if (i + 4 <= raw.length && raw.substring(i, i + 4).all { it.isLetterOrDigit() }) {
                    sb.append(raw.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: '?'); i += 4
                } else sb.append("\\u")
                else -> sb.append(e)
            }
        }
        return sb.toString()
    }

    private class Scanner(val s: String, val classify: (String) -> KeyClass?, val out: MutableList<Leaf>) {

        /** Parses the value at [at]; returns the index after it, or -1 when the text is not valid JSON. [sens] is the class when the value is under a sensitive key. */
        fun parseValue(at: Int, sens: KeyClass?, depth: Int): Int {
            if (depth > MAX_DEPTH) return -1
            val i = skipSpace(at)
            if (i >= s.length) return -1
            return when (s[i]) {
                '{' -> parseObject(i, sens, depth)
                '[' -> parseArray(i, sens, depth)
                '"' -> stringEnd(i).also { if (it > 0 && sens != null) out += Leaf(i, it, true, sens) }
                else -> scalarEnd(i).also { if (it > 0 && sens != null) out += Leaf(i, it, false, sens) }
            }
        }

        private fun parseObject(at: Int, sens: KeyClass?, depth: Int): Int {
            var i = skipSpace(at + 1)
            if (i < s.length && s[i] == '}') return i + 1
            // The Bluetooth info shape: an object with a PIN also holds the name and the address of the Bluetooth device.
            var hasPin = false
            val bluetooth = ArrayList<Int>()
            while (true) {
                if (i >= s.length || s[i] != '"') return -1
                val keyEnd = stringEnd(i)
                if (keyEnd < 0) return -1
                val key = unescape(s.substring(i + 1, keyEnd - 1))
                i = skipSpace(keyEnd)
                if (i >= s.length || s[i] != ':') return -1
                val own = classify(key)
                if (own == KeyClass.PIN) hasPin = true
                if (sens == null && own == null && key.lowercase() in BLUETOOTH_KEYS) bluetooth += i + 1
                i = parseValue(i + 1, sens ?: own, depth + 1)
                if (i < 0) return -1
                i = skipSpace(i)
                if (i >= s.length) return -1
                when (s[i]) {
                    ',' -> i = skipSpace(i + 1)
                    '}' -> {
                        if (hasPin) bluetooth.forEach { parseValue(it, KeyClass.SECRET, depth + 1) }
                        return i + 1
                    }
                    else -> return -1
                }
            }
        }

        private fun parseArray(at: Int, sens: KeyClass?, depth: Int): Int {
            var i = skipSpace(at + 1)
            if (i < s.length && s[i] == ']') return i + 1
            while (true) {
                i = parseValue(i, sens, depth + 1)
                if (i < 0) return -1
                i = skipSpace(i)
                if (i >= s.length) return -1
                when (s[i]) {
                    ',' -> i++
                    ']' -> return i + 1
                    else -> return -1
                }
            }
        }

        /** The index after the string that starts at [at] (a quote), or -1. */
        private fun stringEnd(at: Int): Int {
            var i = at + 1
            while (i < s.length) {
                when (s[i]) {
                    '\\' -> i += 2
                    '"' -> return i + 1
                    else -> i++
                }
            }
            return -1
        }

        private fun scalarEnd(at: Int): Int {
            for (word in listOf("true", "false", "null")) {
                if (s.startsWith(word, at)) return at + word.length
            }
            return NUMBER.matchAt(s, at)?.let { at + it.value.length } ?: -1
        }

        private fun skipSpace(from: Int): Int {
            var i = from
            while (i < s.length && s[i].isWhitespace()) i++
            return i
        }
    }
}
