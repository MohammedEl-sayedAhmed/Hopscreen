package io.github.mohammedelsayedahmed.hopscreen

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The car's USB attach goes to [CableAttachActivity] alone (#158, AgDR-0022). That screen can show over
 * the lock screen, so it must have no content and leave no trace: no recents entry and its own task.
 * Two activities with the attach filter would make Android ask the driver which one to open. The test
 * reads the source manifest.
 */
class CableAttachManifestTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"
    private val attach = "android.hardware.usb.action.USB_ACCESSORY_ATTACHED"

    private val activities: List<Element> by lazy {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
            .parse(File("src/main/AndroidManifest.xml"))
        val nodes = doc.getElementsByTagName("activity")
        (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun Element.attr(name: String) = getAttributeNS(androidNs, name)

    private fun Element.handlesAttach(): Boolean {
        val actions = getElementsByTagName("action")
        return (0 until actions.length).any { (actions.item(it) as Element).attr("name") == attach }
    }

    @Test
    fun `only the attach screen gets the plug-in`() {
        assertEquals(listOf(".CableAttachActivity"), activities.filter { it.handlesAttach() }.map { it.attr("name") })
    }

    @Test
    fun `only the attach screen starts a cable session`() {
        // Android can restore Home with an old intent. When Home handled the plug-in, that started a session with no car.
        val kotlin = File("src/main/kotlin")
        val starts = kotlin.walkTopDown().filter { it.extension == "kt" }
            .filter { file -> file.readLines().any { "LinkServiceStarter.start(" in it && "Kind.CABLE" in it } }
            .map { it.name }.toList()
        assertEquals(listOf("CableAttachActivity.kt"), starts)
    }

    @Test
    fun `the attach screen names the car accessories`() {
        val screen = activities.single { it.attr("name") == ".CableAttachActivity" }
        val meta = screen.getElementsByTagName("meta-data").let { m -> (0 until m.length).map { m.item(it) as Element } }
        assertEquals(listOf("@xml/accessory_filter"), meta.filter { it.attr("name") == attach }.map { it.attr("resource") })
    }

    @Test
    fun `the attach screen leaves no trace`() {
        val screen = activities.single { it.attr("name") == ".CableAttachActivity" }
        assertEquals("true", screen.attr("excludeFromRecents"))
        assertEquals("", screen.attr("taskAffinity"))
        assertEquals(true, screen.hasAttributeNS(androidNs, "taskAffinity"))
        assertEquals("@style/Theme.Hopscreen.SeeThrough", screen.attr("theme"))
        // Shown over the lock screen only from code, after Android refuses a start, never for every plug-in.
        assertEquals(false, screen.hasAttributeNS(androidNs, "showWhenLocked"))
        assertEquals(false, screen.hasAttributeNS(androidNs, "turnScreenOn"))
    }
}
