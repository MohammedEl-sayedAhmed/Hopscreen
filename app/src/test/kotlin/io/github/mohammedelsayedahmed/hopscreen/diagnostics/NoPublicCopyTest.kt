package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import org.junit.Assert.assertEquals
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

    /** The source folders of the app: main, debug, and the two flavors, when they exist. */
    private val roots = listOf(main, File("src/debug"), File("src/github"), File("src/play")).filter { it.isDirectory }
    private fun sources(vararg extensions: String) =
        roots.flatMap { r -> r.walkTopDown().filter { it.isFile && it.extension in extensions }.toList() }

    private val forbidden = listOf(
        "MediaStore", "saveToDownloads", "autoSaveCrashLog", "getExternalStoragePublicDirectory", "DIRECTORY_DOWNLOADS",
        "WRITE_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE", "READ_EXTERNAL_STORAGE", "setDestinationInExternalPublicDir",
        "Save log to Downloads",
        // The Storage Access Framework: a file the user picks anywhere, or a stream into one.
        "ACTION_CREATE_DOCUMENT", "ACTION_OPEN_DOCUMENT", "DocumentsContract", "openOutputStream", "ACTION_OPEN_DOCUMENT_TREE",
    )

    @Test
    fun `no code, manifest or resource writes to a public folder`() {
        assertTrue("run from the app module: ${main.absolutePath} is missing", main.isDirectory)
        val hits = sources("kt", "java", "xml").flatMap { f ->
            val text = f.readText()
            forbidden.filter { it in text }.map { "${f.path}: $it" }
        }
        assertTrue("Public-folder code found:\n" + hits.joinToString("\n"), hits.isEmpty())
    }

    @Test
    fun `the crash-log setting is gone from every screen`() {
        // Only the list of removed keys in AppSettings names it, so the stored value is dropped once.
        val named = sources("kt", "java", "xml").filter { "auto_save_crash_log" in it.readText() }.map { it.name }
        assertEquals(listOf("AppSettings.kt"), named)
    }

    @Test
    fun `no code shares or copies a log file, the masked zip is the one way out`() {
        val kotlin = sources("kt", "java")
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

    /** The entries of a file-paths file as (element, name, path), and the number of path elements in it. */
    private fun providerEntries(file: File): Pair<Set<List<String>>, Int> {
        val paths = file.readText()
        val entries = Regex("""<([\w-]+)\s+name="([^"]*)"\s+path="([^"]*)"\s*/>""").findAll(paths).map { it.groupValues.drop(1) }.toSet()
        val elements = Regex("""<(external-files-path|cache-path|files-path|external-path|external-cache-path|root-path)\b""").findAll(paths).count()
        return entries to elements
    }

    @Test
    fun `the file provider offers exactly the zip folder, and in the GitHub flavor also the update folder`() {
        // Any other entry, even a wider one such as path=".", would expose the logs. The GitHub file replaces the one of main.
        val reports = listOf("cache-path", "reports", "reports/")
        val updates = listOf("external-files-path", "updates", "updates/")
        val (shared, sharedCount) = providerEntries(File(main, "res/xml/file_paths.xml"))
        assertEquals(setOf(reports), shared)
        assertEquals("every element of the file is one of those entries", 1, sharedCount)
        val (github, githubCount) = providerEntries(File("src/github/res/xml/file_paths.xml"))
        assertEquals(setOf(updates, reports), github)
        assertEquals("every element of the file is one of those entries", 2, githubCount)
        assertTrue("the Play flavor keeps the file of main", !File("src/play/res/xml/file_paths.xml").exists())
    }
}
