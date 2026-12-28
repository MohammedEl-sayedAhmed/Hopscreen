package io.github.mohammedelsayedahmed.hopscreen.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Every Latin run in an Arabic string is one bidi unit (AgDR-0016). A run is an English name, a
 * version, a hash or a placeholder. If it is not isolated, the bidi algorithm moves the punctuation
 * next to it (a full stop jumps to the front of the name, parentheses flip) or lets a name break
 * over two lines. The test reads the source, so a new Arabic string that breaks the rule fails the
 * unit tests with no emulator.
 */
class ArabicStringsBidiTest {
    private val fsi = BidiText.FSI
    private val pdi = BidiText.PDI
    private val nbsp = BidiText.NBSP
    private val rlm = '‏'

    /** Every `values-ar/strings.xml` of the app: main and the flavors. Tests run from the app module. */
    private val files: List<File> = File("src").listFiles().orEmpty()
        .map { File(it, "res/values-ar/strings.xml") }
        .filter { it.isFile }

    private data class Entry(val where: String, val text: String)

    private fun entries(): List<Entry> = files.flatMap { f ->
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f)
        val nodes = doc.getElementsByTagName("string").let { s -> (0 until s.length).map { s.item(it) as Element } } +
            doc.getElementsByTagName("item").let { s -> (0 until s.length).map { s.item(it) as Element } }
        // Android shows `\n` as a line break, so its n is not a Latin letter on the screen.
        nodes.map { Entry("${f.path}: ${it.getAttribute("name").ifEmpty { it.getAttribute("quantity") }}", it.textContent.replace("\\n", "\n")) }
    }

    // A word is Latin letters (accented and full-width ones too) and digits, or a text placeholder, joined by . - / inside.
    // A run is words joined by spaces. A number placeholder (%1$d) is masked first: digits do not need an isolate.
    private val token = """(?:%\d+\${'$'}s|[\p{IsLatin}0-9]+)"""
    private val word = """$token(?:[./\-]$token)*"""
    private val run = Regex("""$word(?:[ $nbsp]$word)*""")
    private val numberPlaceholder = Regex("""%\d+\${'$'}d""")

    /** Two isolates with only spaces or no-break spaces between them: one name split in two, which a right-to-left line shows in the wrong order. */
    private val splitName = Regex("""$pdi[ $nbsp]*$fsi""")

    /** An isolate with what it holds. */
    private val isolated = Regex("""$fsi[^$fsi$pdi]*$pdi""")

    private fun isLatin(c: Char) = Character.UnicodeScript.of(c.code) == Character.UnicodeScript.LATIN

    /** What is wrong with the Latin runs of [text]; empty when each run is one isolated unit. */
    private fun problems(text: String): List<String> {
        val masked = numberPlaceholder.replace(text) { "" }
        val out = mutableListOf<String>()
        for (m in run.findAll(masked)) {
            val r = m.value
            if (!r.any { isLatin(it) } && '%' !in r) continue // digits only
            val before = masked.getOrNull(m.range.first - 1)
            val after = masked.getOrNull(m.range.last + 1)
            if (before != fsi || after != pdi) out += "not isolated: \"$r\""
            if (' ' in r) out += "plain space inside \"$r\" (use a no-break space)"
        }
        for (m in splitName.findAll(text)) out += "two isolates joined by spaces at ${m.range.first} (one name must be one isolate)"
        // A safety net under the run check: any Latin letter that is left once the isolates are removed.
        val outside = isolated.replace(masked, "").filter { isLatin(it) }
        if (outside.isNotEmpty()) out += "Latin letters outside an isolate: \"$outside\""
        return out
    }

    @Test
    fun `the Arabic files exist and the check sees their strings`() {
        assertTrue("run from the app module", files.isNotEmpty())
        val paths = files.map { it.invariantSeparatorsPath }
        assertTrue("main strings are read: $paths", "src/main/res/values-ar/strings.xml" in paths)
        assertTrue("github strings are read: $paths", "src/github/res/values-ar/strings.xml" in paths)
        // The github file holds the update strings, so its strings reach the check.
        assertTrue("github entries are checked", entries().any { it.where.endsWith(": update_ready_text") })
        assertTrue("many strings are read", entries().size > 100)
    }

    @Test
    fun `every Latin run in an Arabic string is isolated and holds no plain space`() {
        val bad = entries().flatMap { e -> problems(e.text).map { "${e.where} -> $it" } }
        assertTrue("Latin runs that are not one bidi unit:\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun `the known multi-word button and app names never hold a plain space`() {
        val names = listOf("Android Auto", "Start head unit server", "Stop head unit server", "Mohammed Ammar")
        val bad = entries().flatMap { e -> names.filter { it in e.text }.map { "${e.where} -> \"$it\"" } }
        assertTrue("A multi-word name with plain spaces:\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun `isolates are paired, never nested, and no right-to-left mark replaces them`() {
        val bad = entries().mapNotNull { e ->
            var depth = 0
            var ok = true
            for (c in e.text) {
                if (c == fsi) { depth++; if (depth > 1) ok = false }
                if (c == pdi) { depth--; if (depth < 0) ok = false }
            }
            if (depth != 0) ok = false
            if (rlm in e.text) ok = false
            if (ok) null else e.where
        }
        assertEquals("Unpaired or nested isolates, or an RLM mark:\n" + bad.joinToString("\n"), emptyList<String>(), bad)
    }

    // The check itself: it must catch the faults of the issue and pass the fixed text.

    @Test
    fun `the check flags a plain button name with its full stop`() {
        assertTrue(problems("ثم ⋮ ← Start head unit server.").isNotEmpty())
    }

    @Test
    fun `the check flags an isolated name that still holds plain spaces`() {
        val p = problems("ثم ${fsi}Start head unit server$pdi.")
        assertTrue(p.joinToString(), p.any { "plain space" in it })
    }

    @Test
    fun `the check flags a bare placeholder and a bare version`() {
        assertTrue(problems("متصل بـ %1${'$'}s").isNotEmpty())
        assertTrue(problems("الإصدار 1.3.0-beta").isNotEmpty())
    }

    @Test
    fun `the check passes isolated names and ignores plain numbers`() {
        val name = "Start${nbsp}head${nbsp}unit${nbsp}server"
        assertEquals(emptyList<String>(), problems("ثم ⋮ ← $fsi$name$pdi."))
        assertEquals(emptyList<String>(), problems("اضغط 10 مرات، %1${'$'}d ضغطة"))
        assertEquals(emptyList<String>(), problems("الـ ${fsi}commit$pdi: $fsi%1${'$'}s$pdi"))
    }

    @Test
    fun `the check flags one name split into two isolates`() {
        // A right-to-left line shows this as "Auto Android".
        assertTrue(problems("شغّل ${fsi}Android$pdi ${fsi}Auto$pdi.").any { "two isolates" in it })
        assertTrue(problems("شغّل ${fsi}Android$pdi$nbsp${fsi}Auto$pdi.").any { "two isolates" in it })
        assertTrue(problems("شغّل ${fsi}Android$pdi${fsi}Auto$pdi.").any { "two isolates" in it })
        assertEquals(emptyList<String>(), problems("شغّل ${fsi}Android${nbsp}Auto$pdi."))
        // Two isolates with an Arabic word between them are two units, as they should be.
        assertEquals(emptyList<String>(), problems("${fsi}USB$pdi أو ${fsi}Wi-Fi$pdi"))
    }

    @Test
    fun `the check passes an isolated accented word and flags a bare one`() {
        val cafe = "Caf\u00E9"
        assertEquals(emptyList<String>(), problems("مقهى $fsi$cafe$pdi."))
        assertTrue(problems("مقهى $cafe.").isNotEmpty())
    }

    @Test
    fun `the check flags a full-width Latin word outside an isolate`() {
        val fullWidth = "\uFF21\uFF55\uFF54\uFF4F" // "Auto" in full-width letters
        assertTrue(problems("شغّل $fullWidth.").isNotEmpty())
        assertEquals(emptyList<String>(), problems("شغّل $fsi$fullWidth$pdi."))
    }
}
