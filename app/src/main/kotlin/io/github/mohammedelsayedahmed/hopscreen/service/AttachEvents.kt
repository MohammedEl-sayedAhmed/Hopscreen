package io.github.mohammedelsayedahmed.hopscreen.service

/**
 * Tells a new plug-in from an old one on the cable attach screen (#158).
 *
 * When Android kills the app and keeps the screen, it later builds the screen again with the intent of
 * the old plug-in. That plug-in is over, so it must start nothing. A new plug-in can be the reason why
 * Android builds the screen again. Android then gives the old intent to `onCreate`, and the new one to
 * `onNewIntent` just before `onResume`. A screen that finishes in `onCreate` never gets the new one
 * (`ActivityThread.performResumeActivity`). So a restored screen waits for `onResume` before it closes.
 */
internal class AttachEvents {
    private var oldEventOnly = false

    /** `onCreate`: true when the screen's intent is a new plug-in. [restored] is true for a screen that Android built again. */
    fun created(restored: Boolean): Boolean {
        oldEventOnly = restored
        return !restored
    }

    /** `onNewIntent`: always a new plug-in. */
    fun newIntent() {
        oldEventOnly = false
    }

    /** `onResume`: true when a restored screen got no new plug-in, so it has nothing to do and closes. */
    fun closesAtResume(): Boolean = oldEventOnly
}
