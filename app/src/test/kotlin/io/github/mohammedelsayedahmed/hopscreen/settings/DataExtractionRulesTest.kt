package io.github.mohammedelsayedahmed.hopscreen.settings

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * No setting moves to a new phone (#114, AgDR-0017): the manifest names the rules file, and the rules exclude
 * every domain from the cloud backup and from the phone-to-phone transfer. So when "Send location to the car" is
 * on in the old phone, it does not move to the new one. The test reads the source files.
 */
class DataExtractionRulesTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"
    private val domains = setOf(
        "root", "file", "database", "sharedpref", "external",
        "device_root", "device_file", "device_database", "device_sharedpref",
    )

    private fun parse(path: String) = DocumentBuilderFactory.newInstance()
        .apply { isNamespaceAware = true }.newDocumentBuilder().parse(File(path)).documentElement

    @Test
    fun `the manifest turns off backup and names the rules`() {
        val app = parse("src/main/AndroidManifest.xml").getElementsByTagName("application").item(0) as Element
        assertEquals("false", app.getAttributeNS(androidNs, "allowBackup"))
        assertEquals("@xml/data_extraction_rules", app.getAttributeNS(androidNs, "dataExtractionRules"))
        // Android 10 and 11 read only the older attributes.
        assertEquals("false", app.getAttributeNS(androidNs, "fullBackupContent"))
    }

    @Test
    fun `every domain is excluded from the backup and the transfer`() {
        val rules = parse("src/main/res/xml/data_extraction_rules.xml")
        assertEquals(0, rules.getElementsByTagName("include").length)
        for (section in listOf("cloud-backup", "device-transfer")) {
            val nodes = (rules.getElementsByTagName(section).item(0) as Element).getElementsByTagName("exclude")
            val excluded = (0 until nodes.length).map { nodes.item(it) as Element }
                .filter { it.getAttribute("path") == "." }.map { it.getAttribute("domain") }.toSet()
            assertEquals(section, domains, excluded)
        }
    }
}
