package io.github.mohammedelsayedahmed.hopscreen.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PictureSizeMigrationTest {
    @Test
    fun `the forced-on downscale value becomes Auto`() {
        assertNull(AppSettings.migratedPictureSize(oldDownscale = true))
    }

    @Test
    fun `a switch the user turned off becomes 1080p`() {
        assertEquals("1080", AppSettings.migratedPictureSize(oldDownscale = false))
    }
}
