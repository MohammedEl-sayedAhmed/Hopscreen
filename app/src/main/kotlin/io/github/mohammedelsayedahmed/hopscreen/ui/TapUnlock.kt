package io.github.mohammedelsayedahmed.hopscreen.ui

/**
 * Counts taps on one spot, such as the version in About. [needed] taps in a row open the hidden
 * screen. A pause longer than [maxGapMs] between two taps starts the count again.
 */
class TapUnlock(private val needed: Int = 7, private val maxGapMs: Long = 2_000) {
    private var count = 0
    private var lastMs = 0L

    /** Counts a tap at [nowMs] and returns how many more are needed. 0 means this tap opened it. */
    fun tap(nowMs: Long): Int {
        count = if (count > 0 && nowMs - lastMs > maxGapMs) 1 else count + 1
        lastMs = nowMs
        if (count < needed) return needed - count
        count = 0
        return 0
    }

    companion object {
        /** From this many taps left, the screen says how many more it needs. The first taps stay silent. */
        const val HINT_FROM = 3
    }
}
