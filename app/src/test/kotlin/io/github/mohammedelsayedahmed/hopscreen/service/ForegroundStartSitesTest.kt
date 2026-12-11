package io.github.mohammedelsayedahmed.hopscreen.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every foreground service start in the app's code must go through [LinkServiceStarter]. Android 12
 * and later can refuse the start, and a direct `startForegroundService` call then crashes the app (#145).
 * The check reads the source, so a new direct call fails the unit tests.
 */
class ForegroundStartSitesTest {

    private val sources = listOf(File("src/main/kotlin"), File("src/debug/kotlin"), File("src/github/kotlin"), File("src/play/kotlin"))

    /** The files that may make the call, each with the reason. */
    private val allowed = mapOf(
        "io/github/mohammedelsayedahmed/hopscreen/service/LinkServiceStarter.kt" to "the one guarded call",
    )

    private fun kotlinFiles() = sources.filter { it.isDirectory }
        .flatMap { dir -> dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.map { dir to it } }

    @Test
    fun `no code outside the starter starts a foreground service`() {
        assertTrue("run from the app module: ${sources[0].absolutePath} is missing", sources[0].isDirectory)
        val direct = kotlinFiles().filter { (dir, file) -> file.relativeTo(dir).invariantSeparatorsPath !in allowed }.flatMap { (dir, file) ->
            val lines = file.readLines()
            ForegroundStartSites.calls(lines).map { "${file.relativeTo(dir)}:${it + 1}: ${lines[it].trim()}" }
        }
        assertTrue("Direct startForegroundService calls; use LinkServiceStarter.start:\n" + direct.joinToString("\n"), direct.isEmpty())
    }

    @Test
    fun `the starter still makes the call`() {
        // If the call moves, the allowed path above is stale and the check guards nothing.
        allowed.keys.forEach { path ->
            val file = File(sources[0], path)
            assertTrue("$path is missing", file.isFile)
            assertTrue("$path has no startForegroundService call", ForegroundStartSites.calls(file.readLines()).isNotEmpty())
        }
    }

    @Test
    fun `the scan finds every form of the call`() {
        val calls = listOf(
            "startForegroundService(serviceIntent)",
            "context.startForegroundService(intent)",
            "ContextCompat.startForegroundService(context, intent)",
            "launch = { app.startForegroundService(it) },",
            "this.startForegroundService (intent)",
        )
        calls.forEach { assertEquals(it, listOf(0), ForegroundStartSites.calls(listOf(it))) }
    }

    @Test
    fun `comments and other service calls pass`() {
        val fine = listOf(
            "// startForegroundService(intent) in a comment",
            " * startForegroundService(intent) in KDoc",
            "/* startForegroundService(intent) */",
            "val url = \"https://example.com\" // startForegroundService( after a URL",
            "context.startService(Intent(context, UsbLinkForegroundService::class.java).setAction(ACTION_STOP))",
            "startForeground(NOTIFICATION_ID, notification, types)",
            "// startForegroundService needs startForeground even when there turns out to be nothing to do.",
        )
        fine.forEach { assertEquals(it, emptyList<Int>(), ForegroundStartSites.calls(listOf(it))) }
    }
}

/** Finds `startForegroundService` calls in source lines. */
internal object ForegroundStartSites {
    private val call = Regex("""\bstartForegroundService\s*\(""")

    /** A `//` comment starts at the line start or after a space, so `https://` is not one. */
    private val comment = Regex("""(^|\s)//.*$""")

    /** Indexes of the lines in [lines] whose code, not a comment, makes the call. */
    fun calls(lines: List<String>): List<Int> = lines.indices.filter { i ->
        val code = comment.replace(lines[i], "").trim()
        !code.startsWith("*") && !code.startsWith("/*") && call.containsMatchIn(code)
    }
}
