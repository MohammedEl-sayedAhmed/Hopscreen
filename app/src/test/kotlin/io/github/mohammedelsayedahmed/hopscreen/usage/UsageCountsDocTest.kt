package io.github.mohammedelsayedahmed.hopscreen.usage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * docs/usage-counts.md against the tables of the code (AgDR-0019, #173), in both directions: the same events in the
 * same order, the same fields of each event and of `systemProps` in the same order, the same rule for each field (the
 * values of a fixed list, the range of a number, or a pattern and its words), and the same patterns. So a value that
 * the code can send and the page does not list fails, and so does a value that the page lists and the code cannot
 * send. The test reads the file, so it runs with the module's tests (working directory `app/`).
 */
class UsageCountsDocTest {

    private val doc = File("../docs/usage-counts.md").readText()
    private val lines = doc.lines()

    /** A table row: the field in backticks, the Values cell, the Meaning cell. */
    private val row = Regex("^\\| `([A-Za-z0-9_]+)` \\| (.+?) \\| (.+) \\|$")
    private val eventHeading = Regex("^### `([a-z_]+)`$")
    private val patternLine = Regex("^- `([a-z_]+)`: `([^`]+)`")
    private val shapeCell = Regex("^pattern `([a-z_]+)`(?:, else (.+))?$")

    /** The lines under [heading], up to the next heading of any level. */
    private fun section(heading: String): List<String> {
        val start = lines.indexOf(heading)
        assertTrue("docs/usage-counts.md has no heading \"$heading\"", start >= 0)
        return lines.drop(start + 1).takeWhile { !it.startsWith("#") }
    }

    /** The fields of the table in [section], with their Values cell, in the order of the page. */
    private fun fields(section: List<String>): List<Pair<String, String>> =
        section.mapNotNull { line -> row.matchEntire(line)?.let { it.groupValues[1] to it.groupValues[2] } }

    /** Each pattern of the section "Patterns", by name. */
    private val patterns: Map<String, String> =
        section("## Patterns").mapNotNull { patternLine.find(it) }.associate { it.groupValues[1] to it.groupValues[2] }

    private fun ticks(values: List<String>, join: String) = values.joinToString(join) { "`$it`" }

    /**
     * The Values cell that the page must hold for [rule]. A pattern cell names the pattern as the page does
     * ([cell]), and the page's pattern of that name must be the rule's pattern.
     */
    private fun expected(where: String, rule: Rule, cell: String): String = when (rule) {
        is Rule.OneOf -> "one of " + ticks(rule.values, ", ")
        is Rule.Number -> "whole number from `${rule.min}` to `${rule.max}`"
        Rule.YesNo -> "`true` or `false`"
        is Rule.Shape -> {
            val name = shapeCell.matchEntire(cell)?.groupValues?.get(1)
            assertNotNull("$where: the page names no pattern in \"$cell\"", name)
            assertEquals("$where: the pattern `$name`", rule.pattern.pattern, patterns[name])
            "pattern `$name`" + if (rule.words.isEmpty()) "" else ", else " + ticks(rule.words, " or ")
        }
    }

    private fun assertSameTable(where: String, rules: Map<String, Rule>, onPage: List<Pair<String, String>>) {
        assertEquals("$where: the fields and their order", rules.keys.toList(), onPage.map { it.first })
        for ((field, cell) in onPage) {
            val rule = rules.getValue(field)
            assertEquals("$where.$field", expected("$where.$field", rule, cell), cell)
        }
    }

    @Test
    fun `the page has the events of the code in the same order`() {
        val onPage = lines.mapNotNull { eventHeading.matchEntire(it)?.groupValues?.get(1) }
        assertEquals(UsageTables.EVENTS.keys.toList(), onPage)
    }

    @Test
    fun `each event has the fields and values of the code, and no other`() {
        for ((event, rules) in UsageTables.EVENTS) {
            assertSameTable(event, rules, fields(section("### `$event`")))
        }
    }

    @Test
    fun `the fields of every event are those of the code`() {
        assertSameTable("systemProps", UsageTables.SYSTEM, fields(section("## Fields of every event")))
    }

    @Test
    fun `the page lists each pattern that a field uses and the parts that a value must not hold, and no other`() {
        val used = (UsageTables.EVENTS.values + UsageTables.SYSTEM).flatMap { it.values }.filterIsInstance<Rule.Shape>()
            .map { rule -> patterns.entries.single { it.value == rule.pattern.pattern }.key }.toSet()
        val refused = mapOf(
            "long_number" to UsagePatterns.LONG_NUMBER,
            "phone_number" to UsagePatterns.PHONE_NUMBER,
            "hex_id" to UsagePatterns.HEX_ID,
        )
        assertEquals(used + refused.keys, patterns.keys)
        for ((name, regex) in refused) assertEquals(name, regex.pattern, patterns[name])
    }

    @Test
    fun `the page states the limits of the code`() {
        for (fact in listOf(
            "At most ${UsageTables.MAX_CRASHES} `crash` events enter the queue in one ISO week (UTC).",
            "for at most ${UsageTables.MAX_CARS} cars.",
            "The phone keeps at most ${UsageCars.MAX_KEPT} cars in a month.",
            "One request holds at most ${UsageWire.BATCH} events. At most ${UsageTables.MAX_QUEUE} events wait on the phone",
            "`${UsageWire.URL}`",
            "job ${UsageJobs.JOB_ID}",
            "`${UsageTables.SDK_VERSION}`",
        )) {
            assertTrue("docs/usage-counts.md does not say: $fact", fact in doc)
        }
    }

    @Test
    fun `no value that the page says is never sent is a field of the code`() {
        val fieldNames = (UsageTables.EVENTS.values + UsageTables.SYSTEM).flatMap { it.keys }.toSet()
        val never = section("## Never sent").flatMap { line -> Regex("`([A-Za-z_]+)`").findAll(line).map { it.groupValues[1] } }
        assertTrue("the section \"Never sent\" names the car's IDs", "HUID" in never && "CarUUID" in never)
        for (name in never) assertFalse("$name is said to be never sent, but it is a field", name in fieldNames)
    }
}
