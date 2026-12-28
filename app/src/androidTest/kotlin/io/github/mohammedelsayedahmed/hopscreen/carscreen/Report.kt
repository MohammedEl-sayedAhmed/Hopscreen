package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.app.Instrumentation
import android.os.Bundle
import android.util.Log

/** Writes the result lines, each one at once, so that a crash or a hang still leaves the lines before it. */
internal class Report(private val program: Instrumentation) {
    var passed = 0
        private set
    var failed = 0
        private set

    fun say(line: String) {
        Log.i("CarScreenChecks", line)
        program.sendStatus(0, Bundle().apply { putString(Instrumentation.REPORT_KEY_STREAMRESULT, "$line\n") })
    }

    /** The line starts with PASS or FAIL, and `car_screen_result.py` counts these lines. */
    fun check(name: String, ok: Boolean, detail: Any = "") {
        if (ok) passed++ else failed++
        say("${if (ok) "PASS" else "FAIL"} $name${if ("$detail".isEmpty()) "" else ": $detail"}")
    }
}
