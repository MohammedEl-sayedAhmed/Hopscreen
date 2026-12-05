package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

class LogRetentionTest {

    private fun f(name: String, size: Long, modified: Long) = LogFileInfo(name, size, modified)

    @Test
    fun `under the limit nothing goes`() {
        assertEquals(emptyList<String>(), LogRetention.toDelete(listOf(f("a", 10, 1), f("b", 10, 2)), keep = "b", maxTotal = 20))
    }

    @Test
    fun `the oldest files go first until the rest fit`() {
        val files = listOf(f("c", 10, 3), f("a", 10, 1), f("b", 10, 2), f("d", 10, 4))
        assertEquals(listOf("a", "b"), LogRetention.toDelete(files, keep = "d", maxTotal = 20))
    }

    @Test
    fun `the current file is never deleted, even when it is the oldest`() {
        val files = listOf(f("now", 30, 1), f("old", 10, 2))
        assertEquals(listOf("old"), LogRetention.toDelete(files, keep = "now", maxTotal = 20))
    }
}
