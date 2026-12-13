package io.github.mohammedelsayedahmed.hopscreen.usage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsageKeyTest {

    private val key = UsageSamples.APP_KEY
    private val testKey = UsageSamples.TEST_APP_KEY

    @Test
    fun `a release build sends with the key of its flavor`() {
        assertEquals(key, UsageKey.sendKey(debug = false, key = key, testKey = ""))
        assertEquals(key, UsageKey.sendKey(debug = false, key = key, testKey = testKey))
    }

    @Test
    fun `a build without a key sends nothing`() {
        assertNull(UsageKey.sendKey(debug = false, key = "", testKey = ""))
        assertNull(UsageKey.sendKey(debug = false, key = "", testKey = testKey))
    }

    @Test
    fun `a debug build sends only with the test key`() {
        assertNull(UsageKey.sendKey(debug = true, key = key, testKey = ""))
        assertEquals(testKey, UsageKey.sendKey(debug = true, key = key, testKey = testKey))
        assertEquals(testKey, UsageKey.sendKey(debug = true, key = "", testKey = testKey))
    }

    @Test
    fun `only an EU key turns the counts on`() {
        for (bad in listOf("A-US-1234", "A-SH-1234", "A-EU-", "a-eu-1234", "A-EU-12_34", "A-EU-" + "1".repeat(65), "key")) {
            assertNull(bad, UsageKey.sendKey(debug = false, key = bad, testKey = ""))
        }
        assertEquals("A-EU-" + "x".repeat(64), UsageKey.sendKey(debug = false, key = "A-EU-" + "x".repeat(64), testKey = ""))
        assertEquals(key, UsageKey.sendKey(debug = false, key = " $key\n", testKey = ""))
    }
}
