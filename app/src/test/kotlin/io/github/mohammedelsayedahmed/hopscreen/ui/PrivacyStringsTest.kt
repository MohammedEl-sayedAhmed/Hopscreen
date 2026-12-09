package io.github.mohammedelsayedahmed.hopscreen.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The texts for the "Send location to the car" setting (#3): the Settings row and the setup note exist
 * in both languages, and each setup note says that the car gets the location only if the owner turns it on.
 * The test reads the source, so a missing or renamed string fails with no emulator.
 */
class PrivacyStringsTest {
    private fun strings(folder: String): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml"))
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length).map { nodes.item(it) as Element }.associate { it.getAttribute("name") to it.textContent }
    }

    private val en = strings("values")
    private val ar = strings("values-ar")
    private val keys = listOf("settings_group_privacy", "settings_send_location", "settings_send_location_body", "setup_perm_body")

    @Test
    fun `the privacy strings exist in both languages and are not empty`() {
        for (key in keys) {
            assertTrue("English $key", !en[key].isNullOrBlank())
            assertTrue("Arabic $key", !ar[key].isNullOrBlank())
        }
    }

    @Test
    fun `the Settings row and group are named as the owner approved`() {
        assertEquals("Privacy", en["settings_group_privacy"])
        assertEquals("Send location to the car", en["settings_send_location"])
        assertEquals("الخصوصية", ar["settings_group_privacy"])
        assertEquals("إرسال الموقع إلى السيارة", ar["settings_send_location"])
    }

    @Test
    fun `the summary and the setup note say what is sent`() {
        for (text in listOf(en["settings_send_location_body"]!!, en["setup_perm_body"]!!)) {
            assertTrue(text, "position, speed, altitude and heading, and the time of the reading" in text)
        }
        for (text in listOf(ar["settings_send_location_body"]!!, ar["setup_perm_body"]!!)) {
            assertTrue(text, "موقعك وسرعتك وارتفاعك واتجاهك ووقت القراءة" in text)
        }
        assertTrue("If you turn it on in Settings" in en["setup_perm_body"]!!)
    }
}
