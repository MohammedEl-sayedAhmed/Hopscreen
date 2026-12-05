package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Logs stay in the app's own storage. "Send logs" is the one way out, so no code path may write a
 * log to a public folder (Downloads) or ask for the permission that would allow it. It reads the
 * source, so a new copy to a public folder fails the unit tests.
 */
class NoPublicCopyTest {

    private val main = File("src/main")

    private val forbidden = listOf(
        "MediaStore", "saveToDownloads", "autoSaveCrashLog", "getExternalStoragePublicDirectory", "DIRECTORY_DOWNLOADS",
        "WRITE_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE", "READ_EXTERNAL_STORAGE", "setDestinationInExternalPublicDir",
        "Save log to Downloads",
    )

    @Test
    fun `no code, manifest or resource writes to a public folder`() {
        assertTrue("run from the app module: ${main.absolutePath} is missing", main.isDirectory)
        val hits = main.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "xml") }.flatMap { f ->
            val text = f.readText()
            forbidden.filter { it in text }.map { "${f.relativeTo(main)}: $it" }
        }.toList()
        assertTrue("Public-folder code found:\n" + hits.joinToString("\n"), hits.isEmpty())
    }

    @Test
    fun `the crash-log setting is gone from the preference screen`() {
        val xml = File(main, "res/xml/root_preferences.xml").readText()
        assertTrue(!xml.contains("auto_save_crash_log"))
    }
}
