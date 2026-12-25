package io.github.mohammedelsayedahmed.hopscreen.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachEventsTest {

    @Test
    fun aNewScreenStartsTheSessionOfItsPlugIn() {
        val events = AttachEvents()
        assertTrue(events.created(restored = false))
        assertFalse(events.closesAtResume())
    }

    @Test
    fun aRestoredScreenWithOnlyTheOldPlugInStartsNothingAndCloses() {
        // Android killed the app and built its screen again. The old code started a car session for the old event.
        val events = AttachEvents()
        assertFalse(events.created(restored = true))
        assertTrue(events.closesAtResume())
    }

    @Test
    fun aNewPlugInThatReachesARestoredScreenStartsTheSession() {
        // Android calls onCreate with the old intent, then onNewIntent with the new one, then onResume.
        val events = AttachEvents()
        assertFalse(events.created(restored = true))
        events.newIntent()
        assertFalse("the screen must not close under the new plug-in", events.closesAtResume())
    }
}
