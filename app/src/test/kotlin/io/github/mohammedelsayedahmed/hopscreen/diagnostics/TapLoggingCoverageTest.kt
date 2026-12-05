package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The "no gaps" check: every place in the app's code where the user can tap must log the tap.
 * It reads the source, so a new button that does not log fails the unit tests.
 *
 * A tap site passes when its line, or one of the next two lines, has `tracked(`, a call to
 * `ActivityLog.tap(` or `ActivityLog.dialog(`, a call to a button that takes a log name (the
 * compiler makes the name required), or the comment `// tap logged by <where>`.
 */
class TapLoggingCoverageTest {

    private val sources = listOf(File("src/main/kotlin"), File("src/debug/kotlin"))

    private fun kotlinFiles() = sources.filter { it.isDirectory }
        .flatMap { dir -> dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.map { dir to it } }

    @Test
    fun `every tap site logs the tap`() {
        assertTrue("run from the app module: ${sources[0].absolutePath} is missing", sources[0].isDirectory)
        val gaps = kotlinFiles().flatMap { (dir, file) ->
            val lines = file.readLines()
            TapSites.gaps(lines).map { "${file.relativeTo(dir)}:${it + 1}: ${lines[it].trim()}" }
        }
        assertTrue("Tap sites that do not log the tap:\n" + gaps.joinToString("\n"), gaps.isEmpty())
    }

    @Test
    fun `the scan finds every form of tap site`() {
        val unlogged = listOf(
            "Modifier.clickable { go() }",
            "Modifier.clickable(onClick = go)",
            "Modifier.combinedClickable(onClick = go, onLongClick = other)",
            "IconButton(onClick = onBack) {",
            "TextButton(onClick = { forget() }) {",
            "Switch(checked = on, onCheckedChange = { set(it) })",
            "BackHandler { back() }",
            "button.setOnClickListener { go() }",
            ".setPositiveButton(\"OK\") { _, _ -> go() }",
            "override fun onSupportNavigateUp(): Boolean {",
            "override fun onBackPressed() {",
        )
        unlogged.forEach { assertEquals(it, listOf(0), TapSites.gaps(listOf(it, "", ""))) }
    }

    @Test
    fun `logged tap sites and lookalikes pass`() {
        val fine = listOf(
            listOf("Modifier.clickable(onClick = tracked(\"home.x\", action = go))"),
            listOf("Modifier.clickable {", "    ActivityLog.tap(\"home.x\")", "    go()", "}"),
            listOf("PrimaryButton(text, \"home.x\", onClick = go)"),
            listOf("pref.setOnPreferenceClickListener { // tap logged by logTaps()"),
            listOf("// Modifier.clickable { go() } in a comment"),
            listOf(" * clickable rows in KDoc"),
            listOf("import androidx.compose.foundation.clickable"),
            listOf("val url = \"https://example.com\" // .clickable( after a URL"),
        )
        fine.forEach { assertEquals(it.joinToString(" / "), emptyList<Int>(), TapSites.gaps(it)) }
    }

    @Test
    fun `a screen or a log call that is not a tap does not count as logged`() {
        val lines = listOf("IconButton(onClick = onBack) {", "    ActivityLog.screen(\"x\")", "}")
        assertEquals(listOf(0), TapSites.gaps(lines))
    }

    @Test
    fun `every settings screen logs the taps on its rows`() {
        val screens = kotlinFiles().map { it.second }.filter { "PreferenceFragmentCompat()" in it.readText() }
        assertTrue("no settings screen found", screens.isNotEmpty())
        val call = Regex("""^\s*logTaps\(preferenceScreen\)""", RegexOption.MULTILINE)
        val missing = screens.filter { !call.containsMatchIn(it.readText()) }
        assertTrue("Settings screens without logTaps(preferenceScreen): $missing", missing.isEmpty())
    }
}

/** Finds tap sites in source lines that do not log the tap. */
internal object TapSites {
    private val tapSite = Regex(
        listOf(
            """\.clickable\b""", """\bcombinedClickable\b""", """\bonClick\s*=""", """\bIconButton\(""", """\bTextButton\(""",
            """\bonCheckedChange\s*=""", """\bonValueChange\s*=""", """\.toggleable\b""", """\.selectable\b""", """\bBackHandler\b""",
            """setOnClickListener""", """set(Positive|Negative|Neutral)Button\(""", """\.setItems\(""", """setOnCheckedChangeListener""",
            """setOnPreferenceClickListener""", """\bfun onSupportNavigateUp\(""", """\bfun onBackPressed\(""",
        ).joinToString("|"),
    )

    private val logged = Regex(
        """\btracked\(|\bActivityLog\.(tap|dialog)\(|// tap logged by |\b(PrimaryButton|SecondaryButton|DashLink|SettingsRow|NoticeCard)\(""",
    )

    /** A `//` comment starts at the line start or after a space, so `https://` is not one. */
    private val comment = Regex("""(^|\s)//.*$""")

    /** Indexes of the tap sites in [lines] with no logging call on their line or the next two. */
    fun gaps(lines: List<String>): List<Int> = lines.indices.filter { i ->
        val code = comment.replace(lines[i], "").trim()
        !code.startsWith("*") && !code.startsWith("/*") && !code.startsWith("import ") && tapSite.containsMatchIn(code) &&
            (i..minOf(i + 2, lines.lastIndex)).none { logged.containsMatchIn(lines[it]) }
    }
}
