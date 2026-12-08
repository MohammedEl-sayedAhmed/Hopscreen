package io.github.mohammedelsayedahmed.hopscreen.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BidiTextTest {
    private val fsi = BidiText.FSI
    private val pdi = BidiText.PDI

    @Test
    fun `the build is one isolated unit with its parentheses inside`() {
        assertEquals("${fsi}v1.0.0 (abc1234)$pdi", BidiText.buildLabel("1.0.0", "abc1234"))
    }

    @Test
    fun `the byline keeps the build as one unit after the author`() {
        val madeBy = "من تطوير ${fsi}Mohammed${BidiText.NBSP}Ammar$pdi"
        val line = BidiText.byline(madeBy, "1.0.0", "abc1234")
        assertEquals("$madeBy · ${fsi}v1.0.0 (abc1234)$pdi", line)
        // The version, the space and both parentheses sit between one pair of marks, and no mark falls inside.
        val build = line.substringAfterLast(fsi).substringBefore(pdi)
        assertEquals("v1.0.0 (abc1234)", build)
        assertTrue("the line ends with the closing mark", line.endsWith(pdi))
    }

    @Test
    fun `a dirty or preview build stays inside the unit`() {
        assertEquals("${fsi}v1.3.1-preview.6 (9354356-dirty)$pdi", BidiText.buildLabel("1.3.1-preview.6", "9354356-dirty"))
    }

    @Test
    fun `isolate wraps any text once`() {
        assertEquals("${fsi}QDLink$pdi", BidiText.isolate("QDLink"))
    }
}
