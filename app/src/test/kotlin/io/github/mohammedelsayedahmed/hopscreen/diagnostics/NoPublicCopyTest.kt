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

    @Test
    fun `no code shares or copies a log file, the masked zip is the one way out`() {
        val kotlin = main.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        // The raw-file share functions and the button are gone.
        val gone = listOf("shareLatestIntent", "shareFileIntent", "shareLogIntent", "Export latest log", "export_latest_log")
        val found = kotlin.flatMap { f -> val t = f.readText(); gone.filter { it in t }.map { "${f.name}: $it" } }
        assertTrue("Raw log sharing found: $found", found.isEmpty())
        // The only share of a file: ACTION_SEND in DiagnosticLogger.kt, once, for the zip.
        val sends = kotlin.filter { "ACTION_SEND" in it.readText() }.map { it.name }
        assertTrue("ACTION_SEND outside the zip export: $sends", sends == listOf("DiagnosticLogger.kt"))
        val logger = kotlin.single { it.name == "DiagnosticLogger.kt" }.readText()
        assertTrue(Regex("ACTION_SEND").findAll(logger).count() == 1)
        assertTrue(Regex("""getUriForFile\([^)]*,\s*zip\)""").findAll(logger).count() == 1)
        assertTrue("getUriForFile" !in logger.replace(Regex("""getUriForFile\([^)]*,\s*zip\)"""), ""))
        // Other files that hand a file to another app: only the update APK.
        val others = kotlin.filter { it.name != "DiagnosticLogger.kt" && "getUriForFile" in it.readText() }.map { it.name }
        assertTrue("getUriForFile outside the logger: $others", others == listOf("UpdateChecker.kt"))
    }

    @Test
    fun `the file provider does not offer the log folder`() {
        val paths = File(main, "res/xml/file_paths.xml").readText()
        assertTrue(!Regex("""path="logs/?"""").containsMatchIn(paths))
        assertTrue(paths.contains("reports/"))
    }
}

