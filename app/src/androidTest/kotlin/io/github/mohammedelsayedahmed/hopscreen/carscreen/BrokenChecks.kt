package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** For one run only: each section breaks in its own way, and the run must fail. */
internal val brokenChecks = listOf(
    Section("fail") {
        check("a check that passes", true)
        check("a check that fails", false, "on purpose")
    },
    Section("crash") {
        check("a check that passes", true)
        Handler(Looper.getMainLooper()).post { error("a crash on purpose") }
        SystemClock.sleep(20_000)
    },
    Section("hang") {
        check("a check that passes", true)
        program.runOnMainSync { while (true) SystemClock.sleep(1000) }
    },
    Section("quit") {
        check("a check that passes", true)
        program.finish(0, Bundle())
        SystemClock.sleep(20_000)
    },
)
