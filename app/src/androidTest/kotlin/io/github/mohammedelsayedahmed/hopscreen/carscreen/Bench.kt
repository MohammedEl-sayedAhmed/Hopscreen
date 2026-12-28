package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.app.Instrumentation
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock

/** What a section works with: the phone, the car screens that it opens, the pictures and the report. */
internal class Bench(val program: Instrumentation, private val report: Report) {
    val app: Context = program.targetContext.applicationContext
    val phone = Phone(program, app)
    val pictures = Pictures(app)

    /** The car's side reads its pictures on this thread. */
    val carThread = Handler(HandlerThread("car").also { it.start() }.looper)
    private val rigs = mutableListOf<CarRig>()

    fun say(line: String) = report.say(line)
    fun check(name: String, ok: Boolean, detail: Any = "") = report.check(name, ok, detail)

    /** Opens a car screen, with the switch "New car screen" [on] or off. [cleanUp] closes it when the section did not. */
    fun rig(on: Boolean, width: Int = 1760, height: Int = 720) = CarRig(this, on, width, height).also { rigs += it }

    fun cleanUp() {
        rigs.forEach { it.end() }
        rigs.clear()
        phone.restoreLanguage()
    }
}

/** Waits until [what] is true. Gives the time that it took, or null when [limitMs] is over. */
internal fun waitUntil(limitMs: Long = 25_000, what: () -> Boolean): Long? {
    val start = SystemClock.uptimeMillis()
    while (!what()) {
        if (SystemClock.uptimeMillis() - start > limitMs) return null
        SystemClock.sleep(2)
    }
    return SystemClock.uptimeMillis() - start
}
