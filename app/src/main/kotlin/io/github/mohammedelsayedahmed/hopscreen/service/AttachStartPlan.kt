package io.github.mohammedelsayedahmed.hopscreen.service

/**
 * What the cable attach screen does after each try of the car service start (#158).
 *
 * Behind the lock screen, Android 12 and later can refuse the start that the plug-in asks for (#145).
 * Android takes a foreground service start from an app whose screen is really in front. An activity
 * behind the lock screen is not: its process is "top sleeping". An activity that shows over the lock
 * screen hides the lock screen, so its process is "top" (AgDR-0022 names the platform rules).
 * So the attach screen asks to show over the lock screen only after a refusal, and tries again while it
 * shows. A plug-in that Android takes at once shows nothing new.
 */
internal object AttachStartPlan {
    /** How long the attach screen waits over the lock screen for Android to take the start. */
    const val GIVE_UP_MS = 3_000L

    /** The time between two tries while the attach screen waits. */
    const val RETRY_MS = 500L

    enum class Step {
        /** No cable start waits: it was made, or it is not needed any more. Open Home and close. */
        DONE,

        /** Android refused the start: show over the lock screen, turn the screen on, and try again. */
        SHOW_OVER_LOCK_SCREEN,

        /** Still refused over the lock screen: try again after [RETRY_MS]. */
        TRY_AGAIN,

        /** Still refused after [GIVE_UP_MS]: open Home and close. The kept start waits for the unlock (#145). */
        GIVE_UP,
    }

    /**
     * The next step. [cableStartKept] is true while a refused cable start waits, [overLockScreen] is true
     * once the screen asked to show over the lock screen, and [waitedMs] is the time since it asked.
     */
    fun next(cableStartKept: Boolean, overLockScreen: Boolean, waitedMs: Long): Step = when {
        !cableStartKept -> Step.DONE
        !overLockScreen -> Step.SHOW_OVER_LOCK_SCREEN
        waitedMs < GIVE_UP_MS -> Step.TRY_AGAIN
        else -> Step.GIVE_UP
    }
}
