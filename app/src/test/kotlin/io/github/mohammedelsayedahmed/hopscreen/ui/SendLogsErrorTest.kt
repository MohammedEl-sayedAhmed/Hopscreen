package io.github.mohammedelsayedahmed.hopscreen.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The "Send logs" link (#225): when the user leaves the screen while the logs are packed, the scope cancels the
 * export. That cancellation must not reach the user as a toast with the program text of the exception. A real
 * error shows one plain sentence from the strings, in the app's language, and the log line "export failed" stays.
 * The test reads the source, so a regression fails the unit tests with no emulator.
 */
class SendLogsErrorTest {
    private val homeScreen = File("src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/ui/HomeScreen.kt").readText()
    private val sendLogs = homeScreen.substringAfter("fun SendLogsLink(").substringBefore("/** A device with")

    private fun strings(folder: String): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml"))
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length).map { nodes.item(it) as Element }.associate { it.getAttribute("name") to it.textContent }
    }

    @Test
    fun cancelledExportIsNotShownAsError() {
        // The cancellation is rethrown before the log line and the toast, so a left screen shows nothing.
        val rethrow = sendLogs.indexOf("is kotlin.coroutines.cancellation.CancellationException) throw it")
        val logLine = sendLogs.indexOf("export failed: \$it")
        assertTrue("cancellation is rethrown", rethrow >= 0)
        assertTrue("the log line stays", logLine > rethrow)
        assertFalse("the program text of an error is not shown", sendLogs.contains("it.toString()"))
        assertTrue("the failure toast uses the plain sentence", sendLogs.contains("Toast.makeText(context, R.string.home_logs_failed, Toast.LENGTH_LONG)"))
    }

    @Test
    fun theFailureSentenceExistsInBothLanguages() {
        assertTrue("English", !strings("values")["home_logs_failed"].isNullOrBlank())
        assertTrue("Arabic", !strings("values-ar")["home_logs_failed"].isNullOrBlank())
    }
}
