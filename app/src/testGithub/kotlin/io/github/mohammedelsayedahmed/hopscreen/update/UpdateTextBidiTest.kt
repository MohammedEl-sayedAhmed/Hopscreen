package io.github.mohammedelsayedahmed.hopscreen.update

import io.github.mohammedelsayedahmed.hopscreen.ui.BidiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The update texts, built for Arabic as the app builds them: the real Arabic string, filled with the text of
 * [shownVersion] or [failureReason]. The string isolates its placeholder, so the text must carry no bidi marks of its own (AgDR-0016).
 * Tests run from the app module.
 */
class UpdateTextBidiTest {
    private val fsi = BidiText.FSI
    private val pdi = BidiText.PDI

    /** The right-to-left mark and the embedding marks (LRE, RLE, PDF) that `BidiFormatter.unicodeWrap` adds. */
    private val forbidden = mapOf('‏' to "RLM", '‪' to "LRE", '‫' to "RLE", '‬' to "PDF")

    private val arabic = File("src/github/res/values-ar/strings.xml")

    /** The Arabic string [name] of the github flavor, with its entities read (`&#8296;` is FSI). */
    private fun arabicString(name: String): String {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(arabic)
        val nodes = doc.getElementsByTagName("string")
        val match = (0 until nodes.length).map { nodes.item(it) as Element }.single { it.getAttribute("name") == name }
        return match.textContent
    }

    /** What the app shows for [name] with [arg] in its placeholder, as `Context.getString` formats it. */
    private fun built(name: String, arg: String) = String.format(arabicString(name), arg)

    /** What is wrong with [text]: a forbidden mark, or [inner] that does not sit inside exactly one isolate. */
    private fun problems(text: String, inner: String): List<String> {
        val out = mutableListOf<String>()
        forbidden.forEach { (c, label) -> if (c in text) out += "holds $label" }
        val at = text.indexOf(inner)
        if (at < 0 || text.indexOf(inner, at + 1) >= 0) return out + "\"$inner\" is not in the text once"
        // Exactly one isolate is open where the text starts, and the next isolate mark after it closes that one.
        val depth = text.substring(0, at).sumOf { c -> if (c == fsi) 1 else if (c == pdi) -1 else 0 }
        val nextMark = text.substring(at + inner.length).firstOrNull { it == fsi || it == pdi }
        if (depth != 1 || nextMark != pdi) out += "\"$inner\" is not inside exactly one isolate"
        return out
    }

    private val version = shownVersion("1.0.1-preview.15")

    @Test
    fun `the version is plain text with its v`() {
        assertEquals("v1.0.1-preview.15", version)
    }

    @Test
    fun `the update titles hold the version in one isolate and no other mark`() {
        for (name in listOf("update_title", "update_preview_title")) {
            val text = built(name, version)
            assertEquals("$name: $text", emptyList<String>(), problems(text, version))
        }
    }

    @Test
    fun `the ready texts hold the version in one isolate and no other mark`() {
        for (name in listOf("update_ready_text", "update_ready_preview_text")) {
            val text = built(name, version)
            assertEquals("$name: $text", emptyList<String>(), problems(text, version))
        }
    }

    @Test
    fun `the check failed text holds the reason in one isolate and no other mark`() {
        // A made-up failure in the shape of the real one: getReleases throws "HTTP <code>".
        val reason = failureReason(IllegalStateException("HTTP 404"))!!
        assertEquals("HTTP 404", reason)
        val text = built("update_check_failed", reason)
        assertEquals(text, emptyList<String>(), problems(text, reason))
    }

    @Test
    fun `a failure with no message has no reason`() {
        assertNull(failureReason(null))
        assertNull(failureReason(java.io.IOException()))
        assertNull(failureReason(IllegalStateException("  ")))
    }

    @Test
    fun `the check flags the text that BidiFormatter used to add`() {
        // unicodeWrap in an Arabic locale: LRE, the text, PDF, then an RLM.
        val wrapped = "‪$version‬‏"
        val p = problems(built("update_title", wrapped), version)
        assertTrue(p.joinToString(), p.containsAll(listOf("holds RLM", "holds LRE", "holds PDF")))
        // A version outside an isolate, and one in two isolates, are flagged too.
        assertTrue(problems("تحديث: $version", version).isNotEmpty())
        assertTrue(problems("$fsi$fsi$version$pdi$pdi", version).isNotEmpty())
    }

    @Test
    fun `the update code calls no BidiFormatter`() {
        val source = File("src/github/kotlin/io/github/mohammedelsayedahmed/hopscreen/update/UpdateChecker.kt")
        assertTrue("run from the app module", source.isFile)
        assertTrue("UpdateChecker.kt uses BidiFormatter", "BidiFormatter" !in source.readText())
    }
}
