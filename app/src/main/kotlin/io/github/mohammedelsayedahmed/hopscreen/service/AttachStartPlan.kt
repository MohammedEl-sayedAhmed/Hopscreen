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

    /**
     * How long the attach screen stays over the lock screen after the start was made. The service goes to
     * the foreground in this time, and it gets the microphone type only while the app is on top.
     */
    const val HOLD_MS = 500L

    enum class Step {
        /** No cable start waits: it was made, or it is not needed any more. Close. */
        DONE,

        /** Android refused the start: show over the lock screen, turn the screen on, and try again. */
        SHOW_OVER_LOCK_SCREEN,

        /** Still refused over the lock screen: try again after [RETRY_MS]. */
        TRY_AGAIN,

        /** The start was made over the lock screen: stay for [HOLD_MS], so the service gets the microphone type. */
        HOLD,

        /**
         * Still refused after [GIVE_UP_MS], for example on a phone that ignores the request to show over the
         * lock screen: stay behind the lock screen, and look again after [RETRY_MS] whether the start still
         * waits. The start is made when this screen is in front after the unlock (#145). It must not close
         * before that: Android put this screen in front, and it can block Home when the app opens it.
         */
        WAIT_FOR_UNLOCK,

        /** Still refused on an unlocked phone: open Home and close, so no empty screen stays in front. */
        GIVE_UP,
    }

    /**
     * The next step. [cableStartKept] is true while a refused cable start waits, [overLockScreen] is true
     * once the screen asked to show over the lock screen, and [waitedMs] is the time since it asked.
     * [sinceMadeMs] is the time since the screen first saw that no cable start waits.
     */
    fun next(
        cableStartKept: Boolean,
        overLockScreen: Boolean,
        phoneLocked: Boolean,
        waitedMs: Long,
        sinceMadeMs: Long,
    ): Step = when {
        !cableStartKept && overLockScreen && sinceMadeMs < HOLD_MS -> Step.HOLD
        !cableStartKept -> Step.DONE
        !overLockScreen -> Step.SHOW_OVER_LOCK_SCREEN
        waitedMs < GIVE_UP_MS -> Step.TRY_AGAIN
        phoneLocked -> Step.WAIT_FOR_UNLOCK
        else -> Step.GIVE_UP
    }

    /**
     * True when the screen opens Home as it closes, as a plug-in did before this screen existed. After a
     * start over the lock screen it does not: the lock screen is still hidden then, and Home would show on
     * a locked phone.
     */
    fun opensHome(overLockScreen: Boolean, phoneLocked: Boolean): Boolean = !overLockScreen || !phoneLocked
}
