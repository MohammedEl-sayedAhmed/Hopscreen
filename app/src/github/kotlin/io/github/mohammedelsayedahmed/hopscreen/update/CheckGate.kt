package io.github.mohammedelsayedahmed.hopscreen.update

import java.util.concurrent.locks.ReentrantLock

/**
 * Lets one update check run at a time in this process: the daily job, the app-start check and "Check now" all go
 * through it. It also keeps two checks from writing the release list cache and its ETag together.
 *
 * A background check does not queue: if a check runs, it skips ([runIfFree]), because the running check does the same work.
 * A request that must not be dropped waits for its turn ([runWhenFree]).
 */
internal class CheckGate {
    private val lock = ReentrantLock()

    /** Runs [block] if no check runs. Returns false, without running [block], if one does. */
    fun runIfFree(block: () -> Unit): Boolean {
        if (!lock.tryLock()) return false
        try {
            block()
        } finally {
            lock.unlock()
        }
        return true
    }

    /** Waits until no check runs, then runs [block]. Never skips. */
    fun <T> runWhenFree(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }
}
