package dev.caraalink.diagnostics

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The "no gaps" check: every place in the app's code where the user can tap must log the tap.
 * It reads the source, so a new button that does not log fails the unit tests.
 *
 * A tap site passes when its line, or one of the next two lines, has `tracked(`, a call to
 * `ActivityLog.`, a call to a button that takes a log name (the compiler makes the name required),
 * or the comment `// tap logged by <where>`.
 */
class TapLoggingCoverageTest {

    private val source = File("src/main/kotlin")

    private val tapSite = Regex(
        listOf(
            """\.clickable\(""", """\bonClick\s*=""", """\bIconButton\(""", """\bTextButton\(""", """\bonCheckedChange\s*=""",
            """\bonValueChange\s*=""", """\.toggleable\(""", """\.selectable\(""", """\bBackHandler\(""", """setOnClickListener""",
            """set(Positive|Negative|Neutral)Button\(""", """\.setItems\(""", """setOnCheckedChangeListener""", """setOnPreferenceClickListener""",
        ).joinToString("|"),
    )

    private val logged = Regex(
        """\btracked\(|\bActivityLog\.|// tap logged by |\b(PrimaryButton|SecondaryButton|DashLink|SettingsRow|NoticeCard)\(""",
    )

    private fun kotlinFiles() = source.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test
    fun `every tap site logs the tap`() {
        assertTrue("run from the app module: ${source.absolutePath} is missing", source.isDirectory)
        val gaps = kotlinFiles().flatMap { file ->
            val lines = file.readLines()
            lines.indices.filter { i ->
                val code = lines[i].substringBefore("//").trim()
                !code.startsWith("*") && tapSite.containsMatchIn(code) &&
                    (i..minOf(i + 2, lines.lastIndex)).none { logged.containsMatchIn(lines[it]) }
            }.map { "${file.relativeTo(source)}:${it + 1}: ${lines[it].trim()}" }
        }
        assertTrue("Tap sites that do not log the tap:\n" + gaps.joinToString("\n"), gaps.isEmpty())
    }

    @Test
    fun `every settings screen logs the taps on its rows`() {
        val screens = kotlinFiles().filter { "PreferenceFragmentCompat()" in it.readText() }
        assertTrue("no settings screen found", screens.isNotEmpty())
        val missing = screens.filter { "logTaps(preferenceScreen)" !in it.readText() }
        assertTrue("Settings screens without logTaps(preferenceScreen): $missing", missing.isEmpty())
    }
}
