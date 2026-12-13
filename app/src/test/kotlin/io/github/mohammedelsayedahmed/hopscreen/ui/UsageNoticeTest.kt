package io.github.mohammedelsayedahmed.hopscreen.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the first-start notice of the usage counts shows (#166, AgDR-0019), and where its privacy link goes. */
class UsageNoticeTest {

    @Test
    fun `the notice shows once, in a build that may send, before the user closed it`() {
        assertTrue(UsageNoticeRules.show(available = true, counts = null, sessionActive = false))
    }

    @Test
    fun `a build without a key that it may send with shows no notice`() {
        assertFalse(UsageNoticeRules.show(available = false, counts = null, sessionActive = false))
    }

    @Test
    fun `the notice never opens during a car session, and opens after it`() {
        assertFalse(UsageNoticeRules.show(available = true, counts = null, sessionActive = true))
        assertTrue(UsageNoticeRules.show(available = true, counts = null, sessionActive = false))
    }

    @Test
    fun `after OK or a choice in Settings the notice does not show again`() {
        assertFalse(UsageNoticeRules.show(available = true, counts = true, sessionActive = false))
        assertFalse(UsageNoticeRules.show(available = true, counts = false, sessionActive = false))
    }

    @Test
    fun `the privacy link opens the page in the app's language`() {
        assertEquals("https://mohammedel-sayedahmed.github.io/Hopscreen/privacy/", UsageNoticeRules.privacyUrl("en"))
        assertEquals("https://mohammedel-sayedahmed.github.io/Hopscreen/ar/privacy/", UsageNoticeRules.privacyUrl("ar"))
        assertEquals("https://mohammedel-sayedahmed.github.io/Hopscreen/privacy/", UsageNoticeRules.privacyUrl("de"))
    }
}
